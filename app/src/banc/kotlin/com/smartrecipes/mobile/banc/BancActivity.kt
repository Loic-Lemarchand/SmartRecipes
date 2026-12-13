package com.smartrecipes.mobile.banc

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabel
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.Text as MlText
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.importing.OcrBlock
import com.smartrecipes.mobile.importing.OcrQuality
import com.smartrecipes.mobile.importing.OnDeviceOcr
import com.smartrecipes.mobile.importing.ReadingOrder
import com.smartrecipes.shared.domain.normalization.LocalRecipeTextParser
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

/**
 * Banc d'essai de l'IA locale (2026-12-13), variante « banc » seulement. Lit chaque photo de test
 * (assets/banc, copiées de supabase/selftest/images) avec ML Kit sur le téléphone : texte (blocs,
 * lignes, positions, confiance), ordre de lecture et verdict de l'application, analyse locale,
 * étiquettes d'image. Le rapport JSON est partagé à la main ; il est noté sur le PC.
 */
class BancActivity : ComponentActivity() {

    private var status by mutableStateOf("")
    private var report by mutableStateOf<File?>(null)
    private var running by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OnDeviceOcr(applicationContext).prefetch()
        setContent { MaterialTheme { Surface { Screen() } } }
    }

    @Composable
    private fun Screen() {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(stringResource(R.string.banc_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.banc_intro))
            Button(onClick = ::run, enabled = !running) { Text(stringResource(R.string.banc_run)) }
            Text(status)
            report?.let { file -> Button(onClick = { share(file) }) { Text(stringResource(R.string.banc_share)) } }
        }
    }

    private fun run() {
        running = true
        report = null
        lifecycleScope.launch {
            val started = SystemClock.elapsedRealtime()
            try {
                val runner = BancRunner(applicationContext) { index, count, name ->
                    withContext(Dispatchers.Main) { status = getString(R.string.banc_progress, index, count, name) }
                }
                val file = withContext(Dispatchers.Default) { runner.run() }
                val seconds = ((SystemClock.elapsedRealtime() - started) / MS_PER_S).toInt()
                status = getString(R.string.banc_done, runner.count, seconds, file.name)
                report = file
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                status = getString(R.string.banc_failed, "${e::class.simpleName}: ${e.message}")
            } finally {
                running = false
            }
        }
    }

    private fun share(file: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/json")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, file.name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, file.name))
    }

    private companion object {
        const val MS_PER_S = 1_000L
    }
}

/** Lecture de toutes les photos de test ; [progress] est appelé avant chaque photo. */
private class BancRunner(
    private val context: Context,
    private val progress: suspend (index: Int, count: Int, name: String) -> Unit
) {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val labeler = ImageLabeling.getClient(
        ImageLabelerOptions.Builder().setConfidenceThreshold(LABEL_MIN).build()
    )
    var count = 0
        private set

    suspend fun run(): File {
        val names = photos(ROOT)
        count = names.size
        val photos = JSONArray()
        names.forEachIndexed { index, name ->
            progress(index + 1, names.size, name.removePrefix("$ROOT/"))
            photos.put(photo(name))
        }
        val result = JSONObject()
            .put("candidat", "banc-telephone")
            .put("appareil", "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})")
            .put("date", System.currentTimeMillis())
            .put("photos", photos)
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        return File(dir, "banc-local-${System.currentTimeMillis()}.json").apply { writeText(result.toString()) }
    }

    /** Photos .jpg de [dir] et de ses sous-dossiers, triées. */
    private fun photos(dir: String): List<String> = context.assets.list(dir).orEmpty().sorted().flatMap { name ->
        when {
            name.endsWith(".jpg") -> listOf("$dir/$name")
            !name.contains('.') -> photos("$dir/$name")
            else -> emptyList()
        }
    }

    private suspend fun photo(name: String): JSONObject {
        val bytes = context.assets.open(name).use { it.readBytes() }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val t0 = SystemClock.elapsedRealtime()
            val text = readText(image)
            val t1 = SystemClock.elapsedRealtime()
            // Étiquettes : modèle fourni par les services Google Play ; absent, la photo est gardée sans.
            val labels = try {
                withTimeout(MODEL_WAIT_MS) { labelsOf(image) }
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                emptyList()
            }
            val t2 = SystemClock.elapsedRealtime()
            val ordered = ReadingOrder.text(text.textBlocks.map { OcrBlock(it.boundingBox, it.text) })
            val analysis = LocalRecipeTextParser.analyze(ordered)
            return JSONObject()
                .put("image", name.removePrefix("$ROOT/"))
                .put("largeur", bitmap.width)
                .put("hauteur", bitmap.height)
                .put("ocr_ms", t1 - t0)
                .put("etiquettes_ms", t2 - t1)
                .put("verdict", OcrQuality.verdict(ordered).name)
                .put("texte", ordered)
                .put("analyse_locale_complete", analysis?.complete == true)
                .put("analyse_locale_titre", analysis?.recipe?.title)
                .put("blocs", JSONArray(text.textBlocks.map(::block)))
                .put(
                    "etiquettes",
                    JSONArray(labels.map { JSONObject().put("texte", it.text).put("confiance", it.confidence) })
                )
        } finally {
            bitmap.recycle()
        }
    }

    private fun block(block: MlText.TextBlock): JSONObject = JSONObject()
        .put("boite", box(block.boundingBox))
        .put(
            "lignes",
            JSONArray(
                block.lines.map { line ->
                    JSONObject()
                        .put("texte", line.text)
                        .put("boite", box(line.boundingBox))
                        .put("confiance", line.confidence)
                        .put("angle", line.angle)
                }
            )
        )

    private fun box(rect: Rect?): JSONArray? = rect?.let { JSONArray(listOf(it.left, it.top, it.right, it.bottom)) }

    private suspend fun labelsOf(image: InputImage): List<ImageLabel> {
        while (true) {
            try {
                return labeler.process(image).await()
            } catch (e: MlKitException) {
                if (e.errorCode != MlKitException.UNAVAILABLE) throw e
                ModuleInstall.getClient(context)
                    .installModules(ModuleInstallRequest.newBuilder().addApi(labeler).build())
                delay(RETRY_MS)
            }
        }
    }

    /** Lit [image] ; attend le modèle s'il est encore en téléchargement (services Google Play). */
    private suspend fun readText(image: InputImage): MlText = withTimeout(MODEL_WAIT_MS) {
        var result: MlText? = null
        while (result == null) {
            try {
                result = recognizer.process(image).await()
            } catch (e: MlKitException) {
                if (e.errorCode != MlKitException.UNAVAILABLE) throw e
                OnDeviceOcr(context).prefetch()
                delay(RETRY_MS)
            }
        }
        result
    }

    private companion object {
        const val ROOT = "banc"
        const val LABEL_MIN = 0.4f
        const val MODEL_WAIT_MS = 90_000L
        const val RETRY_MS = 2_000L
    }
}
