package com.smartrecipes.mobile.photos

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Décodage réel des images (photos du frigo, illustrations de l'IA, photos des recettes) : une
 * erreur ici rend toutes ces fonctions muettes (« Cette photo n'a pas pu être lue »).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(manifest = Config.NONE, sdk = [33])
class ImageCodecTest {

    private fun jpeg(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawColor(Color.rgb(200, 120, 40))
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            out.toByteArray()
        }
    }

    @Test
    fun `une photo est decodee et reduite`() {
        val bitmap = ImageCodec.decode(jpeg(3000, 2000), maxLong = 1600, maxShort = 1200)
        assertNotNull("une vraie photo doit se décoder", bitmap)
        assertEquals(1600, bitmap!!.width)
        assertEquals(1067, bitmap.height)
    }

    @Test
    fun `petite image gardee telle quelle, octets illisibles refuses`() {
        val small = ImageCodec.decode(jpeg(400, 300), maxLong = 1600)
        assertEquals(400, small!!.width)
        assertNull(ImageCodec.decode("pas une image".toByteArray(), maxLong = 1600))
    }

    @Test
    fun `dessin SVG de l IA rendu en image carree`() {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512">
            <rect width="512" height="512" fill="#F7F1E5"/>
            <circle cx="256" cy="256" r="150" fill="#E8A33D"/></svg>"""
        val bitmap = ImageCodec.renderSvg(svg)
        assertNotNull(bitmap)
        assertEquals(1024, bitmap!!.width)
        val center = bitmap.getPixel(512, 512)
        assertNotEquals("le cercle orange est dessiné au centre", Color.WHITE, center)
        assertTrue(Color.red(center) > Color.blue(center))
        assertTrue(ImageCodec.webp(bitmap).isNotEmpty())
    }
}
