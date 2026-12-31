package com.rchaos.monedero.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rchaos.monedero.R
import com.rchaos.monedero.data.Check
import com.rchaos.monedero.data.ClientRow
import com.rchaos.monedero.data.Exchange
import com.rchaos.monedero.data.Money
import com.rchaos.monedero.data.Op
import com.rchaos.monedero.data.OpeningDefaults
import com.rchaos.monedero.data.OutboxEntity
import com.rchaos.monedero.data.SyncState
import com.rchaos.monedero.data.UserDto
import com.rchaos.monedero.ui.*
import java.text.Normalizer

private fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

@Composable
internal fun TitleRow(title: String, onNew: (() -> Unit)?, action: String = "Nuevo") = Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
    H(title, 25, Modifier.weight(1f)); if (onNew != null) GhostButton(action, onNew, Modifier.width(126.dp), Ic.Plus, C.Gold, C.Gold, 48.dp)
}

@Composable
fun Confirm(title: String, text: String, yes: String, onYes: () -> Unit, onNo: () -> Unit) = AlertDialog(
    onDismissRequest = onNo, containerColor = C.Surface, title = { H(title, 19) }, text = { T(text, 15, C.Muted) },
    confirmButton = { TextButton(onYes) { T(yes, 15, C.Gold, W7) } }, dismissButton = { TextButton(onNo) { T("Cancelar", 15, C.Text, W6) } }
)

@Composable
fun ClientsScreen(clients: List<ClientRow>, isMaster: Boolean, go: (String) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    val shown = remember(clients, q) {
        val words = fold(q).split(' ').filter { it.isNotEmpty() }
        clients.filter { c -> val t = fold(c.name + " " + (c.cardCode ?: "")); words.all { it in t } }
    }
    LazyColumn(Modifier.fillMaxSize().background(C.Bg).statusBarsPadding(), contentPadding = PaddingValues(24.dp, 12.dp, 24.dp, 52.dp)) {
        item {
            TitleRow("Clientes", if (isMaster) ({ go("scan") }) else null); Gap(14.dp)
            Field("Buscar cliente", q, { q = it }, "Nombre o código de tarjeta", showLabel = false, icon = Ic.Search, ime = ImeAction.Done)
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.SpaceBetween) {
                T(plural(clients.count { it.active }, "cliente activo", "clientes activos"), 14, C.Muted); if (isMaster) T("Saldo total ${Money.show(clients.sumOf { it.balance })}", 14, weight = W6)
            }
            if (shown.isEmpty()) T(if (clients.isEmpty()) (if (isMaster) "Lee una tarjeta nueva para registrar al primer cliente." else "Todavía no hay clientes.") else "Ningún cliente coincide con la búsqueda.", 15, C.Muted, modifier = Modifier.fillMaxWidth().padding(top = 40.dp), align = TextAlign.Center)
        }
        items(shown, { it.id }) { c ->
            Row(Modifier.fillMaxWidth().clickable { go("client/${c.id}") }.padding(vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Avatar(c.name)
                Column(Modifier.weight(1f)) { T(c.name, 15, if (c.active) C.Text else C.Muted, W6, lines = 1); T(if (!c.active) "Desactivado" else c.cardCode ?: "Sin tarjeta", 13, C.Muted) }
                T(Money.show(c.balance), 15, if (c.balance < 0) C.Out else if (c.balance == 0L || !c.active) C.Muted else C.Gold, W7)
            }
            HorizontalDivider(color = C.Line)
        }
    }
}

@Composable
fun EditClientScreen(c: ClientRow, pins: Set<String>, busy: Boolean, error: String?, onBack: () -> Unit, onSave: (ClientData, Boolean) -> Unit, onChangeCard: () -> Unit, onDelete: () -> Unit) {
    var askDelete by remember { mutableStateOf(false) }
    val f = rememberSaveable(saver = ClientForm.Saver) { ClientForm.of(c) }
    f.taken = pins
    val saved = ClientData(c.firstName, c.lastName, c.phone, c.whatsapp, c.pin)
    var ask by remember { mutableStateOf(false) }
    Page(bottom = { GoldButton("Guardar cambios", { f.submit { onSave(it, c.active) } }, enabled = f.data != saved, busy = busy) }) {
        Header("Editar cliente", onBack); Gap(10.dp)
        ClientFields(f, ImeAction.Next); Gap(16.dp); PinField(f)
        ErrorLine(error); Gap(24.dp); H("Tarjeta", 16); Gap(12.dp)
        Panel {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.tarjeta_frente), null, Modifier.width(78.dp).height(52.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
                Column { T(c.cardCode ?: "Sin tarjeta", 16, weight = W6); c.cardAt?.let { T("Asignada el ${Dates.full(it)}", 13, C.Muted) } }
            }
            Gap(14.dp); GhostButton(if (c.cardCode == null) "Asignar tarjeta" else "Cambiar tarjeta", onChangeCard, icon = Ic.Scan, enabled = c.active); Gap(14.dp)
            T("Si se pierde, la tarjeta vieja deja de servir. El saldo y el historial pasan a la nueva.", 13, C.Muted)
        }
        Gap(12.dp)
        if (c.active) GhostButton("Desactivar cliente", { ask = true }, icon = Ic.Ban, color = C.Out, border = androidx.compose.ui.graphics.Color.Transparent, enabled = !busy)
        else GhostButton("Reactivar cliente", { onSave(saved, true) }, icon = Ic.Check, color = C.In, enabled = !busy)
        Gap(8.dp); GhostButton("Eliminar cliente", { askDelete = true }, icon = Ic.Trash, color = C.Out, border = C.OutLine, enabled = !busy)
    }
    if (askDelete) Confirm("¿Eliminar a ${c.name}?", listOfNotNull(
        if (c.balance > 0) "Tiene ${Money.show(c.balance)} de saldo, que se pierden." else null,
        "Se borran para siempre sus datos y todos sus movimientos, que dejan de contar en los totales." + (c.cardCode?.let { " Su tarjeta $it queda libre para otro cliente." } ?: ""), "No se puede deshacer.").joinToString("\n\n"),
        "Eliminar", { askDelete = false; onDelete() }, { askDelete = false })
    if (ask) Confirm("¿Desactivar a ${c.name}?", "No podrá usar su tarjeta. Conserva su saldo de ${Money.show(c.balance)} y su historial, y puedes reactivarlo cuando quieras.", "Desactivar", { ask = false; onSave(saved, false) }, { ask = false })
}

private fun seen(u: UserDto) = when {
    u.online -> "En línea"
    u.seenAgo == null -> "Aún no se ha conectado"
    else -> "Última vez: " + Dates.dayTime(System.currentTimeMillis() - u.seenAgo * 1000).replaceFirstChar { it.lowercase() }
}

/** Solo para el gerente. */
@Composable
fun SettingsScreen(saved: OpeningDefaults, busy: Boolean, error: String?, onBack: () -> Unit, onSave: (OpeningDefaults) -> Unit) {
    var usd by rememberSaveable { mutableStateOf(Money.typed(saved.usd)) }
    var fee by rememberSaveable { mutableStateOf(Money.typed(saved.fee)) }
    var rate by rememberSaveable { mutableStateOf(saved.rate?.let(Money::typed).orEmpty()) }
    val usdError = Check.amount(usd, "Escribe el importe inicial"); val feeError = Check.fee(fee); val rateError = Check.amount(rate, "Escribe la tasa de cambio")
    val value = if (usdError == null && feeError == null && rateError == null) OpeningDefaults(Check.hundredths(usd)!!, Check.hundredths(fee)!!, Check.hundredths(rate)!!) else null
    Page(bottom = {
        T("Guardar la configuración necesita conexión.", 14, C.Muted, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
        GoldButton("Guardar cambios", { value?.let(onSave) }, enabled = value != null && value != saved, busy = busy)
    }) {
        Header("Configuración", onBack); Gap(10.dp); H("Apertura de tarjetas", 18); Gap(6.dp)
        T("Valores que aparecen al asignar una tarjeta nueva, en todos los teléfonos. Se pueden cambiar en cada asignación.", 14, C.Muted); Gap(18.dp)
        Field("Importe inicial", usd, { usd = it }, "0.00", unit = "USD", keyboard = KeyboardType.Decimal, error = usdError, showError = true); Gap(16.dp)
        Field("Tasa de cambio", rate, { rate = it }, "CUP por cada USD", unit = "CUP", keyboard = KeyboardType.Decimal, error = rateError, showError = saved.rate != null || rate.isNotEmpty()); Gap(16.dp)
        Field("Porcentaje de apertura", fee, { fee = it }, "0", unit = "%", keyboard = KeyboardType.Decimal, ime = ImeAction.Done, error = feeError, showError = true)
        if (value != null) { Gap(20.dp); T("Así se abre una tarjeta con estos valores", 14, C.Muted); Gap(8.dp); ExchangePanel(Exchange(value.usd, value.rate!!, value.fee)) }
        ErrorLine(error)
    }
}

data class UsersState(val list: List<UserDto>? = null, val error: String? = null)

@Composable
fun UsersScreen(s: UsersState, onRetry: () -> Unit, onNew: () -> Unit, onEdit: (UserDto) -> Unit) = Page(inBar = true) {
    TitleRow("Usuarios", onNew); Gap(8.dp)
    T("Personas que pueden entrar a la aplicación. Solo el gerente ve esta pantalla.", 14, C.Muted); Gap(10.dp)
    s.list?.count { it.online }?.let { n -> NetStatus(n > 0, if (n == 1) "1 usuario conectado ahora" else "$n usuarios conectados ahora", C.Muted); Gap(6.dp) }
    if (s.error != null) { Gap(6.dp); Alert("No se pudo cargar la lista", s.error); Gap(12.dp); GhostButton("Intentar de nuevo", onRetry, icon = Ic.Sync) }
    else if (s.list == null) Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(color = C.Gold) }
    s.list?.forEach { u ->
        Row(Modifier.fillMaxWidth().clickable { onEdit(u) }.padding(vertical = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Avatar(u.name); Column(Modifier.weight(1f)) { T(u.name, 15, weight = W6, lines = 1); T(u.username, 13, C.Muted, lines = 1); if (u.active) NetStatus(u.online, seen(u), C.Muted) }
            Column(horizontalAlignment = Alignment.End) { T(u.roleName, 14, if (u.isMaster) C.Gold else C.Text, W6); T(if (u.active) "Activo" else "Desactivado", 13, if (u.active) C.In else C.Muted) }
        }
        HorizontalDivider(color = C.Line)
    }
    Gap(22.dp)
    Panel {
        T("Qué puede hacer cada rol", 15, weight = W7); Gap(10.dp)
        T("Gerente", 14, C.Gold, W6); T("Todo: saldo, clientes, generar tarjetas, usuarios y configuración.", 14, C.Muted); Gap(10.dp)
        T("Vendedor", 14, weight = W6); T("Leer tarjetas, consultar clientes y retirar saldo con el PIN del cliente.", 14, C.Muted)
    }
}

@Composable
private fun RoleOption(name: String, text: String, on: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (on) C.GoldTint else C.Surface).border(1.dp, if (on) C.Gold else C.Line, RoundedCornerShape(16.dp))
        .clickable(role = Role.RadioButton, onClick = onClick).padding(16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically
) { Column(Modifier.weight(1f)) { T(name, 15, if (on) C.Gold else C.Text, W6); T(text, 13, C.Muted) }; if (on) Icn(Ic.Check, C.Gold, 20.dp) }

@Composable
fun UserFormScreen(u: UserDto?, isMe: Boolean, busy: Boolean, error: String?, onBack: () -> Unit, taken: List<String> = emptyList(), onSave: (String, String, String, Boolean, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(u?.name ?: "") }
    var user by rememberSaveable { mutableStateOf(u?.username ?: "") }
    var pass by remember { mutableStateOf("") }
    var role by rememberSaveable { mutableStateOf(u?.role ?: "operator") }
    var tried by rememberSaveable { mutableStateOf(false) }
    val nameError = Check.fullName(name); val userError = Check.username(user, taken); val passError = if (u != null && pass.isEmpty()) null else Check.password(pass)
    val save = { tried = true; if (nameError == null && userError == null && passError == null) onSave(name, user, role, u?.active ?: true, pass) }
    Page(bottom = {
        T("Guardar usuarios necesita conexión.", 14, C.Muted, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
        GoldButton(if (u == null) "Crear usuario" else "Guardar cambios", save, busy = busy)
    }) {
        Header(if (u == null) "Nuevo usuario" else "Editar usuario", onBack); Gap(10.dp)
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Field("Nombre y apellidos", name, { name = it }, caps = KeyboardCapitalization.Words, error = nameError, showError = tried)
            Field("Usuario", user, { user = it.trim().lowercase() }, "Sin espacios ni acentos", error = userError, showError = tried)
            Field(
                if (u == null) "Contraseña inicial" else "Contraseña nueva (opcional)", pass, { pass = it }, password = true, ime = ImeAction.Done, error = passError, showError = tried,
                hint = if (u == null) "Mínimo 8 caracteres. La cambia al entrar por primera vez." else if (isMe) "Déjala vacía para no cambiarla." else "Déjala vacía para no cambiarla. Si la cambias, se cierran sus sesiones."
            )
        }
        if (!isMe) {
            Gap(20.dp); T("Rol", 14, C.Muted); Gap(8.dp)
            RoleOption("Vendedor", "Solo retira saldo", role == "operator") { role = "operator" }; Gap(10.dp)
            RoleOption("Gerente", "Acceso completo", role == "master") { role = "master" }
        }
        ErrorLine(error)
        if (u != null && !isMe) {
            Gap(12.dp)
            if (u.active && u.isProtected) T("El usuario master no se puede desactivar.", 14, C.Muted, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
            else if (u.active) GhostButton("Desactivar usuario", { onSave(u.name, u.username, u.role, false, "") }, icon = Ic.Ban, color = C.Out, border = androidx.compose.ui.graphics.Color.Transparent, enabled = !busy)
            else GhostButton("Reactivar usuario", { onSave(u.name, u.username, u.role, true, "") }, icon = Ic.Check, color = C.In, enabled = !busy)
        }
    }
}

@Composable
fun SyncScreen(s: SyncState, last: Long?, seen: Long?, outbox: List<OutboxEntity>, onBack: () -> Unit, onDismiss: (String) -> Unit) = Page {
    val waiting = outbox.filter { it.error == null }; val bad = outbox.filter { it.error != null }
    Header("Conexión", onBack); Gap(18.dp)
    val (title, text) = when {
        s.syncing -> "Sincronizando" to "Enviando y recibiendo los últimos cambios."
        !s.online -> "Sin conexión" to "Puedes seguir trabajando. Los cambios se envían solos cuando vuelva la conexión."
        s.error != null -> "No se pudo sincronizar" to s.error
        s.blocked -> "Falta una cuenta" to "Hay cambios de otro usuario cuya sesión ya no vale. Se envían cuando entre ese usuario o un gerente."
        waiting.isNotEmpty() -> "Cambios en espera" to "Se envían en unos segundos."
        else -> "Todo al día" to "Los datos de este teléfono y los del servidor son iguales."
    }
    val good = s.online && s.error == null && !s.blocked
    Panel(border = C.GoldLine, pad = 24.dp) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (s.syncing) CircularProgressIndicator(color = C.Gold) else Icn(if (!s.online) Ic.Offline else if (!good) Ic.Warn else if (waiting.isNotEmpty()) Ic.Clock else Ic.Check, if (good && waiting.isEmpty()) C.In else C.Gold, 46.dp)
            Gap(12.dp); H(title, 21); Gap(6.dp); T(text, 15, C.Muted, align = TextAlign.Center); Gap(10.dp)
            LastOnline(s.online, seen, size = 14, color = C.Text); Gap(4.dp)
            T("Última sincronización: " + (last?.let(Dates::dayTime)?.replaceFirstChar { it.lowercase() } ?: "nunca"), 14, align = TextAlign.Center)
        }
    }
    if (bad.isNotEmpty()) {
        Gap(24.dp); H(plural(bad.size, "cambio", "cambios") + " por revisar", 16); Gap(12.dp)
        bad.forEach { o ->
            Alert("${o.label}: ${o.detail}", o.error.orEmpty() + if (o.type == Op.CARD_ASSIGN) ". El cliente quedó sin tarjeta: asígnale otra." else ". No se aplicó.")
            GhostButton("Entendido", { onDismiss(o.opId) }, color = C.Gold, border = androidx.compose.ui.graphics.Color.Transparent, height = 48.dp)
        }
    }
    if (waiting.isNotEmpty()) {
        Gap(24.dp); H(plural(waiting.size, "cambio", "cambios") + " en espera", 16); Gap(4.dp)
        waiting.take(50).forEach { o ->
            val ic = when { o.type == Op.CARD_ASSIGN -> Ic.Card; o.type != Op.MOVEMENT -> Ic.People; '+' in o.detail -> Ic.Down; else -> Ic.Up }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                MoveIcon(ic, when (ic) { Ic.Down -> C.In; Ic.Up -> C.Out; else -> C.Gold })
                Column(Modifier.weight(1f)) { T(o.label, 15, weight = W6, lines = 1); T("${o.detail}, ${Dates.time(o.createdAt)}", 13, C.Muted) }
            }
            HorizontalDivider(color = C.Line)
        }
    }
    Gap(20.dp); T("La sincronización es automática: al hacer un cambio, al volver la conexión y cada minuto.", 14, C.Muted, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
}

/** Compartir la app de los clientes, y la versión de las dos. */
@Composable
fun AppsScreen(own: String, client: String, busy: Boolean, error: String?, onBack: () -> Unit, onShareLink: () -> Unit, onShare: () -> Unit) = Page {
    Header("Aplicaciones", onBack); Gap(18.dp)
    Panel(border = C.GoldLine, pad = 24.dp) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.logo), null, Modifier.width(104.dp)); Gap(10.dp)
            T("RCHAO’S", 22, C.Gold, W7, spacing = 1.sp); Gap(4.dp); T("Mi monedero", 16); Gap(4.dp); T("Versión $client", 13, C.Muted); Gap(16.dp)
            T("La app de tus clientes: leen su tarjeta, escriben su PIN y ven su saldo y sus movimientos.", 14, C.Muted, align = TextAlign.Center); Gap(20.dp)
            GoldButton("Compartir para Android", onShare, icon = Ic.Share, busy = busy); Gap(12.dp)
            GhostButton("Compartir para iPhone", onShareLink, icon = Ic.Share)
        }
    }
    ErrorLine(error)
    Gap(12.dp); T("En Android se envía el archivo para instalarla. En iPhone, el enlace: se abre en Safari y se añade a la pantalla de inicio.", 14, C.Muted, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
    Gap(28.dp); H("Esta aplicación", 16); Gap(12.dp)
    Panel { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { T("Monedero RCHAO’S", 15, weight = W6, modifier = Modifier.weight(1f)); T("Versión $own", 14, C.Muted) } }
}
