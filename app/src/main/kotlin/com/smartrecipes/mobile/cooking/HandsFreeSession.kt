package com.smartrecipes.mobile.cooking

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.smartrecipes.shared.kitchen.VoiceCommand
import com.smartrecipes.shared.kitchen.VoiceCommands
import com.smartrecipes.shared.logging.AppLogger
import java.util.Locale

/**
 * Mains libres (2026-12-07, #10 de l'étude) : écoute continue des commandes (« suivant »,
 * « retour », « répète », « minuteur ») et lecture des étapes à voix haute. Reconnaissance sur
 * l'appareil quand Android la propose (rien ne part sur le réseau), sinon celle du système.
 * L'écoute s'interrompt pendant la lecture pour ne pas s'entendre elle-même.
 */
class HandsFreeSession(
    private val context: Context,
    private val onCommand: (HandsFreeSession, VoiceCommand) -> Unit
) {

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var active = false
    private var speaking = false

    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(context)

    fun start() {
        if (active) return
        active = true
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) tts?.language = Locale.getDefault()
        }.apply { setOnUtteranceProgressListener(progress) }
        recognizer = create().apply { setRecognitionListener(listener) }
        listen()
    }

    fun stop() {
        active = false
        main.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
        tts?.shutdown()
        tts = null
    }

    /** Lit [text] à voix haute (l'écoute reprend ensuite). */
    fun speak(text: String) {
        val engine = tts ?: return
        speaking = true
        recognizer?.cancel()
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE)
    }

    private fun create(): SpeechRecognizer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    ) {
        SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
    } else {
        SpeechRecognizer.createSpeechRecognizer(context)
    }

    private fun listen() {
        if (!active || speaking) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, MAX_RESULTS)
        runCatching { recognizer?.startListening(intent) }
            .onFailure { AppLogger.warn("hands_free_listen_failed type=${it::class.simpleName}") }
    }

    private fun listenLater(delayMillis: Long = RESTART_MILLIS) {
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ listen() }, delayMillis)
    }

    private val listener = object : RecognitionListener {
        override fun onResults(results: Bundle?) {
            val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            VoiceCommands.parse(heard)?.let { command -> main.post { onCommand(this@HandsFreeSession, command) } }
            listenLater()
        }

        override fun onError(error: Int) {
            // Silence ou phrase incomprise : on réécoute ; moteur occupé : un peu plus tard.
            listenLater(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) BUSY_MILLIS else RESTART_MILLIS)
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) {
            main.post {
                speaking = false
                listenLater()
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = onDone(utteranceId)
    }

    private companion object {
        const val UTTERANCE = "step"
        const val MAX_RESULTS = 3
        const val RESTART_MILLIS = 300L
        const val BUSY_MILLIS = 1_000L
    }
}

/** Session mains libres liée à l'écran : démarrée tant que [enabled], arrêtée en quittant. */
@Composable
fun rememberHandsFree(enabled: Boolean, onCommand: (HandsFreeSession, VoiceCommand) -> Unit): HandsFreeSession {
    val context = LocalContext.current
    val latest = rememberUpdatedState(onCommand)
    val session = remember { HandsFreeSession(context.applicationContext) { s, command -> latest.value(s, command) } }
    DisposableEffect(enabled) {
        if (enabled) session.start()
        onDispose { session.stop() }
    }
    return session
}
