package com.rchaos.monedero

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.rchaos.monedero.data.AppError
import com.rchaos.monedero.ui.CardArt
import com.rchaos.monedero.ui.CardExporter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as RC
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** Imagen para imprenta: las dos caras, a tamaño completo y con un QR que se lee. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RC(application = Application::class)
class TarjetasTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private fun read(b: Bitmap): String {
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(b.width, b.height, px)))).text
    }

    @Test fun exportaLasDosCarasConSuCodigo() = runBlocking {
        val files = linkedMapOf<String, ByteArray>(); val steps = mutableListOf<Int>()
        val codes = listOf("RC-000101-7K2M", "RC-000102-Q9XD")
        assertEquals(2, CardExporter(app) { n, png -> files[n] = png; Uri.EMPTY }.export(codes) { steps += it }.size)
        assertEquals(listOf(1, 2), steps); assertEquals(codes.map { "$it.png" }, files.keys.toList())
        codes.forEach { code ->
            val png = files.getValue("$code.png"); val b = BitmapFactory.decodeByteArray(png, 0, png.size)
            assertEquals(CardArt.W, b.width); assertEquals(2 * CardArt.H + CardArt.GAP, b.height)
            // El QR solo esta en el reverso, que va abajo.
            assertEquals(code, read(Bitmap.createBitmap(b, 0, CardArt.H + CardArt.GAP, CardArt.W, CardArt.H)))
            // Cada cara mide lo que pidio la imprenta: 83.729 x 53.915 mm.
            assertEquals("pHYs", String(png, 37, 4)); fun mm(px: Int, at: Int) = px * 1000.0 / ByteBuffer.wrap(png, at, 4).int
            assertEquals(83.729, mm(CardArt.W, 41), .005); assertEquals(53.915, mm(CardArt.H, 45), .005)
        }
        File(System.getProperty("monedero.shots"), "58-exportada.png").writeBytes(files.values.first())
    }

    @Test fun laVistaPreviaTambienSeLee() = assertEquals("RC-000101-7K2M", read(CardArt(app, 2).back("RC-000101-7K2M")))

    @Test fun sinEspacioAvisaSinCerrarse() = runBlocking {
        try { CardExporter(app) { _, _ -> throw IOException("lleno") }.export(listOf("RC-000101-7K2M")) {}; fail("debía avisar") }
        catch (e: AppError) { assertTrue(e.message!!.contains("No se pudo guardar")) }
    }
}
