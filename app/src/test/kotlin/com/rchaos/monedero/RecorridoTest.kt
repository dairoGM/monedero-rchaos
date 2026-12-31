package com.rchaos.monedero

import android.app.Application
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.rchaos.monedero.data.*
import com.rchaos.monedero.ui.AppRoot
import com.rchaos.monedero.ui.AppViewModel
import com.rchaos.monedero.ui.CardExporter
import com.rchaos.monedero.ui.MonederoTheme
import com.rchaos.monedero.ui.CardSound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as RC
import org.robolectric.annotation.GraphicsMode
import java.net.HttpURLConnection
import java.net.URL

/** Recorre la app como un usuario, contra el servidor de prueba (MONEDERO_URL_2). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RC(application = Application::class, qualifiers = "es-w390dp-h844dp-xhdpi")
class RecorridoTest {
    @get:Rule val rule = createComposeRule()

    private fun wait(m: SemanticsMatcher) = rule.waitUntil(20_000) { rule.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }
    private fun see(text: String) = wait(hasText(text, substring = true))
    /** Espera [text] y comprueba en cada paso que [never] no llega a verse. */
    private fun seeWithout(text: String, never: String) = rule.waitUntil(20_000) { rule.onAllNodes(hasText(never, substring = true)).assertCountEquals(0); rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    private fun gone(text: String) = rule.waitUntil(20_000) { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty() }
    private fun tap(text: String) { val m = hasText(text) and hasClickAction() and isEnabled(); wait(m); rule.onAllNodes(m).onLast().performScrollToIfPossible().performClick() }
    private fun icon(d: String) { val m = hasContentDescription(d); wait(m); rule.onAllNodes(m, useUnmergedTree = true).onFirst().performScrollToIfPossible().performClick() }
    private fun type(field: String, text: String) { val m = hasContentDescription(field) and hasSetTextAction(); wait(m); rule.onNode(m).performTextReplacement(text) }
    private fun keys(s: String) = s.forEach { tap(it.toString()) }
    private fun SemanticsNodeInteraction.performScrollToIfPossible() = apply { runCatching { performScrollTo() } }
    private fun code(c: String) { tap("Escribir el código a mano"); type("Código de la tarjeta", c); rule.onRoot().captureRoboImage(System.getProperty("monedero.shots") + "/22-codigo-a-mano.png"); tap("Continuar") }

    private val heard = mutableListOf<CardSound>()
    private val exported = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    private fun none(vararg texts: String) = texts.forEach { rule.onAllNodes(hasText(it)).assertCountEquals(0); rule.onAllNodes(hasContentDescription(it)).assertCountEquals(0) }

    /** FileProvider solo entiende carpetas separadas con «/». En Windows se usa su configuración real, comparada como archivos. */
    private fun lendOnWindows(app: Application) {
        if (java.io.File.separatorChar == '/') return
        val provider = androidx.core.content.FileProvider::class.java; val authority = "${app.packageName}.compartir"
        val real = provider.declaredMethods.first { it.name == "getPathStrategy" }.apply { isAccessible = true }.let { m -> m.invoke(null, *arrayOf<Any>(app, authority, 0).copyOf(m.parameterCount)) }
        val roots = real.javaClass.getDeclaredField("mRoots").apply { isAccessible = true }.get(real) as Map<*, *>
        val type = Class.forName("${provider.name}\$PathStrategy")
        val fake = java.lang.reflect.Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, _, args ->
            val f = (args[0] as java.io.File).canonicalFile; Uri.parse("content://$authority/${roots.entries.single { it.value == f.parentFile }.key}/${f.name}")
        }
        @Suppress("UNCHECKED_CAST") (provider.getDeclaredField("sCache").apply { isAccessible = true }.get(null) as MutableMap<String, Any>)[authority] = fake
    }

    @Test fun deLaPrimeraCuentaAlCambioDeTarjeta() {
        val url = System.getProperty("monedero.url2").orEmpty(); assumeTrue(url.isNotEmpty())
        (URL(url + "__reset").openConnection() as HttpURLConnection).run { requestMethod = "POST"; doOutput = true; outputStream.close(); responseCode }
        val app = ApplicationProvider.getApplicationContext<Application>()
        runCatching { WorkManager.initialize(app, Configuration.Builder().build()) }
        val session = SessionStore(app.getSharedPreferences("s", 0)); val api = Api(url, "x")
        val db = Room.inMemoryDatabaseBuilder(app, WalletDb::class.java).build()
        val vm = AppViewModel(AuthRepository(api, session), WalletRepository(db, session), SyncManager(app, SyncEngine(api, db, session), session), { heard += it }, CardExporter(app) { name, png -> exported[name] = png; Uri.parse("content://prueba/$name") })
        fun heard(vararg s: CardSound) { assertEquals(s.toList(), heard); heard.clear() }
        fun shot(n: String) = rule.onRoot().captureRoboImage(System.getProperty("monedero.shots") + "/$n.png")
        /** Lo que se ofrece compartir. */
        fun chosen(): android.content.Intent {
            var chooser: android.content.Intent? = null
            rule.waitUntil(20_000) { chooser = generateSequence { org.robolectric.Shadows.shadowOf(app).nextStartedActivity }.firstOrNull { it.action == android.content.Intent.ACTION_CHOOSER }; chooser != null }
            return androidx.core.content.IntentCompat.getParcelableExtra(chooser!!, android.content.Intent.EXTRA_INTENT, android.content.Intent::class.java)!!
        }
        /** La pantalla entera, con el menú abierto encima. */
        fun screen(n: String) = captureScreenRoboImage(System.getProperty("monedero.shots") + "/$n.png")
        rule.setContent { MonederoTheme { AppRoot(vm) } }

        see("Crea la cuenta del gerente")
        tap("Crear cuenta y entrar"); see("Escribe el nombre y los apellidos"); see("Escribe la contraseña")
        type("Nombre y apellidos", "Lisandra Gómez"); type("Contraseña", "clave-master"); type("Repite la contraseña", "clave-master"); tap("Crear cuenta y entrar")
        see("Hola, Lisandra"); see("En línea"); see("Última conexión: hoy, "); tap("Leer tarjeta"); code("rc0001487k2m")
        see("Tarjeta libre"); heard(CardSound.Free)
        type("Nombre", "Yaneisy3"); type("Teléfono (opcional)", "123"); tap("Asignar tarjeta")
        see("Usa solo letras"); see("Escribe los apellidos"); see("entre 6 y 15"); shot("23-cliente-errores")
        type("Nombre", "Yaneisy"); type("Apellidos", "Morales Peña"); type("Teléfono (opcional)", "+53 5367 6370"); tap("WhatsApp es el mismo número"); tap("Asignar tarjeta")
        see("Escribe la tasa de cambio"); wait(hasContentDescription("Importe recibido") and hasText("50"))
        wait(hasContentDescription("PIN") and SemanticsMatcher("PIN de 4 números") { n -> n.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty().matches(Regex("[0-9]{4}")) }); type("PIN", "48"); see("Debe tener 4 números"); shot("30-pin"); type("PIN", "4827")
        type("Tasa de cambio", "950"); see("45,125.00 CUP"); see("−2.50 USD"); shot("28-apertura"); tap("Asignar tarjeta")
        see("Teléfono y WhatsApp"); see("+5353676370"); see("••••"); icon("Mostrar PIN"); see("4827"); shot("31-ficha-pin"); icon("Ocultar PIN"); see("••••"); see("Apertura"); see("50.00 USD a 950, −5 %"); see("45,125.00")
        tap("Asignar saldo"); see("950 CUP"); keys("20"); see("19,000.00 CUP"); tap("Tasa de cambio"); keys("960"); see("19,200.00 CUP"); icon("Borrar"); icon("Borrar"); keys("50"); see("19,000.00 CUP")
        // Igual que el retiro: el cliente ve lo que se le asigna y escribe su PIN; con el correcto se asigna solo. Volver al importe borra lo escrito.
        tap("Siguiente"); see("Autorizar asignación"); see("20.00 USD a 950 CUP"); none("Siguiente"); rule.onAllNodes(hasText("45,125.00", substring = true)).assertCountEquals(0); none("Asignar 19,000.00 CUP")
        keys("1111"); see("PIN inválido"); shot("60-asignar-pin-invalido"); none("Saldo asignado")
        icon("Volver"); see("Importe recibido"); tap("Siguiente"); see("Escribe tu PIN"); wait(hasContentDescription("0 de 4 números")); keys("4827")
        see("Saldo asignado"); see("1 USD = 950 CUP"); tap("Volver al cliente"); see("64,125.00")
        tap("Retirar"); keys("70000"); see("Saldo insuficiente"); rule.onNode(hasText("Siguiente")).assertIsNotEnabled(); repeat(5) { icon("Borrar") }; keys("300.50"); tap("Siguiente")
        // El cliente ve el importe, no su saldo, y escribe su PIN. Volver al importe borra lo escrito.
        see("Autorizar retiro"); see("300.50"); none("Siguiente"); rule.onAllNodes(hasText("64,125.00", substring = true)).assertCountEquals(0); none("Retirar 300.50 CUP")
        keys("1111"); see("PIN inválido"); shot("41-retirar-pin-invalido"); none("Retiro registrado")
        icon("Volver"); see("300.50"); tap("Siguiente"); see("Escribe tu PIN"); wait(hasContentDescription("0 de 4 números")); keys("4827")
        see("Retiro registrado"); see("63,824.50"); see("Sincronizado"); tap("Volver al cliente"); see("63,824.50")
        tap("Ver historial"); see("Total retirado"); tap("Asignaciones"); see("+19,000.00 CUP"); icon("Volver")
        icon("Editar cliente"); wait(hasContentDescription("PIN") and hasText("4827")); type("PIN", "9135"); tap("Guardar cambios"); see("Saldo disponible"); icon("Mostrar PIN"); see("9135"); icon("Editar cliente"); tap("Cambiar tarjeta"); code("RC-000200-ABCD"); see("deja de servir"); tap("Asignar")
        see("RC-000200-ABCD"); see("63,824.50")
        icon("Leer tarjeta"); code("RC-000148-7K2M"); see("Esta tarjeta ya no sirve"); heard(CardSound.Free, CardSound.Foreign); tap("Ver ese cliente"); see("63,824.50")
        icon("Leer tarjeta"); code("RC-000200-ABCD"); see("Saldo disponible"); heard(CardSound.Assigned)
        tap("Clientes"); see("1 cliente activo"); tap("Nuevo"); icon("Volver")
        icon("Leer tarjeta"); code("RC-000400-ABCD"); see("Tarjeta libre"); type("Nombre", "Osmany"); type("Apellidos", "Rivero"); type("PIN", "9135"); see("ya lo tiene otro cliente"); shot("32-pin-repetido"); icon("Generar otro PIN"); gone("ya lo tiene otro cliente"); type("PIN", "6041"); wait(hasContentDescription("Tasa de cambio") and hasText("950")); tap("Asignar tarjeta")
        see("Osmany Rivero")
        // Mas de la mitad del saldo: mientras se confirma, el retiro ya esta descontado en el telefono.
        tap("Retirar"); keys("40000"); tap("Siguiente"); see("Autorizar retiro"); keys("6041"); seeWithout("Retiro registrado", "Saldo insuficiente"); tap("Volver al cliente"); see("5,125.00")
        icon("Editar cliente"); tap("Eliminar cliente"); see("5,125.00 CUP de saldo, que se pierden"); see("RC-000400-ABCD queda libre"); see("todos sus movimientos"); tap("Eliminar")
        see("1 cliente activo"); icon("Leer tarjeta"); code("RC-000400-ABCD"); see("Tarjeta libre"); icon("Volver")
        tap("Usuarios"); see("Lisandra Gómez"); see("0 usuarios conectados ahora"); see("Aún no se ha conectado"); tap("Nuevo")
        type("Nombre y apellidos", "Ernesto"); type("Usuario", "gerente"); type("Contraseña inicial", "corta"); tap("Crear usuario")
        see("Escribe también los apellidos"); see("Ese usuario ya existe"); see("al menos 8 caracteres"); shot("24-usuario-errores")
        type("Nombre y apellidos", "Ernesto Ruiz"); type("Usuario", "ernesto"); type("Contraseña inicial", "clave-ernesto"); tap("Crear usuario"); see("Ernesto Ruiz")
        tap("Inicio"); tap("En línea"); see("Todo al día"); see("La sincronización es automática"); see("Última conexión: hoy, "); icon("Volver"); icon("Menú"); see("App para clientes"); screen("63-menu"); tap("Configuración")
        type("Porcentaje de apertura", "120"); see("menor que 100"); type("Porcentaje de apertura", "7.5"); type("Importe inicial", "20"); shot("29-configuracion-sin-tasa"); type("Tasa de cambio", "960"); see("17,760.00 CUP"); tap("Guardar cambios")
        see("Últimos movimientos"); icon("Leer tarjeta"); code("RC-000200-ABCD"); tap("Asignar saldo"); see("960 CUP"); keys("10"); see("9,600.00 CUP"); see("Siguiente"); shot("33-asignar-tasa-propuesta"); icon("Volver"); see("Saldo disponible"); heard.clear(); tap("Inicio")
        see("70.00"); see("64,125.00"); see("300.50"); icon("Reiniciar totales"); see("Los saldos y el historial no cambian"); rule.onNode(isDialog()).captureRoboImage(System.getProperty("monedero.shots") + "/34-reiniciar.png"); tap("Reiniciar"); see("Desde las"); gone("64,125.00"); shot("35-totales-reiniciados"); see("Últimos movimientos")
        icon("Leer tarjeta"); code("RC-000300-ABCD"); see("Tarjeta libre"); wait(hasContentDescription("Porcentaje de apertura") and hasText("7.5")); wait(hasContentDescription("Importe recibido") and hasText("20")); wait(hasContentDescription("Tasa de cambio") and hasText("960")); see("17,760.00 CUP")
        type("Tasa de cambio", "970"); see("17,945.00 CUP"); icon("Volver")
        // Tarjetas para imprimir: generar, exportar y marcar.
        tap("Tarjetas"); see("Todavía no has generado"); tap("Generar"); type("Cantidad", "501"); see("de 1 a 500"); type("Cantidad", "3"); tap("Generar 3 tarjetas")
        see("3 tarjetas generadas, 3 por imprimir"); see("3 tarjetas seleccionadas"); tap("Exportar"); see("3 imágenes guardadas"); shot("42-tarjetas-exportadas")
        assertEquals(3, exported.size); exported.keys.forEach { see(it.removeSuffix(".png")) }
        tap("Marcar impresas"); see("3 tarjetas generadas, 0 por imprimir"); tap("Por imprimir"); see("No queda ninguna"); tap("Impresas")
        val first = exported.keys.min().removeSuffix(".png"); val line = hasText(first, substring = true) and hasClickAction(); wait(line); rule.onNode(line).performClick()
        see("Anverso"); see("impresa el"); tap("Quitar marca de impresa"); see("Libre, por imprimir"); tap("Exportar imagen"); see("1 imagen guardada"); icon("Volver"); see("3 tarjetas generadas, 1 por imprimir"); tap("Inicio")
        see("Últimos movimientos"); icon("Menú"); tap("Cerrar sesión")
        see("Iniciar sesión"); type("Usuario", "ernesto"); type("Contraseña", "clave-ernesto"); tap("Entrar")
        see("Crea tu contraseña"); type("Contraseña actual", "clave-ernesto"); type("Contraseña nueva", "nueva-ernesto"); type("Repite la contraseña nueva", "nueva-ernesto"); tap("Guardar y continuar")
        // El vendedor solo retira.
        see("Hola, Ernesto"); see("Retiros de hoy"); see("Desde las"); see("Yaneisy Morales Peña"); none("Configuración", "Reiniciar totales", "Usuarios", "Tarjetas", "Asignado", "Recibido"); shot("43-inicio-vendedor")
        icon("Menú"); see("Cerrar sesión"); none("Configuración"); screen("64-menu-vendedor"); tap("App para clientes"); see("Aplicaciones"); icon("Volver")
        tap("Clientes"); see("1 cliente activo"); none("Nuevo"); rule.onAllNodes(hasText("Saldo total", substring = true)).assertCountEquals(0)
        icon("Leer tarjeta"); code(first); see("Tarjeta sin cliente"); see("Solo el gerente puede asignarla"); icon("Volver")
        icon("Leer tarjeta"); code("RC-000200-ABCD"); see("Saldo disponible"); see("63,824.50"); none("Asignar saldo", "Editar cliente", "Mostrar PIN"); shot("44-cliente-vendedor")
        tap("Retirar"); keys("24.50"); tap("Siguiente"); see("Autorizar retiro"); keys("9135"); see("Retiro registrado"); tap("Volver al cliente"); see("63,800.00")
        tap("Ver historial"); see("Total retirado"); none("Total asignado", "Asignaciones"); icon("Volver"); tap("Inicio"); see("Retiros de hoy"); see("24.50")
        // Compartir la app de clientes: presta el archivo entero, y se puede instalar.
        lendOnWindows(app)
        icon("Menú"); tap("App para clientes"); see("Versión ${BuildConfig.VERSION_NAME}"); see("Versión ${BuildConfig.CLIENT_VERSION}")
        tap("Compartir para iPhone"); assertTrue(chosen().getStringExtra(android.content.Intent.EXTRA_TEXT)!!.contains("https://dairogm.github.io/monedero-rchaos-cliente/"))
        tap("Compartir para Android"); val sent = chosen()
        val uri = androidx.core.content.IntentCompat.getParcelableExtra(sent, android.content.Intent.EXTRA_STREAM, Uri::class.java)!!
        assertEquals("content://${app.packageName}.compartir/apps/MiMonederoRChaos-${BuildConfig.CLIENT_VERSION}.apk", uri.toString())
        val apk = app.packageManager.getPackageArchiveInfo(java.io.File(app.cacheDir, "compartir/${uri.lastPathSegment}").path, 0)
        assertEquals("com.rchaos.mimonedero" to BuildConfig.CLIENT_VERSION, apk?.packageName to apk?.versionName)
    }
}
