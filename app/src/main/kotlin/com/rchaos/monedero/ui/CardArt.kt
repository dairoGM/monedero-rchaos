package com.rchaos.monedero.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.res.ResourcesCompat
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import com.rchaos.monedero.R
import com.rchaos.monedero.data.AppError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.roundToInt

/**
 * Dibuja las dos caras de una tarjeta. El fondo es el arte aprobado; el codigo y el QR se dibujan
 * encima. El arte es algo mas alto que la tarjeta: se recorta por igual arriba y abajo, sin deformarlo.
 * [sample] reduce la imagen para verla en pantalla: 1 es el tamaño de imprenta.
 */
class CardArt(private val context: Context, private val sample: Int = 1) {
    private fun load(id: Int) = BitmapFactory.decodeResource(context.resources, id, BitmapFactory.Options().apply { inScaled = false; inSampleSize = sample })
        .let { full -> Bitmap.createBitmap(full, 0, CUT / sample, W / sample, H / sample).also { full.recycle() } }
    val front: Bitmap by lazy { load(R.drawable.tarjeta_impresion_frente) }
    private val blank: Bitmap by lazy { load(R.drawable.tarjeta_impresion_reverso) }
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val black = Paint().apply { color = Color.BLACK }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0x1C, 0x14, 0x06); textSize = 72f; textAlign = Paint.Align.CENTER; letterSpacing = .05f
        typeface = ResourcesCompat.getFont(context, R.font.montserrat_semibold)
    }

    fun back(code: String): Bitmap = Bitmap.createBitmap(W / sample, H / sample, Bitmap.Config.ARGB_8888).also { b ->
        Canvas(b).run { scale(1f / sample, 1f / sample); drawBack(code) }
    }

    /** Las dos caras en una imagen, el anverso arriba. [into] permite reutilizar la memoria entre tarjetas. */
    fun sheet(code: String, into: Bitmap = newSheet()): Bitmap = into.also { b ->
        Canvas(b).run {
            drawColor(Color.WHITE); drawBitmap(front, null, FACE, smooth)
            translate(0f, (H + GAP).toFloat()); drawBack(code)
        }
    }

    private fun Canvas.drawBack(code: String) {
        drawBitmap(blank, null, FACE, smooth)
        drawText(code, 631.5f, 1096f - CUT, ink)
        val qr = Encoder.encode(code, ErrorCorrectionLevel.M).matrix
        val m = QR_SIZE / qr.width
        for (y in 0 until qr.height) for (x in 0 until qr.width) if (qr.get(x, y).toInt() == 1) drawRect(QR_X + x * m, QR_Y + y * m, QR_X + (x + 1) * m, QR_Y + (y + 1) * m, black)
    }

    companion object {
        /** Medidas de cada cara impresa, en milimetros. */
        const val WIDTH_MM = 83.729
        const val HEIGHT_MM = 53.915
        const val W = 2160
        const val H = 1391
        /** Lo que se quita del arte, de 1438 de alto, por arriba; por abajo, un pixel mas. */
        private const val CUT = 23
        /** Separacion blanca entre las dos caras. */
        const val GAP = 80
        private const val QR_X = 1614f
        private const val QR_Y = 709f - CUT
        private const val QR_SIZE = 336f
        private val FACE = RectF(0f, 0f, W.toFloat(), H.toFloat())
        /** Pixeles por metro para que cada cara mida lo indicado: unos 655 ppp. */
        private val PER_METRE_X = (W * 1000 / WIDTH_MM).roundToInt()
        private val PER_METRE_Y = (H * 1000 / HEIGHT_MM).roundToInt()

        fun newSheet(): Bitmap = Bitmap.createBitmap(W, 2 * H + GAP, Bitmap.Config.ARGB_8888)

        /** PNG sin perdida con el tamaño fisico anotado (bloque pHYs), que Android no escribe. */
        fun png(b: Bitmap): ByteArray {
            val raw = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            val body = ByteBuffer.allocate(13).put("pHYs".toByteArray()).putInt(PER_METRE_X).putInt(PER_METRE_Y).put(1).array()
            val chunk = ByteBuffer.allocate(21).putInt(9).put(body).putInt(CRC32().apply { update(body) }.value.toInt()).array()
            // Va detras de la firma (8 bytes) y de IHDR (25).
            return raw.copyOfRange(0, 33) + chunk + raw.copyOfRange(33, raw.size)
        }
    }
}

/** Guarda una imagen por tarjeta en la galeria. [store] se cambia en las pruebas. */
class CardExporter(private val context: Context, private val store: (String, ByteArray) -> Uri = { name, png -> toGallery(context, name, png) }) {
    /** [step] avisa de por cual va. */
    suspend fun export(codes: List<String>, step: (Int) -> Unit): List<Uri> = withContext(Dispatchers.IO) {
        try {
            val art = CardArt(context); val sheet = CardArt.newSheet()
            codes.mapIndexed { i, code -> ensureActive(); step(i + 1); store("$code.png", CardArt.png(art.sheet(code, sheet))) }
        } catch (e: IOException) {
            throw AppError.Rejected("No se pudo guardar la imagen. Comprueba el espacio libre del teléfono.")
        } catch (e: SecurityException) {
            throw AppError.Rejected("Falta el permiso para guardar imágenes.")
        } catch (e: OutOfMemoryError) {
            throw AppError.Rejected("El teléfono no tiene memoria suficiente para crear la imagen.")
        }
    }

    companion object {
        const val FOLDER = "Tarjetas RCHAOS"

        private fun toGallery(context: Context, name: String, png: ByteArray): Uri {
            val resolver = context.contentResolver; val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (modern) { put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$FOLDER"); put(MediaStore.Images.Media.IS_PENDING, 1) }
                else {
                    @Suppress("DEPRECATION") val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), FOLDER).apply { mkdirs() }
                    @Suppress("DEPRECATION") put(MediaStore.Images.Media.DATA, File(dir, name).path)
                }
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException(name)
            try {
                (resolver.openOutputStream(uri) ?: throw IOException(name)).use { it.write(png) }
                if (modern) resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            } catch (e: IOException) { resolver.delete(uri, null, null); throw e }
            return uri
        }
    }
}
