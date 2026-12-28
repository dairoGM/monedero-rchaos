package com.rchaos.monedero.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.rchaos.monedero.data.Check
import com.rchaos.monedero.data.IssuedCard
import com.rchaos.monedero.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Tarjetas generadas para imprimir. [step]: avance de la exportacion; [saved]: imagenes que se acaban de guardar. */
data class CardsState(val list: List<IssuedCard>? = null, val error: String? = null, val picked: Set<String> = emptySet(), val step: String? = null, val saved: List<Uri> = emptyList(), val failed: String? = null)

private fun statusOf(c: IssuedCard) = (if (c.retired) "Anulada" else c.client?.let { "De $it" } ?: "Libre") + (c.printedAt?.let { ", impresa el ${Dates.full(it)}" } ?: ", por imprimir")

/** Hasta Android 9 hace falta permiso para guardar en la galeria. */
@Composable
private fun withPermission(action: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { action() }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) action()
        else ask.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
}

@Composable
private fun ExportStatus(s: CardsState, error: String?, onShare: () -> Unit) {
    (error ?: s.failed)?.let { Alert(it, "") }
    if (s.step != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), C.Gold, 2.dp); T(s.step, 14, C.Gold, W6) }
    else if (s.saved.isNotEmpty()) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icn(Ic.Check, C.In, 20.dp); T("${plural(s.saved.size, "imagen guardada", "imágenes guardadas")} en la galería, en «${CardExporter.FOLDER}»", 14, C.In, W6, Modifier.weight(1f))
        GhostButton("Compartir", onShare, Modifier.width(116.dp), color = C.Gold, border = C.Gold, height = 48.dp)
    }
}

@Composable
fun CardsScreen(
    s: CardsState, busy: Boolean, error: String?, onBack: () -> Unit, onRetry: () -> Unit, onNew: () -> Unit, onOpen: (String) -> Unit,
    onPick: (Set<String>) -> Unit, onExport: (List<String>) -> Unit, onMark: (List<String>, Boolean) -> Unit, onShare: () -> Unit
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val all = s.list.orEmpty()
    val shown = remember(all, tab) { all.filter { tab == 0 || (it.printedAt != null) == (tab == 2) } }
    val picked = all.filter { it.code in s.picked }
    val codes = picked.map { it.code }.sorted()
    val export = withPermission { onExport(codes) }
    Column(Modifier.fillMaxSize().background(C.Bg).statusBarsPadding()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(24.dp, 12.dp, 24.dp, 56.dp)) {
            item {
                Header("Tarjetas", onBack) { GhostButton("Generar", onNew, Modifier.width(126.dp), Ic.Plus, C.Gold, C.Gold, 48.dp) }
                if (s.error != null) { Gap(12.dp); Alert("No se pudo cargar la lista", s.error); Gap(12.dp); GhostButton("Intentar de nuevo", onRetry, icon = Ic.Sync) }
                else if (s.list == null) Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(color = C.Gold) }
                else if (all.isEmpty()) T("Todavía no has generado tarjetas. Toca «Generar» para crear las primeras.", 15, C.Muted, modifier = Modifier.fillMaxWidth().padding(top = 40.dp), align = TextAlign.Center)
                else {
                    T("${plural(all.size, "tarjeta generada", "tarjetas generadas")}, ${all.count { it.printedAt == null }} por imprimir", 14, C.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { listOf("Todas", "Por imprimir", "Impresas").forEachIndexed { i, t -> Chip(t, tab == i) { tab = i } } }
                    Gap(8.dp)
                    if (shown.isEmpty()) T(if (tab == 1) "No queda ninguna por imprimir." else "Todavía no hay ninguna impresa.", 14, C.Muted, modifier = Modifier.padding(top = 16.dp))
                    else { val visible = shown.map { it.code }.toSet(); val on = s.picked.containsAll(visible); CheckRow("Seleccionar todas", on) { onPick(if (on) s.picked - visible else s.picked + visible) }; HorizontalDivider(color = C.Line) }
                }
            }
            items(shown, { it.code }) { c -> CardLine(c, c.code in s.picked, { on -> onPick(if (on) s.picked + c.code else s.picked - c.code) }) { onOpen(c.code) } }
        }
        if (picked.isNotEmpty() || s.step != null || s.saved.isNotEmpty() || s.failed != null || error != null) Column(Modifier.fillMaxWidth().background(Color(0xFF121316))) {
            HorizontalDivider(color = C.Line)
            Column(Modifier.navigationBarsPadding().padding(24.dp, 14.dp), Arrangement.spacedBy(12.dp)) {
                ExportStatus(s, error, onShare)
                if (picked.isNotEmpty()) {
                    val done = picked.all { it.printedAt != null }
                    T(plural(picked.size, "tarjeta seleccionada", "tarjetas seleccionadas"), 14, C.Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        GoldButton("Exportar", export, Modifier.weight(1f), enabled = !busy && s.step == null)
                        GhostButton(if (done) "Quitar marca" else "Marcar impresas", { onMark(codes, !done) }, Modifier.weight(1f), enabled = !busy && s.step == null)
                    }
                }
            }
        }
    }
}

@Composable
private fun CardLine(c: IssuedCard, on: Boolean, onToggle: (Boolean) -> Unit, onOpen: () -> Unit) = Column {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.offset(x = (-12).dp).size(48.dp).clip(RoundedCornerShape(12.dp)).toggleable(on, role = Role.Checkbox, onValueChange = onToggle).semantics { contentDescription = "Seleccionar ${c.code}" }, Alignment.Center) {
            Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).then(if (on) Modifier.background(C.GoldBrush) else Modifier.border(1.5.dp, C.LineStrong, RoundedCornerShape(7.dp))), Alignment.Center) { if (on) Icn(Ic.Check, C.OnGold, 17.dp) }
        }
        Row(Modifier.weight(1f).clickable(role = Role.Button, onClick = onOpen).padding(vertical = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { T(c.code, 15, weight = W6, lines = 1); T(statusOf(c), 13, C.Muted, lines = 2) }
            Icn(if (c.printedAt != null) Ic.Check else Ic.Clock, if (c.printedAt != null) C.In else C.Gold, 18.dp); Icn(Ic.Next, C.Muted, 16.dp)
        }
    }
    HorizontalDivider(color = C.Line)
}

/** Las dos caras tal como se imprimen, a menor tamaño. */
@Composable
private fun CardFaces(code: String) {
    val context = LocalContext.current
    val faces by produceState<List<ImageBitmap>?>(null, code) { value = withContext(Dispatchers.Default) { CardArt(context, 2).run { listOf(front, back(code)) }.map { it.asImageBitmap() } } }
    listOf("Anverso", "Reverso").forEachIndexed { i, side ->
        T(side, 14, C.Muted, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
        Box(Modifier.fillMaxWidth().aspectRatio(CardArt.W / CardArt.H.toFloat()).clip(RoundedCornerShape(14.dp)).background(C.Surface).border(1.dp, C.GoldLine, RoundedCornerShape(14.dp))) {
            faces?.let { Image(it[i], "$side de la tarjeta", Modifier.fillMaxSize()) }
        }
    }
}

@Composable
fun CardViewScreen(c: IssuedCard, s: CardsState, busy: Boolean, error: String?, onBack: () -> Unit, onExport: () -> Unit, onMark: (Boolean) -> Unit, onShare: () -> Unit) = Page(bottom = {
    ExportStatus(s, error, onShare)
    GoldButton("Exportar imagen", withPermission(onExport), enabled = !busy && s.step == null)
    GhostButton(if (c.printedAt == null) "Marcar como impresa" else "Quitar marca de impresa", { onMark(c.printedAt == null) }, icon = if (c.printedAt == null) Ic.Check else null, enabled = !busy && s.step == null)
}) {
    Header("Tarjeta", onBack); T(c.code, 24, C.Gold, W7, spacing = 1.sp); Gap(2.dp); T(statusOf(c), 14, C.Muted)
    CardFaces(c.code)
    Gap(14.dp); T("La exportación junta las dos caras en una imagen PNG sin pérdida, a unos 640 ppp.", 13, C.Muted)
}

@Composable
fun NewCardsScreen(busy: Boolean, error: String?, onBack: () -> Unit, onCreate: (Int) -> Unit) {
    var count by rememberSaveable { mutableStateOf("10") }
    val wrong = Check.count(count, 500)
    val n = if (wrong == null) count.toInt() else 0
    Page {
        Header("Generar tarjetas", onBack); Gap(10.dp)
        Field("Cantidad", count, { v -> count = v.filter { it in '0'..'9' }.take(4) }, "De 1 a 500", keyboard = KeyboardType.Number, ime = ImeAction.Done, error = wrong, showError = true)
        Gap(12.dp); T("Cada tarjeta recibe el número siguiente, un código único y su QR. Necesita conexión.", 14, C.Muted)
        ErrorLine(error); Gap(16.dp)
        GoldButton(if (n == 0) "Generar tarjetas" else "Generar " + plural(n, "tarjeta", "tarjetas"), { onCreate(n) }, enabled = n > 0, busy = busy); Gap(22.dp)
        H("Así quedan", 16)
        CardFaces("RC-000000-XXXX")
    }
}

/** El vendedor leyo una tarjeta sin cliente: no puede asignarla. */
@Composable
fun FreeCardScreen(code: String, onBack: () -> Unit, onScan: () -> Unit) = Page(bottom = { GoldButton("Leer otra tarjeta", onScan, icon = Ic.Scan) }) {
    Header("Tarjeta sin cliente", onBack); Gap(8.dp)
    Panel { T("Tarjeta leída", 14, C.Muted); Gap(4.dp); T(code, 24, weight = W7, spacing = 1.sp) }
    Gap(16.dp); Alert("Esta tarjeta todavía no tiene cliente", "Solo el gerente puede asignarla.")
}
