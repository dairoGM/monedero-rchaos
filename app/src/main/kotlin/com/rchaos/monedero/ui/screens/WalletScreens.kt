package com.rchaos.monedero.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rchaos.monedero.R
import com.rchaos.monedero.data.ClientRow
import com.rchaos.monedero.data.DayTotals
import com.rchaos.monedero.data.Money
import com.rchaos.monedero.data.MovementEntity
import com.rchaos.monedero.data.MovementStatus
import com.rchaos.monedero.data.RecentRow
import com.rchaos.monedero.data.Receipt
import com.rchaos.monedero.ui.*

data class HomeState(val name: String, val online: Boolean, val pending: Int, val rejected: Int, val negatives: Int, val totals: DayTotals, val recent: List<RecentRow>)

@Composable
fun HomeScreen(s: HomeState, go: (String) -> Unit, onLogout: () -> Unit) = Page(inBar = true) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T(Dates.today(), 14, C.Muted); H("Hola, ${s.name.substringBefore(' ')}", 23) }
        IconBtn(Ic.Exit, "Cerrar sesión", onLogout, border = C.Line)
    }
    Column(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) {
        if (!s.online) Banner(Ic.Offline, if (s.pending == 0) "Sin conexión. Puedes seguir trabajando" else "Sin conexión: ${plural(s.pending, "cambio", "cambios")} en espera", { go("sync") })
        if (s.rejected > 0) Banner(Ic.Warn, "${plural(s.rejected, "cambio", "cambios")} por revisar", { go("sync") }, C.Out, C.OutTint)
        if (s.negatives > 0) Banner(Ic.Warn, "${plural(s.negatives, "cliente", "clientes")} con saldo negativo", { go("clients") }, C.Out, C.OutTint)
    }
    Column(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).border(1.dp, C.GoldLine, RoundedCornerShape(20.dp)).clickable(role = Role.Button) { go("scan") }) {
        Image(painterResource(R.drawable.tarjeta_frente), null, Modifier.fillMaxWidth().aspectRatio(1.51f).clipToBounds().scale(1.05f), contentScale = ContentScale.Crop)
        Row(Modifier.fillMaxWidth().height(60.dp).background(C.GoldBrush), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Icn(Ic.Scan, C.OnGold, 24.dp); T("Leer tarjeta", 18, C.OnGold, W7)
        }
    }
    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(12.dp)) {
        Panel(Modifier.weight(1f), pad = 14.dp) { T("Asignado hoy", 14, C.Muted); T(Money.show(s.totals.totalIn), 19, C.In, W7, lines = 1) }
        Panel(Modifier.weight(1f), pad = 14.dp) { T("Retirado hoy", 14, C.Muted); T(Money.show(s.totals.totalOut), 19, C.Out, W7, lines = 1) }
    }
    H("Últimos movimientos", 16, Modifier.padding(top = 18.dp))
    if (s.recent.isEmpty()) T("Todavía no hay movimientos. Lee una tarjeta para empezar.", 14, C.Muted, modifier = Modifier.padding(top = 8.dp))
    s.recent.forEach { m -> MovementLine(m.isIn, m.name, Dates.dayTime(m.at), m.cents, null, m.status) { go("client/${m.clientId}") } }
}

fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

@Composable
fun NewCardScreen(code: String, busy: Boolean, error: String?, onBack: () -> Unit, onAssign: (String, String) -> Unit) {
    var first by rememberSaveable { mutableStateOf("") }
    var last by rememberSaveable { mutableStateOf("") }
    val ready = first.isNotBlank() && last.isNotBlank()
    Page(bottom = {
        T("La tarjeta queda ligada solo a este cliente y empieza con saldo $0.00.", 14, C.Muted, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
        GoldButton("Asignar tarjeta", { onAssign(first, last) }, enabled = ready, busy = busy)
    }) {
        Header("Tarjeta nueva", onBack); Gap(8.dp)
        Panel(border = C.GoldLine) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Icn(Ic.Check, C.In, 18.dp); T("Tarjeta libre", 14, C.In, W6) }
            Gap(6.dp); T(code, 24, C.Gold, W7, spacing = 1.sp); Gap(4.dp)
            T("No pertenece a ningún cliente.", 14, C.Muted)
        }
        Gap(26.dp); H("¿A quién se la asignas?", 20); Gap(18.dp)
        Field("Nombre", first, { first = it }, caps = KeyboardCapitalization.Words); Gap(16.dp)
        Field("Apellidos", last, { last = it }, caps = KeyboardCapitalization.Words, ime = ImeAction.Done, onDone = { if (ready && !busy) onAssign(first, last) })
        ErrorLine(error)
    }
}

@Composable
fun CardTakenScreen(code: String, retired: Boolean, owner: ClientRow, onBack: () -> Unit, onScan: () -> Unit, onOwner: () -> Unit) = Page(bottom = {
    GoldButton("Leer otra tarjeta", onScan, icon = Ic.Scan); GhostButton("Ver ese cliente", onOwner)
}) {
    Header(if (retired) "Tarjeta anulada" else "Cambiar tarjeta", onBack); Gap(8.dp)
    Panel { T("Tarjeta leída", 14, C.Muted); Gap(4.dp); T(code, 24, weight = W7, spacing = 1.sp) }
    Gap(16.dp)
    if (retired) Alert("Esta tarjeta ya no sirve", "Fue reemplazada por otra. El saldo está en la tarjeta nueva del cliente.")
    else Alert("Esta tarjeta ya tiene dueño", "Cada tarjeta pertenece a un solo cliente. No se puede asignar otra vez.")
    Gap(16.dp)
    Panel(pad = 14.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(owner.name); Column { T(if (retired) "Era de" else "Pertenece a", 13, C.Muted); T(owner.name, 16, weight = W6) }
        }
    }
}

/** Movimiento con el saldo que quedo despues de el. */
data class Line(val m: MovementEntity, val balance: Long)

fun withBalance(movements: List<MovementEntity>): List<Line> {
    var b = 0L
    return movements.asReversed().map { m ->
        if (m.status != MovementStatus.REJECTED) b += if (m.isIn) m.cents else -m.cents
        Line(m, b)
    }.asReversed()
}

@Composable
fun ClientScreen(c: ClientRow, lines: List<Line>, isMaster: Boolean, onBack: () -> Unit, go: (String) -> Unit) = Page(inBar = true) {
    Header("Cliente", onBack) { if (isMaster) IconBtn(Ic.Edit, "Editar cliente", { go("edit/${c.id}") }) }
    Gap(6.dp); WalletCard(c); Gap(16.dp)
    if (!c.active) Alert("Cliente desactivado", "No se le puede asignar ni retirar saldo.")
    else {
        if (c.balance < 0) { Alert("Saldo negativo", "Se cobró desde dos teléfonos sin conexión. Asigna saldo para cubrirlo."); Gap(12.dp) }
        if (c.cardCode == null) { GoldButton("Asignar una tarjeta", { go("scan?client=${c.id}") }, icon = Ic.Scan); Gap(12.dp) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GoldButton("Retirar", { go("amount/${c.id}/false") }, Modifier.weight(1f), Ic.Up, enabled = c.balance > 0)
            GhostButton("Asignar saldo", { go("amount/${c.id}/true") }, Modifier.weight(1f), Ic.Down)
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        H("Movimientos", 16, Modifier.weight(1f))
        if (lines.isNotEmpty()) Row(Modifier.height(48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { go("history/${c.id}") }.padding(start = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            T("Ver historial", 14, C.Gold, W6); Icn(Ic.Next, C.Gold, 16.dp)
        }
    }
    if (lines.isEmpty()) T("Aún no tiene movimientos.", 14, C.Muted, modifier = Modifier.padding(top = 8.dp))
    lines.take(3).forEach { MovementLine(it.m.isIn, if (it.m.isIn) "Asignación" else "Retiro", Dates.dayTime(it.m.at), it.m.cents, it.balance, it.m.status) }
}

@Composable
fun AmountScreen(c: ClientRow, isIn: Boolean, busy: Boolean, error: String?, onBack: () -> Unit, onSave: (Long, String) -> Unit, initial: String = "") {
    var text by rememberSaveable { mutableStateOf(initial) }
    var note by rememberSaveable { mutableStateOf("") }
    val cents = Money.parse(text)
    val short = !isIn && cents > c.balance
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg).statusBarsPadding().navigationBarsPadding()) {
        val key = ((maxHeight - 430.dp) / 4).coerceIn(46.dp, 62.dp)
        Column(Modifier.fillMaxSize().padding(24.dp, 12.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Header(if (isIn) "Asignar saldo" else "Retirar saldo", onBack); Gap(4.dp)
                ClientStrip(c); Gap(10.dp)
                T(if (isIn) "Saldo a sumar" else "Consumo a descontar", 14, C.Muted, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
                T(Money.typing(text), if (text.length > 9) 38 else 48, if (short) C.Out else if (text.isEmpty()) C.Muted else C.Text, W7, Modifier.fillMaxWidth(), TextAlign.Center, 1, (-1).sp)
                Gap(8.dp)
                if (error != null) Alert(error, "")
                else if (short) Alert("Saldo insuficiente", "Faltan ${Money.show(cents - c.balance)} para cubrir este consumo.")
                else {
                    Field("Nota", note, { note = it.take(200) }, if (isIn) "Nota (opcional), ej.: pago en efectivo" else "Nota (opcional), ej.: almuerzo", caps = KeyboardCapitalization.Sentences, ime = ImeAction.Done, showLabel = false)
                    Row(Modifier.padding(4.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        T("Saldo después", 15, C.Muted, modifier = Modifier.weight(1f)); T(Money.show(c.balance + if (isIn) cents else -cents), 18, C.Gold, W7)
                    }
                }
            }
            Keypad(key) { text = Money.press(text, it) }; Gap(12.dp)
            GoldButton((if (isIn) "Asignar" else "Retirar") + if (cents > 0) " " + Money.show(cents) else "", { onSave(cents, note) }, enabled = cents > 0 && !short, busy = busy)
        }
    }
}

@Composable
fun ReceiptScreen(r: Receipt, sent: Boolean, onScan: () -> Unit, onClient: () -> Unit) = Page(bottom = {
    GoldButton("Leer otra tarjeta", onScan, icon = Ic.Scan); GhostButton("Volver al cliente", onClient)
}) {
    val m = r.movement
    Column(Modifier.fillMaxWidth().padding(top = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(92.dp).clip(CircleShape).background(C.GoldBrush), Alignment.Center) { Icn(Ic.Check, C.OnGold, 48.dp) }
        Gap(20.dp); H(if (m.isIn) "Saldo asignado" else "Retiro registrado", 24); Gap(8.dp)
        T(Money.signed(m.cents, m.isIn), if (m.cents >= 100_000_00L) 36 else 46, if (m.isIn) C.In else C.Out, W7, lines = 1, spacing = (-1).sp)
    }
    Gap(26.dp)
    Panel {
        InfoRow("Cliente", r.client.name); InfoRow("Tarjeta", m.cardCode ?: "Sin tarjeta")
        InfoRow("Saldo anterior", Money.show(r.before)); InfoRow("Saldo nuevo", Money.show(r.before + if (m.isIn) m.cents else -m.cents), C.Gold)
        if (m.note.isNotEmpty()) InfoRow("Nota", m.note)
        InfoRow("Registrado por", m.by); InfoRow("Fecha", "${Dates.full(m.at)}, ${Dates.time(m.at)}")
    }
    Gap(16.dp)
    val color = if (sent) C.In else C.Gold
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Icn(if (sent) Ic.Check else Ic.Clock, color, 18.dp); T(if (sent) "Sincronizado" else "Guardado en el teléfono, por sincronizar", 14, color, W6)
    }
}

@Composable
fun HistoryScreen(c: ClientRow, lines: List<Line>, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val shown = remember(lines, tab) { lines.filter { tab == 0 || it.m.isIn == (tab == 1) }.groupBy { Dates.day(it.m.at) } }
    val valid = lines.filter { it.m.status != MovementStatus.REJECTED }
    LazyColumn(Modifier.fillMaxSize().background(C.Bg).statusBarsPadding().navigationBarsPadding(), contentPadding = PaddingValues(24.dp, 12.dp)) {
        item {
            Header("Historial", onBack); Gap(4.dp); ClientStrip(c); Gap(12.dp)
            Row {
                Column(Modifier.weight(1f)) { T("Total asignado", 14, C.Muted); T(Money.show(valid.filter { it.m.isIn }.sumOf { it.m.cents }), 19, C.In, W7) }
                Column(Modifier.weight(1f)) { T("Total retirado", 14, C.Muted); T(Money.show(valid.filter { !it.m.isIn }.sumOf { it.m.cents }), 19, C.Out, W7) }
            }
            Gap(14.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Todo", "Asignaciones", "Retiros").forEachIndexed { i, t -> Chip(t, tab == i) { tab = i } } }
            if (shown.isEmpty()) T("No hay movimientos para mostrar.", 14, C.Muted, modifier = Modifier.padding(top = 20.dp))
        }
        shown.forEach { (day, list) ->
            item(day) { T(day, 14, C.Gold, W6, Modifier.padding(top = 16.dp)) }
            items(list, { it.m.id }) {
                MovementLine(it.m.isIn, if (it.m.isIn) "Asignación" else "Retiro", listOf(Dates.time(it.m.at), it.m.by.substringBefore(' '), it.m.note).filter(String::isNotEmpty).joinToString(", "), it.m.cents, it.balance, it.m.status)
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}
