package com.rchaos.monedero.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.rchaos.monedero.BuildConfig
import com.rchaos.monedero.data.AppError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** La app de los clientes viaja dentro de esta (ver bundleClientApp en build.gradle.kts). */
object ClientApp {
    /** La misma app como página: es la versión para iPhone. La publica el proyecto Monedero-RChaos-Cliente. */
    const val LINK = "https://dairogm.github.io/monedero-rchaos-cliente/"

    /** Saca el archivo a la caché, que es de donde se puede prestar a otra app. */
    suspend fun prepare(context: Context): Uri = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "compartir").apply { mkdirs() }
            val file = File(dir, "MiMonederoRChaos-${BuildConfig.CLIENT_VERSION}.apk"); val part = File(dir, "parte")
            context.assets.open("mi-monedero.apk").use { from -> part.outputStream().use { from.copyTo(it) } }
            dir.listFiles()?.forEach { if (it != part && it != file) it.delete() }
            // Se cambia de una vez: un envío anterior todavía puede estar leyendo el archivo.
            if (!part.renameTo(file)) throw IOException(file.name)
            FileProvider.getUriForFile(context, "${context.packageName}.compartir", file)
        } catch (e: IOException) {
            throw AppError.Rejected("No se pudo preparar el archivo. Comprueba el espacio libre del teléfono.")
        }
    }

    fun share(context: Context, apk: Uri) = context.startActivity(Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("application/vnd.android.package-archive").putExtra(Intent.EXTRA_STREAM, apk)
            .putExtra(Intent.EXTRA_TEXT, "Mi monedero RCHAO’S: consulta tu saldo con tu tarjeta y tu PIN. Abre el archivo para instalarla.")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Compartir la app para clientes"))

    fun shareLink(context: Context) = context.startActivity(Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Mi monedero RCHAO’S: consulta tu saldo con tu tarjeta y tu PIN.\n\n$LINK\n\nPara instalarla en tu iPhone, abre el enlace en Safari, toca Compartir y elige «Añadir a pantalla de inicio»."),
        "Compartir el enlace para iPhone"))
}
