package com.rchaos.monedero.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import com.rchaos.monedero.R
import com.rchaos.monedero.data.ClientRow
import com.rchaos.monedero.data.Exchange
import com.rchaos.monedero.data.Money
import com.rchaos.monedero.data.MovementStatus

val W5 = FontWeight.Medium
val W6 = FontWeight.SemiBold
val W7 = FontWeight.Bold

fun textStyle(size: Int, weight: FontWeight = W5, spacing: TextUnit = TextUnit.Unspecified) =
    TextStyle(fontFamily = Montserrat, fontWeight = weight, fontSize = size.sp, lineHeight = 1.32.em, letterSpacing = spacing, fontFeatureSettings = "tnum")

@Composable
fun T(
    text: String, size: Int, color: Color = C.Text, weight: FontWeight = W5, modifier: Modifier = Modifier, align: TextAlign? = null,
    lines: Int = Int.MAX_VALUE, spacing: TextUnit = TextUnit.Unspecified
) = Text(
    text, modifier, color = color, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align,
    style = textStyle(size, weight, spacing)
)

/** Importe grande con la moneda en pequeño. */
@Composable
fun Big(number: String, unit: String, size: Int, color: Color, modifier: Modifier = Modifier, align: TextAlign? = null) = Text(
    buildAnnotatedString { append(number); withStyle(SpanStyle(fontSize = (size * .42f).sp, letterSpacing = 0.sp)) { append(" $unit") } }, modifier, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align,
    style = TextStyle(fontFamily = Montserrat, fontWeight = W7, fontSize = size.sp, lineHeight = 1.32.em, letterSpacing = (-.5).sp, fontFeatureSettings = "tnum")
)

@Composable fun H(text: String, size: Int, modifier: Modifier = Modifier) = T(text, size, weight = W7, modifier = modifier.semantics { heading() })
@Composable fun Gap(h: Dp) = Spacer(Modifier.height(h))

/** Pagina con desplazamiento; [bottom] queda pegado abajo si sobra espacio. */
@Composable
fun Page(bottom: (@Composable ColumnScope.() -> Unit)? = null, inBar: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg).statusBarsPadding().then(if (inBar) Modifier else Modifier.navigationBarsPadding().imePadding())) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = 24.dp).padding(top = 12.dp, bottom = if (inBar) 52.dp else 20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(content = content)
            if (bottom != null) Column(Modifier.padding(top = 24.dp), Arrangement.spacedBy(12.dp), content = bottom)
        }
    }
}

@Composable
fun Header(title: String, onBack: () -> Unit, right: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(Ic.Back, "Volver", onBack, Modifier.offset(x = (-12).dp))
        H(title, 19, Modifier.weight(1f)); right()
    }

@Composable
fun IconBtn(ic: Ic, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, bg: Color = Color.Transparent, border: Color? = null, shape: RoundedCornerShape = RoundedCornerShape(14.dp), tint: Color = C.Text) =
    Box(
        modifier.size(48.dp).clip(shape).background(bg).then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick), Alignment.Center
    ) { Icn(ic, tint, 23.dp, description) }

@Composable
fun GoldButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Ic? = null, enabled: Boolean = true, busy: Boolean = false) {
    val on = enabled && !busy
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp))
            .then(if (enabled) Modifier.background(C.GoldBrush) else Modifier.background(Color(0xFF2A2C31)))
            .clickable(enabled = on, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        Arrangement.Center, Alignment.CenterVertically
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), C.OnGold, 2.5.dp)
        else {
            if (icon != null) { Icn(icon, if (enabled) C.OnGold else C.Muted, 20.dp); Spacer(Modifier.width(10.dp)) }
            T(text, 16, if (enabled) C.OnGold else C.Muted, W7, align = TextAlign.Center)
        }
    }
}

@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Ic? = null, color: Color = C.Text, border: Color = C.LineStrong, height: Dp = 56.dp, enabled: Boolean = true) = Row(
    modifier.fillMaxWidth().heightIn(min = height).clip(RoundedCornerShape(16.dp)).border(1.dp, border, RoundedCornerShape(16.dp))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
    Arrangement.Center, Alignment.CenterVertically
) {
    if (icon != null) { Icn(icon, color, 20.dp); Spacer(Modifier.width(8.dp)) }
    T(text, 15, color, W6, align = TextAlign.Center)
}

@Composable
fun Field(
    label: String, value: String, onChange: (String) -> Unit, placeholder: String = "", hint: String? = null, password: Boolean = false,
    caps: KeyboardCapitalization = KeyboardCapitalization.None, ime: ImeAction = ImeAction.Next, onDone: () -> Unit = {}, showLabel: Boolean = true, icon: Ic? = null,
    keyboard: KeyboardType = KeyboardType.Text, error: String? = null, showError: Boolean = false, unit: String? = null,
    action: Triple<Ic, String, String>? = null, onAction: () -> Unit = {}
) {
    // El error aparece al salir del campo o al intentar guardar, no mientras se escribe por primera vez.
    var touched by rememberSaveable { mutableStateOf(false) }
    val wrong = error != null && (showError || touched)
    var visible by rememberSaveable { mutableStateOf(false) }
    var focused by rememberSaveable { mutableStateOf(false) }
    Column {
        if (showLabel) { T(label, 14, C.Muted); Gap(8.dp) }
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth().onFocusChanged { if (focused && !it.isFocused) touched = true; focused = it.isFocused }.semantics { contentDescription = label; if (wrong) error(error.orEmpty()) },
            singleLine = true, textStyle = TextStyle(C.Text, 16.sp, W5, fontFamily = Montserrat), cursorBrush = SolidColor(C.Gold),
            visualTransformation = if (password && !visible) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(caps, autoCorrectEnabled = false, keyboardType = if (password) KeyboardType.Password else keyboard, imeAction = ime),
            keyboardActions = KeyboardActions(onDone = { onDone() }, onGo = { onDone() }),
            decorationBox = { inner ->
                Row(
                    Modifier.height(54.dp).clip(RoundedCornerShape(14.dp)).background(C.Surface)
                        .border(1.dp, if (wrong) C.Out else if (focused) C.Gold else C.Line, RoundedCornerShape(14.dp)).padding(start = 16.dp, end = if (action != null) 0.dp else if (password) 3.dp else 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (icon != null) { Icn(icon, C.Muted, 20.dp); Spacer(Modifier.width(12.dp)) }
                    Box(Modifier.weight(1f)) { if (value.isEmpty()) T(placeholder, 16, C.Muted, lines = 1); inner() }
                    if (unit != null) T(unit, 14, C.Muted, W6)
                    if (action != null) {
                        Box(Modifier.width(1.dp).height(26.dp).background(C.LineStrong))
                        TextAction(action.first, action.second, action.third, Modifier.fillMaxHeight(), onClick = onAction)
                    }
                    if (password) IconBtn(Ic.Eye, if (visible) "Ocultar contraseña" else "Mostrar contraseña", { visible = !visible }, tint = if (visible) C.Gold else C.Muted)
                }
            }
        )
        if (wrong) { Gap(8.dp); T(error.orEmpty(), 13, C.Out, W6) }
        else if (hint != null) { Gap(8.dp); T(hint, 13, C.Muted) }
    }
}

/** Accion pequeña en dorado; [description] es el texto completo para el lector de pantalla. */
@Composable
fun TextAction(ic: Ic, text: String, description: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) = Row(
    modifier.clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp).clearAndSetSemantics { contentDescription = description },
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically
) { (if (enabled) C.Gold else C.Muted).let { Icn(ic, it, 18.dp); T(text, 14, it, W6) } }

/** Casilla con texto; toda la fila se puede tocar. */
@Composable
fun CheckRow(text: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).toggleable(on, role = Role.Checkbox, onValueChange = onChange),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically
) {
    Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).then(if (on) Modifier.background(C.GoldBrush) else Modifier.border(1.5.dp, C.LineStrong, RoundedCornerShape(7.dp))), Alignment.Center) { if (on) Icn(Ic.Check, C.OnGold, 17.dp) }
    T(text, 15, modifier = Modifier.weight(1f))
}

/** Punto de color con el estado de la conexion. */
@Composable
fun NetStatus(online: Boolean, text: String = if (online) "En línea" else "Sin conexión", off: Color = C.Out) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    val color = if (online) C.In else off
    Box(Modifier.size(8.dp).clip(CircleShape).background(color)); T(text, 13, color, W6)
}

/** Cuando hubo conexion por ultima vez. Con conexion es la hora actual, que avanza sola. */
@Composable
fun LastOnline(online: Boolean, last: Long?, modifier: Modifier = Modifier, size: Int = 13, color: Color = C.Muted, clock: () -> Long = System::currentTimeMillis) {
    var now by remember { mutableLongStateOf(clock()) }
    val owner = LocalLifecycleOwner.current
    // Al volver a la app se pone al dia enseguida: con el telefono dormido la espera se detiene.
    if (online) LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { now = clock(); delay(60_000 - now % 60_000) } } }
    T("Última conexión: " + ((if (online) now else last)?.let(Dates::dayTime)?.replaceFirstChar { it.lowercase() } ?: "nunca"), size, color, modifier = modifier)
}

@Composable
fun Panel(modifier: Modifier = Modifier, border: Color? = null, pad: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.Surface)
        .then(if (border != null) Modifier.border(1.dp, border, RoundedCornerShape(18.dp)) else Modifier).padding(pad), content = content
)

@Composable
fun Alert(title: String, text: String, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.OutTint).border(1.dp, C.OutLine, RoundedCornerShape(16.dp)).padding(16.dp, 14.dp),
    Arrangement.spacedBy(12.dp)
) {
    Icn(Ic.Warn, C.Out)
    Column(Modifier.weight(1f)) { T(title, 15, Color(0xFFFFD2C5), W7); if (text.isNotEmpty()) T(text, 14, Color(0xFFF0C3B6)) }
}

@Composable fun ErrorLine(error: String?) { if (error != null) { Gap(16.dp); Alert(error, "") } }

@Composable
fun Banner(ic: Ic, text: String, onClick: () -> Unit, color: Color = C.Gold, bg: Color = C.GoldTint) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(bg).clickable(role = Role.Button, onClick = onClick).padding(14.dp, 8.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically
) { Icn(ic, color, 19.dp); T(text, 14, color, W6, Modifier.weight(1f)); Icn(Ic.Next, color, 16.dp) }

@Composable
fun Avatar(name: String, size: Dp = 44.dp) = Box(Modifier.size(size).clip(CircleShape).background(C.High).border(1.dp, Color(0xFF54492F), CircleShape), Alignment.Center) {
    T(name.split(' ').filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1).uppercase() }, 14, C.Gold, W7)
}

@Composable
fun MoveIcon(ic: Ic, color: Color) = Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(C.High), Alignment.Center) { Icn(ic, color, 19.dp) }

@Composable
fun MovementLine(isIn: Boolean, title: String, sub: String, cents: Long, balance: Long?, status: Int, onClick: (() -> Unit)? = null) = Column {
    val rejected = status == MovementStatus.REJECTED
    val color = if (rejected) C.Muted else if (isIn) C.In else C.Out
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        MoveIcon(if (isIn) Ic.Down else Ic.Up, color)
        Column(Modifier.weight(1f)) {
            T(title, 15, weight = W6, lines = 1); T(sub, 13, C.Muted)
            if (status == MovementStatus.PENDING) Row(verticalAlignment = Alignment.CenterVertically) { Icn(Ic.Clock, C.Gold, 14.dp); Spacer(Modifier.width(4.dp)); T("Por sincronizar", 13, C.Gold, W6) }
            if (rejected) T("Rechazado, no cuenta en el saldo", 13, C.Out, W6)
        }
        Column(horizontalAlignment = Alignment.End) {
            T(Money.signed(cents, isIn), 15, color, W7, lines = 1)
            if (balance != null && !rejected) T("Saldo ${Money.show(balance)}", 13, C.Muted, lines = 1)
        }
    }
    HorizontalDivider(color = C.Line)
}

@Composable
fun ClientStrip(c: ClientRow) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Surface).padding(12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    Avatar(c.name, 40.dp)
    Column(Modifier.weight(1f)) { T(c.name, 15, weight = W6, lines = 2); T(c.cardCode ?: "Sin tarjeta", 13, C.Muted, lines = 1) }
    Column(horizontalAlignment = Alignment.End) { T("Saldo", 13, C.Muted); T(Money.show(c.balance), 15, if (c.balance < 0) C.Out else C.Text, W7, lines = 1) }
}

private const val TOP_LINES = "M0 26h38c14 0 20-6 28-14L78 0M0 34h42c14 0 22-6 30-14L92 0M0 42h46c14 0 24-6 32-14L106 0"
private const val LOW_LINES = "M342 128h-62c-16 0-24 6-34 16l-68 68M342 138h-58c-16 0-24 6-34 16l-58 58M342 148h-54c-16 0-24 6-34 16l-48 48M342 178h-44l-14 14h-40l-20 20"

/** Circuitos dorados del diseño de la tarjeta. */
@Composable
fun Circuits(modifier: Modifier, top: Boolean, alpha: Float = .55f) = Canvas(modifier) {
    val s = maxOf(size.width / 342f, size.height / 212f); val gold = Color(0xFFC9A254)
    fun draw(d: String) = drawPath(PathParser().parsePathString(d).toPath(), gold, alpha, Stroke(1.2f))
    if (top) scale(s, s, androidx.compose.ui.geometry.Offset.Zero) { draw(TOP_LINES) }
    // La mitad inferior se ancla a la esquina de abajo a la derecha.
    val k = size.width / 342f
    drawContext.canvas.save(); drawContext.canvas.translate(size.width - 342f * k, size.height - 212f * k)
    scale(k, k, androidx.compose.ui.geometry.Offset.Zero) { draw(LOW_LINES); drawCircle(gold, 3f, androidx.compose.ui.geometry.Offset(298f, 178f), alpha) }
    drawContext.canvas.restore()
}

@Composable
fun WalletCard(c: ClientRow) = Box(
    Modifier.fillMaxWidth().height(212.dp).clip(RoundedCornerShape(20.dp))
        .background(Brush.linearGradient(0f to Color(0xFF26282C), .58f to Color(0xFF141518), 1f to Color(0xFF1D1A13))).border(1.dp, C.GoldLine, RoundedCornerShape(20.dp))
) {
    Circuits(Modifier.fillMaxSize(), top = false)
    Image(painterResource(R.drawable.logo), "RCHAO’S", Modifier.align(Alignment.TopEnd).padding(18.dp).width(66.dp))
    Column(Modifier.padding(20.dp, 22.dp)) {
        T("Saldo disponible", 14, C.Muted)
        Big(Money.num(c.balance), "CUP", if (kotlin.math.abs(c.balance) >= 100_000_00L) 27 else 34, if (c.balance < 0) C.Out else C.Gold)
    }
    Column(Modifier.align(Alignment.BottomStart).padding(20.dp, 18.dp)) { T(c.name, 17, weight = W7, lines = 1); T(c.cardCode ?: "Sin tarjeta", 14, Color(0xFFC6C8CD), spacing = 1.sp) }
}

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit) = Box(
    Modifier.height(44.dp).clip(CircleShape).background(if (on) C.GoldTint else Color.Transparent).border(1.dp, if (on) C.Gold else C.Line, CircleShape)
        .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 16.dp), Alignment.Center
) { T(text, 14, if (on) C.Gold else C.Text, W6) }

@Composable
fun InfoRow(label: String, value: String, color: Color = C.Text) = Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    T(label, 14, C.Muted); T(value, 15, color, W6, Modifier.weight(1f), TextAlign.End)
}

/** Cuenta completa de una entrega en USD. */
@Composable
fun ExchangePanel(ex: Exchange) = Panel(border = C.GoldLine, pad = 12.dp) {
    InfoRow("Recibido", Money.usd(ex.usd))
    if (ex.fee != null) InfoRow("Apertura ${Money.short(ex.fee)} %", "−" + Money.usd(ex.feeUsd))
    InfoRow("Tasa de cambio", "1 USD = ${Money.short(ex.rate)} CUP")
    InfoRow("Se acredita", Money.show(ex.cents), C.Gold)
}

@Composable
fun Keypad(keyHeight: Dp, dot: Boolean = true, onKey: (Char) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    listOf("123", "456", "789", ".0<").forEach { line ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            line.forEach { k ->
                if (k == '.' && !dot) Box(Modifier.weight(1f)) else Box(Modifier.weight(1f).height(keyHeight).clip(RoundedCornerShape(14.dp)).background(C.Surface).clickable(role = Role.Button) { onKey(k) }, Alignment.Center) {
                    if (k == '<') Icn(Ic.Delete, C.Text, 24.dp, "Borrar") else T(k.toString(), 22, weight = W6)
                }
            }
        }
    }
}

@Composable
fun BottomBar(current: String, isMaster: Boolean, go: (String) -> Unit) = Box(Modifier.fillMaxWidth()) {
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xFF121316))) {
        HorizontalDivider(color = C.Line)
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(72.dp).padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable fun RowScope.tab(route: String, ic: Ic, label: String) {
                val color = if (current == route) C.Gold else C.Muted
                Box(Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Tab) { go(route) }, Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) { Icn(ic, color); Gap(4.dp); T(label, 12, color, if (current == route) W7 else W5, lines = 1) }
                }
            }
            tab("home", Ic.Home, "Inicio")
            if (isMaster) tab("clients", Ic.People, "Clientes")
            Spacer(Modifier.width(66.dp))
            if (isMaster) { tab("users", Ic.Shield, "Usuarios"); tab("cards", Ic.Card, "Tarjetas") } else tab("clients", Ic.People, "Clientes")
        }
    }
    Box(
        Modifier.align(Alignment.TopCenter).navigationBarsPadding().padding(bottom = 34.dp).size(66.dp).clip(CircleShape).background(C.Bg).padding(5.dp).clip(CircleShape).background(C.GoldBrush)
            .clickable(role = Role.Button) { go("scan") }, Alignment.Center
    ) { Icn(Ic.Scan, C.OnGold, 27.dp, "Leer tarjeta") }
}
