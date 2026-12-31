package com.rchaos.monedero.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rchaos.monedero.R
import com.rchaos.monedero.data.Check
import com.rchaos.monedero.data.ClientRow
import com.rchaos.monedero.data.DayTotals
import com.rchaos.monedero.data.Exchange
import com.rchaos.monedero.data.Money
import com.rchaos.monedero.data.MovementEntity
import com.rchaos.monedero.data.MovementStatus
import com.rchaos.monedero.data.OpeningDefaults
import com.rchaos.monedero.data.RecentRow
import com.rchaos.monedero.data.Receipt
import com.rchaos.monedero.ui.*

data class HomeState(val name: String, val online: Boolean, val pending: Int, val rejected: Int, val negatives: Int, val totals: DayTotals, val recent: List<RecentRow>, val isMaster: Boolean = false, val since: Long? = null, val seen: Long? = null)

@Composable
fun HomeScreen(s: HomeState, go: (String) -> Unit, onLogout: () -> Unit, busy: Boolean = false, error: String? = null, onReset: () -> Unit = {}) = Page(inBar = true) {
    var ask by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T(Dates.today(), 14, C.Muted); H("Hola, ${s.name.substringBefore(' ')}", 23) }
        HomeMenu(s.isMaster, go, onLogout)
    }
    // Lleva a lo que esta en espera o fue rechazado.
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClickLabel = "Ver la conexión") { go("sync") }.padding(vertical = 8.dp), Arrangement.spacedBy(2.dp)) {
        if (s.online && s.pending > 0) NetStatus(true, "En línea, ${plural(s.pending, "cambio", "cambios")} en espera") else NetStatus(s.online)
        LastOnline(s.online, s.seen)
    }
    Column(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp)) {
        if (!s.online) Banner(Ic.Offline, if (s.pending == 0) "Sin conexión. Puedes seguir trabajando" else "Sin conexión: ${plural(s.pending, "cambio", "cambios")} en espera", { go("sync") })
        if (s.rejected > 0) Banner(Ic.Warn, "${plural(s.rejected, "cambio", "cambios")} por revisar", { go("sync") }, C.Out, C.OutTint)
        if (s.isMaster && s.negatives > 0) Banner(Ic.Warn, "${plural(s.negatives, "cliente", "clientes")} con saldo negativo", { go("clients") }, C.Out, C.OutTint)
    }
    Column(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).border(1.dp, C.GoldLine, RoundedCornerShape(20.dp)).clickable(role = Role.Button) { go("scan") }) {
        Image(painterResource(R.drawable.tarjeta_frente), null, Modifier.fillMaxWidth().aspectRatio(1.51f).clipToBounds().scale(1.05f), contentScale = ContentScale.Crop)
        Row(Modifier.fillMaxWidth().height(60.dp).background(C.GoldBrush), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Icn(Ic.Scan, C.OnGold, 24.dp); T("Leer tarjeta", 18, C.OnGold, W7)
        }
    }
    TotalsPanel(s.totals, s.since, if (s.isMaster) ({ ask = true }) else null, busy)
    ErrorLine(error)
    H(if (s.isMaster) "Últimos movimientos" else "Últimos retiros", 16, Modifier.padding(top = 18.dp))
    if (s.recent.isEmpty()) T((if (s.isMaster) "Todavía no hay movimientos." else "Todavía no hay retiros.") + " Lee una tarjeta para empezar.", 14, C.Muted, modifier = Modifier.padding(top = 8.dp))
    s.recent.forEach { m -> MovementLine(m.isIn, m.name, Dates.dayTime(m.at), m.cents, null, m.status) { go("client/${m.clientId}") } }
    if (ask) Confirm("¿Reiniciar los totales de hoy?", "Vuelven a cero en todos los teléfonos y cuentan desde este momento. Los saldos y el historial no cambian.\n\nNo se puede deshacer.", "Reiniciar", { ask = false; onReset() }, { ask = false })
}

/** Menú de Inicio. La configuración es solo del gerente. */
@Composable
private fun HomeMenu(isMaster: Boolean, go: (String) -> Unit, onLogout: () -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    @Composable fun item(ic: Ic, label: String, onClick: () -> Unit) = DropdownMenuItem(
        { T(label, 15, weight = W6) }, { open = false; onClick() }, Modifier.height(54.dp), leadingIcon = { Icn(ic, C.Gold, 21.dp) }, contentPadding = PaddingValues(start = 18.dp, end = 26.dp))
    IconBtn(Ic.Menu, "Menú", { open = true }, border = C.Line)
    DropdownMenu(open, { open = false }, offset = DpOffset(0.dp, 8.dp), shape = RoundedCornerShape(18.dp), containerColor = C.Surface, border = BorderStroke(1.dp, C.Line)) {
        item(Ic.Share, "App para clientes") { go("apps") }
        if (isMaster) item(Ic.Gear, "Configuración") { go("settings") }
        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = C.Line)
        item(Ic.Exit, "Cerrar sesión", onLogout)
    }
}

/** Totales del día: los USD recibidos como cifra principal y debajo el movimiento en CUP. Sin [onReset], para el vendedor, solo los retiros. */
@Composable
private fun TotalsPanel(t: DayTotals, since: Long?, onReset: (() -> Unit)?, busy: Boolean) = Column(
    Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Surface).border(1.dp, C.Line, RoundedCornerShape(20.dp))
) {
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, top = 16.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { H(if (onReset != null) "Totales de hoy" else "Retiros de hoy", 16); since?.let { T("Desde las ${Dates.time(it)}", 13, C.Muted) } }
        if (onReset != null) TextAction(Ic.Sync, "Reiniciar", "Reiniciar totales", Modifier.height(40.dp).clip(CircleShape).border(1.dp, C.Line, CircleShape), !busy, onReset)
    }
    Column(Modifier.padding(start = 18.dp, top = 16.dp, end = 18.dp, bottom = 16.dp).semantics(mergeDescendants = true) {}) {
        if (onReset != null) { T("Recibido", 13, C.Muted); Big(Money.num(t.usdIn), "USD", 30, if (t.usdIn == 0L) C.Muted else C.Text) }
        else { T("Retirado", 13, C.Muted); Big(Money.num(t.totalOut), "CUP", 30, if (t.totalOut == 0L) C.Muted else C.Out) }
    }
    if (onReset == null) return@Column
    HorizontalDivider(color = C.Line)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Las dos cifras comparten tamaño: el mayor con el que la más larga cabe entera en su mitad.
        val measurer = rememberTextMeasurer()
        fun wide(text: String, size: Int, weight: FontWeight) = measurer.measure(text, textStyle(size, weight), maxLines = 1, softWrap = false).size.width
        val density = LocalDensity.current
        val room = constraints.maxWidth / 2 - with(density) { 33.dp.roundToPx() }
        val size = (19 downTo 11).firstOrNull { n -> listOf(t.totalIn, t.totalOut).all { wide(Money.num(it), n, W7) <= room } } ?: 11
        // Con la letra del teléfono en grande la moneda baja a su propia línea, en las dos a la vez.
        val unitBelow = listOf("Asignado", "Retirado").maxOf { wide(it, 13, W5) } + wide("CUP", 12, W6) + with(density) { 28.dp.roundToPx() } > room
        Row(Modifier.height(IntrinsicSize.Min)) {
            TotalCell(Ic.Down, "Asignado", t.totalIn, C.In, size, unitBelow)
            VerticalDivider(color = C.Line)
            TotalCell(Ic.Up, "Retirado", t.totalOut, C.Out, size, unitBelow)
        }
    }
}

@Composable
private fun RowScope.TotalCell(ic: Ic, label: String, cents: Long, color: Color, size: Int, unitBelow: Boolean) = Column(Modifier.weight(1f).padding(start = 18.dp, top = 14.dp, end = 14.dp, bottom = 16.dp).semantics(mergeDescendants = true) {}) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icn(ic, color, 15.dp); T(label, 13, C.Muted, modifier = Modifier.weight(1f), lines = 1); if (!unitBelow) T("CUP", 12, C.Muted, W6) }
    Gap(4.dp); T(Money.num(cents), size, if (cents == 0L) C.Muted else color, W7, lines = 1)
    if (unitBelow) T("CUP", 12, C.Muted, W6)
}

fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

/** Primera entrega de una tarjeta nueva. */
class OpeningForm(usd: String = "", rate: String = "", fee: String = "", tried: Boolean = false) {
    var usd by mutableStateOf(usd); var rate by mutableStateOf(rate); var fee by mutableStateOf(fee); var tried by mutableStateOf(tried)
    val usdError get() = Check.amount(usd, "Escribe el importe en USD")
    val rateError get() = Check.amount(rate, "Escribe la tasa de cambio")
    val feeError get() = Check.fee(fee)
    /** null mientras falte o esté mal algun dato. */
    val exchange get() = if (usdError != null || rateError != null || feeError != null) null else Exchange(Check.hundredths(usd)!!, Check.hundredths(rate)!!, Check.hundredths(fee)!!)

    companion object {
        val Saver = listSaver<OpeningForm, Any>({ listOf(it.usd, it.rate, it.fee, it.tried) }, { OpeningForm(it[0] as String, it[1] as String, it[2] as String, it[3] as Boolean) })
    }
}

@Composable
fun NewCardScreen(code: String, defaults: OpeningDefaults, pins: Set<String>, busy: Boolean, error: String?, onBack: () -> Unit, o: OpeningForm = rememberSaveable(saver = OpeningForm.Saver) { OpeningForm(usd = Money.typed(defaults.usd), rate = defaults.rate?.let(Money::typed).orEmpty(), fee = Money.typed(defaults.fee)) }, onAssign: (ClientData, Exchange) -> Unit) {
    val f = rememberSaveable(saver = ClientForm.Saver) { ClientForm(pin = Check.newPin(pins)) }
    f.taken = pins
    val save = { o.tried = true; f.submit { d -> o.exchange?.let { onAssign(d, it) } } }
    Page(bottom = {
        T("La tarjeta queda ligada solo a este cliente.", 14, C.Muted, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
        GoldButton("Asignar tarjeta", save, busy = busy)
    }) {
        Header("Tarjeta nueva", onBack); Gap(8.dp)
        Panel(border = C.GoldLine) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Icn(Ic.Check, C.In, 18.dp); T("Tarjeta libre", 14, C.In, W6) }
            Gap(6.dp); T(code, 24, C.Gold, W7, spacing = 1.sp); Gap(4.dp)
            T("No pertenece a ningún cliente.", 14, C.Muted)
        }
        Gap(26.dp); H("¿A quién se la asignas?", 20); Gap(18.dp)
        ClientFields(f, ImeAction.Next)
        Gap(28.dp); H("PIN del cliente", 20); Gap(6.dp)
        T("Lo generó la app y puedes cambiarlo. Dáselo al cliente: hace falta para asignar y retirar saldo.", 14, C.Muted); Gap(18.dp)
        PinField(f)
        Gap(28.dp); H("Saldo de apertura", 20); Gap(6.dp)
        T("Se recibe en USD y se acredita en CUP.", 14, C.Muted); Gap(18.dp)
        Field("Importe recibido", o.usd, { o.usd = it }, "0.00", keyboard = KeyboardType.Decimal, unit = "USD", error = o.usdError, showError = o.tried); Gap(16.dp)
        Field("Tasa de cambio", o.rate, { o.rate = it }, "CUP por cada USD", keyboard = KeyboardType.Decimal, unit = "CUP", error = o.rateError, showError = o.tried)
        Gap(16.dp)
        Field("Porcentaje de apertura", o.fee, { o.fee = it }, "0", keyboard = KeyboardType.Decimal, unit = "%", ime = ImeAction.Done, error = o.feeError, showError = o.tried)
        o.exchange?.let { Gap(18.dp); ExchangePanel(it) }
        ErrorLine(error)
    }
}

data class ClientData(val first: String, val last: String, val phone: String = "", val whatsapp: String = "", val pin: String = "")

class ClientForm(first: String = "", last: String = "", phone: String = "", whatsapp: String = "", same: Boolean = false, tried: Boolean = false, pin: String = "", private val old: String? = null) {
    var first by mutableStateOf(first); var last by mutableStateOf(last)
    var phone by mutableStateOf(phone); var whatsapp by mutableStateOf(whatsapp)
    /** WhatsApp usa el mismo numero que el telefono. */
    var same by mutableStateOf(same)
    var tried by mutableStateOf(tried)
    var pin by mutableStateOf(pin)
    /** Los PIN de los demas clientes. */
    var taken: Set<String> = emptySet()
    /** El guardado no se revisa: un cliente anterior al PIN se puede editar sin ponerselo. */
    val pinError get() = if (pin == old) null else Check.pin(pin, taken)
    val firstError get() = Check.name(first, "el nombre")
    val lastError get() = Check.name(last, "los apellidos")
    val phoneError get() = Check.phone(phone) ?: if (same && phone.isBlank()) "Escribe el teléfono o desmarca la casilla" else null
    val whatsappError get() = if (same) null else Check.phone(whatsapp)
    val data get() = ClientData(Check.tidy(first), Check.tidy(last), Check.digits(phone), Check.digits(if (same) phone else whatsapp), pin)

    fun submit(save: (ClientData) -> Unit) {
        tried = true
        if (listOf(firstError, lastError, phoneError, whatsappError, pinError).all { it == null }) save(data)
    }

    companion object {
        fun of(c: ClientRow) = ClientForm(c.firstName, c.lastName, c.phone, c.whatsapp, c.phone.isNotEmpty() && c.phone == c.whatsapp, pin = c.pin, old = c.pin)
        val Saver = listSaver<ClientForm, Any?>({ listOf(it.first, it.last, it.phone, it.whatsapp, it.same, it.tried, it.pin, it.old) },
            { ClientForm(it[0] as String, it[1] as String, it[2] as String, it[3] as String, it[4] as Boolean, it[5] as Boolean, it[6] as String, it[7] as? String) })
    }
}

@Composable
fun PinField(f: ClientForm) {
    Field("PIN", f.pin, { v -> f.pin = v.filter { it in '0'..'9' }.take(4) }, "4 números", keyboard = KeyboardType.Number, error = f.pinError, showError = f.tried || f.pin.length == 4,
        action = Triple(Ic.Sync, "Generar", if (f.pin.isEmpty()) "Generar PIN" else "Generar otro PIN"), onAction = { f.pin = Check.newPin(f.taken + f.pin) })
}

@Composable
fun ClientFields(f: ClientForm, last: ImeAction = ImeAction.Done) = Column {
    Field("Nombre", f.first, { f.first = it }, caps = KeyboardCapitalization.Words, error = f.firstError, showError = f.tried); Gap(16.dp)
    Field("Apellidos", f.last, { f.last = it }, caps = KeyboardCapitalization.Words, error = f.lastError, showError = f.tried); Gap(16.dp)
    Field("Teléfono (opcional)", f.phone, { f.phone = it }, "Ej.: +53 5 1234567", keyboard = KeyboardType.Phone, ime = if (f.same) last else ImeAction.Next, error = f.phoneError, showError = f.tried); Gap(6.dp)
    CheckRow("WhatsApp es el mismo número", f.same) { f.same = it }
    if (!f.same) { Gap(6.dp); Field("WhatsApp (opcional)", f.whatsapp, { f.whatsapp = it }, "Ej.: +53 5 1234567", keyboard = KeyboardType.Phone, ime = last, error = f.whatsappError, showError = f.tried) }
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
        if (c.balance < 0) { Alert("Saldo negativo", "Se cobró desde dos teléfonos sin conexión. " + if (isMaster) "Asigna saldo para cubrirlo." else "Avisa al gerente."); Gap(12.dp) }
        if (isMaster && c.cardCode == null) { GoldButton("Asignar una tarjeta", { go("scan?client=${c.id}") }, icon = Ic.Scan); Gap(12.dp) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GoldButton("Retirar", { go("amount/${c.id}/false") }, Modifier.weight(1f), Ic.Up, enabled = c.balance > 0)
            if (isMaster) GhostButton("Asignar saldo", { go("amount/${c.id}/true") }, Modifier.weight(1f), Ic.Down)
        }
    }
    Gap(14.dp)
    // El vendedor no ve el PIN: lo escribe el cliente.
    if (isMaster || c.phone.isNotEmpty() || c.whatsapp.isNotEmpty()) Panel(pad = 12.dp) {
        if (isMaster) PinRow(c.pin)
        if (c.phone.isNotEmpty() || c.whatsapp.isNotEmpty()) {
            if (c.phone == c.whatsapp) InfoRow("Teléfono y WhatsApp", c.phone)
            else { if (c.phone.isNotEmpty()) InfoRow("Teléfono", c.phone); if (c.whatsapp.isNotEmpty()) InfoRow("WhatsApp", c.whatsapp) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        H(if (isMaster) "Movimientos" else "Retiros", 16, Modifier.weight(1f))
        if (lines.isNotEmpty()) Row(Modifier.height(48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { go("history/${c.id}") }.padding(start = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            T("Ver historial", 14, C.Gold, W6); Icn(Ic.Next, C.Gold, 16.dp)
        }
    }
    if (lines.isEmpty()) T(if (isMaster) "Aún no tiene movimientos." else "Aún no tiene retiros.", 14, C.Muted, modifier = Modifier.padding(top = 8.dp))
    lines.take(3).forEach { MovementLine(it.m.isIn, titleOf(it.m), it.m.withExchange(Dates.dayTime(it.m.at)), it.m.cents, it.balance, it.m.status) }
}

/** Oculto hasta tocarlo: quien atiende lo pregunta y despues lo compara. */
@Composable
private fun PinRow(pin: String) {
    var visible by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        T("PIN", 14, C.Muted); T(if (pin.isEmpty()) "Sin PIN" else if (visible) pin else "••••", 15, if (pin.isEmpty()) C.Muted else C.Text, W6, Modifier.weight(1f), TextAlign.End)
        if (pin.isNotEmpty()) IconBtn(Ic.Eye, if (visible) "Ocultar PIN" else "Mostrar PIN", { visible = !visible }, Modifier.offset(x = 12.dp), tint = if (visible) C.Gold else C.Muted)
    }
}

/** Retiro, en CUP, en dos pasos: quien atiende pone el importe y despues el cliente lo ve y escribe su PIN en el mismo telefono. [initialPin] abre el segundo paso. */
@Composable
fun AmountScreen(c: ClientRow, busy: Boolean, error: String?, onBack: () -> Unit, onSave: (Long, String, String) -> Unit, initial: String = "", initialPin: String? = null) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var note by rememberSaveable { mutableStateOf("") }
    var pin by rememberSaveable { mutableStateOf(initialPin.orEmpty()) }
    var handed by rememberSaveable { mutableStateOf(initialPin != null) }
    val cents = Money.parse(text)
    val short = cents > c.balance
    val back = { if (!busy) { handed = false; pin = "" } }
    BackHandler(handed, back)
    if (handed) PinPage(c, "Autorizar retiro", "Se van a retirar de tu saldo", null, "Retirando…", cents, pin, busy, error ?: if (short) "Saldo insuficiente" else null, back, ready = !short, { pin = it }, { onSave(cents, note, it) })
    else KeypadPage("Retirar saldo", c, onBack, { text = Money.press(text, it) }, { GoldButton("Siguiente", { handed = true }, enabled = cents > 0 && !short && c.pin.isNotEmpty()) }) {
        T("Monto a retirar", 14, C.Muted, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
        Big(Money.typing(text), "CUP", if (text.length > 7) 38 else 48, if (short) C.Out else if (text.isEmpty()) C.Muted else C.Text, Modifier.fillMaxWidth(), TextAlign.Center)
        Gap(8.dp)
        if (error != null) { Alert(error, ""); Gap(10.dp) }
        if (c.pin.isEmpty()) NoPin()
        else if (short) Alert("Saldo insuficiente", "Faltan ${Money.show(cents - c.balance)} para cubrir este retiro.")
        else {
            NoteField(note, "Nota (opcional), ej.: almuerzo") { note = it }
            BalanceAfter(c.balance - cents)
        }
    }
}

/** Lo que ve el cliente: cuanto se le va a retirar o asignar y donde escribir su PIN. No muestra su saldo. Al completar el PIN correcto llama a [onSave], sin boton. */
@Composable
private fun PinPage(c: ClientRow, title: String, lead: String, detail: String?, doing: String, cents: Long, pin: String, busy: Boolean, error: String?, onBack: () -> Unit, ready: Boolean, onPin: (String) -> Unit, onSave: (String) -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg).statusBarsPadding().navigationBarsPadding()) {
        // Si fallo, hay que volver a escribir el PIN para reintentar.
        LaunchedEffect(error) { if (error != null && !isWrong(pin, c)) onPin("") }
        val key = ((maxHeight - 430.dp) / 4).coerceIn(46.dp, 62.dp); val wrong = isWrong(pin, c)
        Column(Modifier.fillMaxSize().padding(24.dp, 12.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Header(title, onBack); Gap(6.dp)
                T(c.name, 16, weight = W6, align = TextAlign.Center, lines = 1); Gap(10.dp)
                T(lead, 14, C.Muted, align = TextAlign.Center)
                Big(Money.num(cents), "CUP", if (cents >= 100_000_00L) 34 else 44, C.Gold, Modifier.fillMaxWidth(), TextAlign.Center)
                if (detail != null) T(detail, 14, C.Muted, align = TextAlign.Center)
                Gap(14.dp)
                if (error != null) { Alert(error, ""); Gap(14.dp) }
                if (ready || wrong) { T(if (busy) doing else if (wrong) "PIN inválido" else if (error != null) "Escribe tu PIN para reintentarlo" else "Escribe tu PIN para autorizarlo", 16, if (wrong) C.Out else C.Text, W6, align = TextAlign.Center); Gap(14.dp) }
                PinDots(pin, wrong)
            }
            Keypad(key, dot = false) { k ->
                if (!busy) pressPin(pin, k).let { onPin(it); if (ready && k != '<' && it == c.pin) onSave(it) }
            }
            Gap(12.dp)
        }
    }

@Composable
private fun PinDots(pin: String, wrong: Boolean) = Row(Modifier.clearAndSetSemantics { contentDescription = "${pin.length} de 4 números" }, Arrangement.spacedBy(20.dp)) {
    repeat(4) { i -> Box(Modifier.size(18.dp).clip(CircleShape).then(if (i < pin.length) Modifier.background(if (wrong) C.Out else C.Text) else Modifier.border(1.5.dp, C.LineStrong, CircleShape))) }
}

private const val USD = 0
private const val RATE = 1

/** Asignacion, en los mismos dos pasos que el retiro. Entra en USD y se acredita en CUP con [defaultRate], que se puede cambiar. El teclado escribe en la casilla marcada. [initialPin] abre el segundo paso. */
@Composable
fun DepositScreen(c: ClientRow, defaultRate: Long?, busy: Boolean, error: String?, onBack: () -> Unit, onSave: (Exchange, String, String) -> Unit, initialUsd: String = "", initialPin: String? = null) {
    var usd by rememberSaveable { mutableStateOf(initialUsd) }
    var rate by rememberSaveable { mutableStateOf(defaultRate?.let(Money::typed).orEmpty()) }
    // La primera cifra sustituye la tasa propuesta; con "borrar" se corrige.
    var proposed by rememberSaveable { mutableStateOf(defaultRate != null) }
    var pin by rememberSaveable { mutableStateOf(initialPin.orEmpty()) }
    var handed by rememberSaveable { mutableStateOf(initialPin != null) }
    var box by rememberSaveable { mutableIntStateOf(USD) }
    var note by rememberSaveable { mutableStateOf("") }
    val ex = Exchange(Money.parse(usd), Money.parse(rate))
    val ready = ex.cents in 1..Money.MAX_CENTS
    val back = { if (!busy) { handed = false; pin = "" } }
    BackHandler(handed, back)
    if (handed) PinPage(c, "Autorizar asignación", "Se van a sumar a tu saldo", "${Money.usd(ex.usd)} a ${Money.short(ex.rate)} CUP", "Asignando…", ex.cents, pin, busy, error, back, ready, { pin = it }, { onSave(ex, note, it) })
    else KeypadPage("Asignar saldo", c, onBack, {
        if (box == RATE) { rate = Money.press(if (proposed && it != '<') "" else rate, it); proposed = false } else usd = Money.press(usd, it)
    }, {
        if (ex.usd > 0 && ex.rate == 0L && box != RATE) GoldButton("Escribir la tasa", { box = RATE })
        else GoldButton("Siguiente", { handed = true }, enabled = ready && c.pin.isNotEmpty())
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KeypadBox("Importe recibido", usd, "USD", box == USD, Modifier.weight(1f)) { box = USD }
            KeypadBox("Tasa de cambio", rate, "CUP", box == RATE, Modifier.weight(1f)) { box = RATE }
        }
        Gap(10.dp)
        if (error != null) { Alert(error, ""); Gap(10.dp) }
        if (c.pin.isEmpty()) NoPin()
        else if (ex.cents > Money.MAX_CENTS) Alert("El importe es demasiado grande", "")
        else {
            NoteField(note, "Nota (opcional), ej.: pago en efectivo") { note = it }
            Row(Modifier.padding(4.dp, 10.dp, 4.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) { T("Se acredita", 15, C.Muted, modifier = Modifier.weight(1f)); T(Money.show(ex.cents), 18, C.In, W7) }
            BalanceAfter(c.balance + ex.cents)
        }
    }
}

@Composable
private fun NoteField(note: String, hint: String, onChange: (String) -> Unit) =
    Field("Nota", note, { onChange(it.take(200)) }, hint, caps = KeyboardCapitalization.Sentences, ime = ImeAction.Done, showLabel = false)

@Composable
private fun BalanceAfter(cents: Long) = Row(Modifier.padding(4.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
    T("Saldo después", 15, C.Muted, modifier = Modifier.weight(1f)); T(Money.show(cents), 18, C.Gold, W7)
}

@Composable
private fun KeypadBox(label: String, text: String, unit: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.clip(RoundedCornerShape(16.dp)).background(if (on) C.GoldTint else C.Surface).border(1.dp, if (on) C.Gold else C.Line, RoundedCornerShape(16.dp))
        .selectable(on, role = Role.RadioButton, onClick = onClick).padding(14.dp, 12.dp)
) { T(label, 13, if (on) C.Gold else C.Muted, W6, lines = 1); Big(Money.typing(text), unit, if (text.length > 6) 20 else 28, if (text.isEmpty()) C.Muted else C.Text) }

private fun isWrong(pin: String, c: ClientRow) = pin.length == 4 && pin != c.pin

/** Aplica una tecla al PIN. Con uno completo, sea incorrecto o ya enviado, la primera cifra empieza otro. */
private fun pressPin(pin: String, key: Char): String = when {
    key == '<' -> pin.dropLast(1)
    key == '.' -> pin
    pin.length == 4 -> key.toString()
    else -> pin + key
}

@Composable
private fun NoPin() = Alert("Este cliente no tiene PIN", "Es obligatorio para asignar y retirar saldo. El gerente puede ponérselo en Editar cliente.")

@Composable
private fun KeypadPage(title: String, c: ClientRow, onBack: () -> Unit, onKey: (Char) -> Unit, button: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg).statusBarsPadding().navigationBarsPadding()) {
        val key = ((maxHeight - 430.dp) / 4).coerceIn(46.dp, 62.dp)
        Column(Modifier.fillMaxSize().padding(24.dp, 12.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Header(title, onBack); Gap(4.dp); ClientStrip(c); Gap(10.dp); content() }
            Keypad(key, onKey = onKey); Gap(12.dp); button()
        }
    }

/** Nombre del movimiento y, si lo hay, el cambio que se aplico. */
fun titleOf(m: MovementEntity) = if (!m.isIn) "Retiro" else if (m.fee != null) "Apertura" else "Asignación"
private fun MovementEntity.withExchange(sub: String) = exchange?.let { sub + "\n${Money.usd(it.usd)} a ${Money.short(it.rate)}" + if (it.fee != null) ", −${Money.short(it.fee)} %" else "" } ?: sub

@Composable
fun ReceiptScreen(r: Receipt, sent: Boolean, onScan: () -> Unit, onClient: () -> Unit) = Page(bottom = {
    GoldButton("Leer otra tarjeta", onScan, icon = Ic.Scan); GhostButton("Volver al cliente", onClient)
}) {
    val m = r.movement
    Column(Modifier.fillMaxWidth().padding(top = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(92.dp).clip(CircleShape).background(C.GoldBrush), Alignment.Center) { Icn(Ic.Check, C.OnGold, 48.dp) }
        Gap(20.dp); H(if (m.isIn) "Saldo asignado" else "Retiro registrado", 24); Gap(8.dp)
        Big((if (m.isIn) "+" else "−") + Money.plain(m.cents), "CUP", if (m.cents >= 100_000_00L) 34 else 42, if (m.isIn) C.In else C.Out)
    }
    Gap(26.dp)
    m.exchange?.let { ExchangePanel(it); Gap(12.dp) }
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
fun HistoryScreen(c: ClientRow, lines: List<Line>, onlyOut: Boolean = false, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val shown = remember(lines, tab) { lines.filter { tab == 0 || it.m.isIn == (tab == 1) }.groupBy { Dates.day(it.m.at) } }
    val valid = lines.filter { it.m.status != MovementStatus.REJECTED }
    LazyColumn(Modifier.fillMaxSize().background(C.Bg).statusBarsPadding().navigationBarsPadding(), contentPadding = PaddingValues(24.dp, 12.dp)) {
        item {
            Header("Historial", onBack); Gap(4.dp); ClientStrip(c); Gap(12.dp)
            Row {
                if (!onlyOut) Column(Modifier.weight(1f)) { T("Total asignado", 14, C.Muted); T(Money.show(valid.filter { it.m.isIn }.sumOf { it.m.cents }), 19, C.In, W7) }
                Column(Modifier.weight(1f)) { T("Total retirado", 14, C.Muted); T(Money.show(valid.filter { !it.m.isIn }.sumOf { it.m.cents }), 19, C.Out, W7) }
            }
            Gap(14.dp)
            if (!onlyOut) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Todo", "Asignaciones", "Retiros").forEachIndexed { i, t -> Chip(t, tab == i) { tab = i } } }
            if (shown.isEmpty()) T("No hay movimientos para mostrar.", 14, C.Muted, modifier = Modifier.padding(top = 20.dp))
        }
        shown.forEach { (day, list) ->
            item(day) { T(day, 14, C.Gold, W6, Modifier.padding(top = 16.dp)) }
            items(list, { it.m.id }) {
                MovementLine(it.m.isIn, titleOf(it.m), it.m.withExchange(listOf(Dates.time(it.m.at), it.m.by.substringBefore(' '), it.m.note).filter(String::isNotEmpty).joinToString(", ")), it.m.cents, it.balance, it.m.status)
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}
