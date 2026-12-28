package com.rchaos.monedero

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.github.takahirom.roborazzi.captureRoboImage
import com.rchaos.monedero.data.*
import com.rchaos.monedero.ui.AppRoot
import com.rchaos.monedero.ui.AppViewModel
import com.rchaos.monedero.ui.MonederoTheme
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as RC
import org.robolectric.annotation.GraphicsMode
import java.net.HttpURLConnection
import java.net.URL

/** Recorre la app como un usuario, contra el servidor de prueba (MONEDERO_URL). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RC(application = Application::class, qualifiers = "es-w390dp-h844dp-xhdpi")
class RecorridoTest {
    @get:Rule val rule = createComposeRule()

    private fun wait(m: SemanticsMatcher) = rule.waitUntil(20_000) { rule.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }
    private fun see(text: String) = wait(hasText(text, substring = true))
    private fun tap(text: String) { val m = hasText(text) and hasClickAction() and isEnabled(); wait(m); rule.onAllNodes(m).onLast().performScrollToIfPossible().performClick() }
    private fun icon(d: String) { val m = hasContentDescription(d); wait(m); rule.onAllNodes(m, useUnmergedTree = true).onFirst().performClick() }
    private fun type(field: String, text: String) { val m = hasContentDescription(field) and hasSetTextAction(); wait(m); rule.onNode(m).performTextReplacement(text) }
    private fun keys(s: String) = s.forEach { tap(it.toString()) }
    private fun SemanticsNodeInteraction.performScrollToIfPossible() = apply { runCatching { performScrollTo() } }
    private fun code(c: String) { tap("Escribir el código a mano"); type("Código de la tarjeta", c); rule.onRoot().captureRoboImage(System.getProperty("monedero.shots") + "/22-codigo-a-mano.png"); tap("Continuar") }

    @Test fun deLaPrimeraCuentaAlCambioDeTarjeta() {
        val url = System.getProperty("monedero.url").orEmpty(); assumeTrue(url.isNotEmpty())
        (URL(url + "__reset").openConnection() as HttpURLConnection).run { requestMethod = "POST"; doOutput = true; outputStream.close(); responseCode }
        val app = ApplicationProvider.getApplicationContext<Application>()
        runCatching { WorkManager.initialize(app, Configuration.Builder().build()) }
        val session = SessionStore(app.getSharedPreferences("s", 0)); val api = Api(url, "x")
        val db = Room.inMemoryDatabaseBuilder(app, WalletDb::class.java).build()
        val vm = AppViewModel(AuthRepository(api, session), WalletRepository(db, session), SyncManager(app, SyncEngine(api, db, session), session))
        rule.setContent { MonederoTheme { AppRoot(vm) } }

        see("Crea la cuenta master")
        type("Nombre y apellidos", "Lisandra Gómez"); type("Contraseña", "clave-master"); type("Repite la contraseña", "clave-master"); tap("Crear cuenta y entrar")
        see("Hola, Lisandra"); tap("Leer tarjeta"); code("rc0001487k2m")
        see("Tarjeta libre"); type("Nombre", "Yaneisy"); type("Apellidos", "Morales Peña"); tap("Asignar tarjeta")
        see("Aún no tiene movimientos"); tap("Asignar saldo"); keys("1000"); tap("Asignar $1,000.00")
        see("Saldo asignado"); tap("Volver al cliente"); see("$1,000.00")
        tap("Retirar"); keys("2000"); see("Saldo insuficiente"); repeat(4) { icon("Borrar") }; keys("300.50"); tap("Retirar $300.50")
        see("Retiro registrado"); see("$699.50"); see("Sincronizado"); tap("Volver al cliente"); see("$699.50")
        tap("Ver historial"); see("Total retirado"); tap("Asignaciones"); see("+$1,000.00"); icon("Volver")
        icon("Editar cliente"); tap("Cambiar tarjeta"); code("RC-000200-ABCD"); see("deja de servir"); tap("Asignar")
        see("RC-000200-ABCD"); see("$699.50")
        icon("Leer tarjeta"); code("RC-000148-7K2M"); see("Esta tarjeta ya no sirve"); tap("Ver ese cliente"); see("$699.50")
        icon("Leer tarjeta"); code("RC-000200-ABCD"); see("Saldo disponible")
        tap("Clientes"); see("1 cliente activo"); tap("Nuevo"); icon("Volver")
        tap("Usuarios"); see("Lisandra Gómez"); tap("Nuevo")
        type("Nombre y apellidos", "Ernesto Ruiz"); type("Usuario", "ernesto"); type("Contraseña inicial", "clave-ernesto"); tap("Crear usuario"); see("Ernesto Ruiz")
        tap("Sincronizar"); see("Todo al día"); tap("Inicio"); icon("Cerrar sesión")
        see("Iniciar sesión"); type("Usuario", "ernesto"); type("Contraseña", "clave-ernesto"); tap("Entrar")
        see("Crea tu contraseña"); type("Contraseña actual", "clave-ernesto"); type("Contraseña nueva", "nueva-ernesto"); type("Repite la contraseña nueva", "nueva-ernesto"); tap("Guardar y continuar")
        see("Hola, Ernesto"); rule.onAllNodes(hasText("Usuarios")).assertCountEquals(0)
        see("Yaneisy Morales Peña")
    }
}
