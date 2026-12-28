package com.rchaos.monedero.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.rchaos.monedero.data.CardCode
import com.rchaos.monedero.ui.*
import java.util.concurrent.Executors

/** [camera] recibe si la linterna va encendida y a quien avisar de cada codigo leido. */
@Composable
fun ScannerScreen(
    title: String, onBack: () -> Unit, onCode: (String) -> Unit, error: String? = null, onForeign: () -> Unit = {},
    camera: @Composable (Boolean, (String) -> Unit) -> Unit = { torch, onRaw -> CameraView(torch, onRaw) }
) {
    val context = LocalContext.current
    var torch by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    var foreign by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }

    Box(Modifier.fillMaxSize().background(Color(0xFF131313))) {
        if (allowed) camera(torch) { raw ->
            val code = CardCode.parse(raw)
            if (done || typing) Unit else if (code == null) foreign = true else { done = true; onCode(code) }
        }
        Canvas(Modifier.fillMaxSize()) {
            // Marco con las proporciones de una tarjeta.
            val w = size.width - 24.dp.toPx(); val h = w / 1.5f
            val r = Rect(Offset(12.dp.toPx(), size.height * .5f - h / 2), Size(w, h))
            val k = 16.dp.toPx(); val l = 34.dp.toPx()
            val p = Path().apply {
                moveTo(r.left, r.top + l); lineTo(r.left, r.top + k); quadraticTo(r.left, r.top, r.left + k, r.top); lineTo(r.left + l, r.top)
                moveTo(r.right - l, r.top); lineTo(r.right - k, r.top); quadraticTo(r.right, r.top, r.right, r.top + k); lineTo(r.right, r.top + l)
                moveTo(r.right, r.bottom - l); lineTo(r.right, r.bottom - k); quadraticTo(r.right, r.bottom, r.right - k, r.bottom); lineTo(r.right - l, r.bottom)
                moveTo(r.left + l, r.bottom); lineTo(r.left + k, r.bottom); quadraticTo(r.left, r.bottom, r.left, r.bottom - k); lineTo(r.left, r.bottom - l)
            }
            drawPath(p, Color(0xFFF0D799), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(24.dp, 12.dp)) {
            Header(title, onBack) { if (allowed) IconBtn(Ic.Light, if (torch) "Apagar linterna" else "Encender linterna", { torch = !torch }, bg = Color(0x99000000), tint = if (torch) C.Gold else C.Text) }
            if (!typing) {
            Gap(28.dp)
            T(if (done) "Tarjeta leída" else if (allowed) "Encuadra el código de la tarjeta" else "La cámara está desactivada", 20, Color.White, W7, Modifier.fillMaxWidth(), TextAlign.Center); Gap(6.dp)
            T(if (done) "Buscando al cliente…" else if (allowed) "Lee QR y código de barras.\nNo necesita conexión." else "Permite usarla para leer tarjetas,\no escribe el código a mano.", 15, Color(0xFFD9D6CF), modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
            }
            Spacer(Modifier.weight(1f))
            if (error != null) { Alert(error, ""); Gap(12.dp) }
            if (foreign) { Alert("Ese código no es de RCHAO’S", "El de las tarjetas empieza por RC."); Gap(12.dp) }
            if (!allowed && !typing) {
                GoldButton("Permitir cámara", {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                }); Gap(12.dp)
            }
            if (typing) TypedCode({ typing = false }) { if (!done) { done = true; typing = false; onCode(it) } }
            else Box(Modifier.background(Color(0xC70D0E10), androidx.compose.foundation.shape.RoundedCornerShape(16.dp))) {
                GhostButton("Escribir el código a mano", { typing = true }, icon = Ic.Keyboard, border = Color(0xFF5B5E65))
            }
            Gap(8.dp)
        }
    }
    LaunchedEffect(error) { if (error != null) done = false }
    LaunchedEffect(foreign) { if (foreign) { onForeign(); kotlinx.coroutines.delay(3500); foreign = false } }
    // Al volver de Ajustes se comprueba otra vez el permiso.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }

}

@Composable
private fun TypedCode(onCancel: () -> Unit, onCode: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val code = CardCode.parseTyped(text)
    Panel(border = C.GoldLine) {
        Field("Código de la tarjeta", text, { text = it.uppercase().take(18) }, "RC-000000-XXXX", "Está en la franja dorada del reverso.",
            caps = KeyboardCapitalization.Characters, ime = ImeAction.Done, onDone = { code?.let(onCode) })
        Gap(14.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GhostButton("Cancelar", onCancel, Modifier.weight(1f)); GoldButton("Continuar", { code?.let(onCode) }, Modifier.weight(1f), enabled = code != null)
        }
    }
}

@Composable
private fun CameraView(torch: Boolean, onRaw: (String) -> Unit) {
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onRaw)
    var control by remember { mutableStateOf<androidx.camera.core.CameraControl?>(null) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember { BarcodeScanning.getClient() }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) { onDispose { provider?.unbindAll(); executor.shutdown(); scanner.close() } }
    LaunchedEffect(torch, control) { control?.enableTorch(torch) }
    AndroidView({ ctx ->
        PreviewView(ctx).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            val future = ProcessCameraProvider.getInstance(ctx)
            future.addListener({
                if (executor.isShutdown) return@addListener
                runCatching {
                    val p = future.get(); provider = p
                    val preview = Preview.Builder().build().also { it.surfaceProvider = surfaceProvider }
                    val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                    analysis.setAnalyzer(executor) { read(scanner, it) { raw -> latest(raw) } }
                    p.unbindAll()
                    val selector = if (p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                    control = p.bindToLifecycle(owner, selector, UseCaseGroup.Builder().addUseCase(preview).addUseCase(analysis).build()).cameraControl
                }
            }, ContextCompat.getMainExecutor(ctx))
        }
    }, Modifier.fillMaxSize())
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
private fun read(scanner: BarcodeScanner, proxy: ImageProxy, onRaw: (String) -> Unit) {
    val image = proxy.image ?: return proxy.close()
    // Si hay varios codigos a la vista, gana el que sea de una tarjeta.
    scanner.process(InputImage.fromMediaImage(image, proxy.imageInfo.rotationDegrees))
        .addOnSuccessListener { found ->
            val texts = found.mapNotNull { it.rawValue }
            (texts.firstOrNull { CardCode.parse(it) != null } ?: texts.firstOrNull())?.let(onRaw)
        }
        .addOnCompleteListener { proxy.close() }
}
