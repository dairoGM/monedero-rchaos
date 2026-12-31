package com.rchaos.monedero

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.rchaos.monedero.data.*
import com.rchaos.monedero.ui.*
import com.rchaos.monedero.ui.screens.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config as RC
import org.robolectric.annotation.GraphicsMode

private const val H = 3_600_000L
private val now = System.currentTimeMillis()
private val yan = ClientRow("1", "Yaneisy", "Morales Peña", true, now, "RC-000148-7K2M", now - 300 * H, 4500_00, "+5353676370", "+5353676370", "4827")
private fun mv(id: String, isIn: Boolean, cents: Long, ago: Long, st: Int = 0, by: String = "Lisandra Gómez") = MovementEntity(id, "1", yan.cardCode, isIn, cents, "", now - ago * H, by, st)
private val lines = withBalance(listOf(mv("5", false, 850_00, 0, 1), mv("4", false, 1150_00, 24, by = "Ernesto Ruiz"), mv("3", true, 5000_00, 96).copy(usd = 5_00, rate = 1000_00), mv("2", false, 500_00, 190, by = "Ernesto Ruiz"), mv("1", true, 2000_00, 312).copy(usd = 2_50, rate = 842_00, fee = 5_00)))
private val clients = listOf(
    ClientRow("2", "Dayana", "Pérez Acosta", true, now, "RC-000117-V8HN", now, 3400_00), ClientRow("3", "Luis Alberto", "Cruz Vega", true, now, "RC-000109-B2WZ", now, 12300_00),
    ClientRow("4", "Marielis", "Suárez León", true, now, "RC-000131-M4TR", now, -780_50), ClientRow("5", "Osmany", "Rivero Díaz", true, now, null, null, 0), yan,
    ClientRow("6", "Reinier", "Hernández Soto", false, now, "RC-000126-J6PC", now, 3150_00))
private val users = listOf(UserDto("a", "Lisandra Gómez", "gerente", "master", online = true, seenAgo = 5), UserDto("b", "Ernesto Ruiz", "ernesto", "operator", seenAgo = 90_000), UserDto("d", "Yosvany Prieto", "yosvany", "operator"), UserDto("c", "Claudia Fonseca", "claudia", "operator", false))
private fun op(i: Long, type: String, label: String, detail: String, error: String? = null) = OutboxEntity(i, "$i", type, "1", "$i", "{}", "a", now, label, detail, error)
private val queue = listOf(op(1, Op.MOVEMENT, "Yaneisy Morales Peña", "Retiro −$850.00"), op(2, Op.CLIENT_CREATE, "Osmany Rivero Díaz", "Cliente nuevo"), op(3, Op.MOVEMENT, "Dayana Pérez Acosta", "Asignación +$3,000.00"))
private val home = HomeState("Lisandra Gómez", false, 3, 0, 0, DayTotals(3000_00, 2070_00, 3_16), listOf(RecentRow("5", "1", "Yaneisy Morales Peña", false, 850_00, now, 1), RecentRow("6", "2", "Dayana Pérez Acosta", true, 3000_00, now, 0)), true, seen = now - 93_600_000)

@Composable private fun bar(tab: String, master: Boolean = true, content: @Composable () -> Unit) = Column(Modifier.fillMaxSize().background(C.Bg)) { Box(Modifier.weight(1f)) { content() }; BottomBar(tab, master) {} }

private val issued = listOf(IssuedCard("RC-000104-J6PC", now, null, null), IssuedCard("RC-000103-M4TR", now, null, null), IssuedCard("RC-000102-V8HN", now - 48 * H, now - 24 * H, "Dayana Pérez Acosta"), IssuedCard("RC-000101-B2WZ", now - 48 * H, now - 24 * H, "Luis Alberto Cruz Vega", true))
@Composable private fun cards(s: CardsState) = bar("cards") { CardsScreen(s, false, null, {}, {}, {}, {}, {}, { _, _ -> }, {}) }

private val screens: List<Pair<String, @Composable () -> Unit>> = listOf(
    "01-login" to { LoginScreen(false, null) { _, _ -> } }, "02-gerente" to { RegisterScreen(false, null) { _, _, _ -> } },
    "03-cambiar-clave" to { ChangePasswordScreen(false, "La contraseña actual no es correcta", { _, _ -> }, {}) },
    "04-inicio" to { bar("home") { HomeScreen(home, {}, {}) } },
    "05-inicio-vendedor" to { bar("home", false) { HomeScreen(home.copy(name = "Ernesto Ruiz", online = true, rejected = 1, negatives = 1, isMaster = false, recent = home.recent.filter { !it.isIn }), {}, {}) } },
    "45-inicio-lleno" to { bar("home") { HomeScreen(home.copy(online = true, rejected = 1, negatives = 1, totals = DayTotals(1_345_125_00, 45_125_00, 1_420_00), since = now), {}, {}) } },
    "46-cliente-vendedor" to { bar("clients", false) { ClientScreen(yan, lines.filter { !it.m.isIn }, false, {}, {}) } }, "47-tarjeta-sin-cliente" to { FreeCardScreen("RC-000152-Q9XD", {}, {}) },
    "48-tarjetas" to { cards(CardsState(issued, picked = setOf("RC-000104-J6PC", "RC-000103-M4TR"))) }, "49-tarjetas-exportando" to { cards(CardsState(issued, picked = setOf("RC-000104-J6PC"), step = "Exportando 3 de 12")) },
    "50-tarjetas-vacio" to { cards(CardsState(emptyList())) }, "51-tarjeta" to { CardViewScreen(issued[0], CardsState(issued), false, null, {}, {}, {}, {}) }, "52-generar-tarjetas" to { NewCardsScreen(false, null, {}) {} },
    "53-tarjetas-exportadas" to { cards(CardsState(issued, picked = setOf("RC-000104-J6PC"), saved = listOf(android.net.Uri.EMPTY))) },
    "54-retirar-importe" to { AmountScreen(yan, false, null, {}, { _, _, _ -> }, "1200") }, "55-retirar-grande" to { AmountScreen(yan.copy(balance = 9_999_999_99), false, null, {}, { _, _, _ -> }, "1234567.50", "48") },
    "06-lector" to { ScannerScreen("Leer tarjeta", {}, {}, camera = { _, _ -> }) },
    "07-tarjeta-nueva" to { NewCardScreen("RC-000152-Q9XD", OpeningDefaults(rate = 950_00), emptySet(), false, null, {}) { _, _ -> } },
    "08-tarjeta-ocupada" to { CardTakenScreen("RC-000131-M4TR", false, clients[2], {}, {}, {}) },
    "09-cliente" to { bar("clients") { ClientScreen(yan, lines, true, {}, {}) } },
    "10-cliente-negativo" to { bar("clients") { ClientScreen(yan.copy(balance = -40_00, cardCode = null), emptyList(), false, {}, {}) } },
    "11-retirar" to { AmountScreen(yan, false, null, {}, { _, _, _ -> }, "1200", "4827") }, "12-insuficiente" to { AmountScreen(yan, false, null, {}, { _, _, _ -> }, "5000") },
    "38-retirar-pin-mal" to { AmountScreen(yan, false, null, {}, { _, _, _ -> }, "1200", "4820") }, "39-retirar-sin-pin" to { AmountScreen(yan.copy(pin = ""), false, null, {}, { _, _, _ -> }, "1200") },
    "40-retirar-error" to { AmountScreen(yan, false, "No se cobró: el saldo ya no alcanza. Disponible: 500.00 CUP", {}, { _, _, _ -> }, "1200", "4827") },
    "13-asignar" to { DepositScreen(yan, null, false, null, {}, { _, _, _ -> }, "50") },
    "36-asignar-pin-mal" to { DepositScreen(yan, 950_00, false, null, {}, { _, _, _ -> }, "50", "4820") }, "37-asignar-sin-pin" to { DepositScreen(yan.copy(pin = ""), 950_00, false, null, {}, { _, _, _ -> }, "50") },
    "14-recibo" to { ReceiptScreen(Receipt(mv("5", false, 1200_00, 0, 1), yan, 4500_00), false, {}, {}) },
    "15-historial" to { HistoryScreen(yan, lines) {} }, "56-historial-vendedor" to { HistoryScreen(yan, lines.filter { !it.m.isIn }, true) {} }, "16-clientes" to { bar("clients") { ClientsScreen(clients, true) {} } }, "57-clientes-vendedor" to { bar("clients", false) { ClientsScreen(clients, false) {} } },
    "17-editar-cliente" to { EditClientScreen(yan, emptySet(), false, null, {}, { _, _ -> }, {}, {}) },
    "18-usuarios" to { bar("users") { UsersScreen(UsersState(users), {}, {}, {}) } }, "19-usuario" to { UserFormScreen(null, false, false, null, {}) { _, _, _, _, _ -> } },
    "60-usuario-master" to { UserFormScreen(users[0].copy(username = "master"), false, false, null, {}) { _, _, _, _, _ -> } },
    "62-aplicaciones" to { AppsScreen("1.8.10", "1.2.3", false, null, {}, {}) {} },
    "20-sincronizar" to { SyncScreen(SyncState(online = false), now - 95_000_000, now - 93_600_000, queue, {}) {} },
    "25-asignar-lleno" to { DepositScreen(yan.copy(balance = 45_125_00), 950_00, false, null, {}, { _, _, _ -> }, "50") },
    "58-asignar-autorizar" to { DepositScreen(yan, 950_00, false, null, {}, { _, _, _ -> }, "50", "48") },
    "61-retirando" to { AmountScreen(yan, true, null, {}, { _, _, _ -> }, "1200", "4827") },
    "59-asignar-error" to { DepositScreen(yan, 950_00, false, "PIN inválido", {}, { _, _, _ -> }, "10526.31", "4827") },
    "26-configuracion" to { SettingsScreen(OpeningDefaults(rate = 950_00), false, null, {}) {} },
    "27-recibo-asignar" to { mv("8", true, 45_125_00, 0).copy(usd = 50_00, rate = 950_00, fee = 5_00).let { ReceiptScreen(Receipt(it, yan, 0), true, {}, {}) } },
    "21-por-revisar" to { SyncScreen(SyncState(), now, now, listOf(op(9, Op.CARD_ASSIGN, "Beto Sosa", "Tarjeta RC-000001-AAAA", "La tarjeta RC-000001-AAAA ya pertenece a Ana Ruiz")), {}) {} }
)

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RC(application = Application::class, qualifiers = "es-w390dp-h844dp-xhdpi")
class CapturasTest(private val name: String) {
    @get:Rule val rule = createComposeRule()

    @Test fun normal() = shoot("")
    @Test @RC(qualifiers = "es-w360dp-h620dp-xhdpi") fun pequeno() = shoot("-p")

    private fun shoot(suffix: String) {
        if (name == "06-lector") Shadows.shadowOf(androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()).grantPermissions(android.Manifest.permission.CAMERA)
        rule.setContent { MonederoTheme { screens.first { it.first == name }.second() } }
        // Las caras de la tarjeta se dibujan en segundo plano.
        if (name == "51-tarjeta" || name == "52-generar-tarjetas") rule.waitUntil(20_000) { rule.onAllNodes(hasContentDescription("Reverso de la tarjeta")).fetchSemanticsNodes().isNotEmpty() }
        rule.onRoot().captureRoboImage(System.getProperty("monedero.shots") + "/$name$suffix.png")
    }

    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0}") fun names() = screens.map { arrayOf(it.first) }
    }
}
