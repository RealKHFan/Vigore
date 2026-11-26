package io.github.realkhfan.vigore.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.realkhfan.vigore.data.OpenFoodFacts
import zxingcpp.BarcodeReader
import java.util.concurrent.Executors

/** Opens Vigore's page in the system settings, where Camera and (on GrapheneOS) Network can be turned on. */
fun openAppInfo(context: Context) {
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
}

/**
 * The camera reading EAN-13, EAN-8, UPC-A and UPC-E barcodes. While [active], each code read goes to [onCode].
 * Frames are analysed in memory only; no photo is taken or kept. Asks for the camera the first time it's shown.
 */
@Composable
fun ScanCamera(active: Boolean, onCode: (String) -> Unit) = CameraPermission("Vigore needs the camera to read barcodes. It only looks for the code; no photo is taken or kept.") {
    var torch by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        CameraPreview(active, torch, onCode)
        Box(
            Modifier.align(Alignment.Center).fillMaxWidth(0.8f).height(140.dp)
                .border(3.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(16.dp)),
        )
        CameraHint(if (active) "Point the camera at the barcode" else "Looking it up…", Modifier.align(Alignment.TopCenter))
        TorchButton(torch, Modifier.align(Alignment.BottomEnd)) { torch = !torch }
    }
}

/** Shows [content] once the camera is allowed; asks the first time, and explains with [reason] until it is. */
@Composable
fun CameraPermission(reason: String, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; asked = true }
    LaunchedEffect(Unit) { if (!granted && !asked) ask.launch(Manifest.permission.CAMERA) }
    if (granted) return content()
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(reason, textAlign = TextAlign.Center)
        Button(onClick = { ask.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
        if (asked) TextButton(onClick = { openAppInfo(context) }) { Text("Open app info") }
    }
}

/** A short line over the camera picture. */
@Composable
fun CameraHint(text: String, modifier: Modifier = Modifier) {
    Surface(color = Color.Black.copy(alpha = 0.55f), shape = RoundedCornerShape(12.dp), modifier = modifier.padding(16.dp)) {
        Text(text, color = Color.White, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

@Composable
fun TorchButton(on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, modifier = modifier.padding(16.dp)) {
        Icon(if (on) Icons.Default.FlashlightOff else Icons.Default.FlashlightOn, contentDescription = if (on) "Light off" else "Light on")
    }
}

@Composable
private fun CameraPreview(active: Boolean, torch: Boolean, onCode: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val isActive = rememberUpdatedState(active)
    val currentOnCode = rememberUpdatedState(onCode)
    val controller = remember { LifecycleCameraController(context) }
    DisposableEffect(owner) {
        val analysis = Executors.newSingleThreadExecutor()
        val main = ContextCompat.getMainExecutor(context)
        val reader = BarcodeReader(
            BarcodeReader.Options(formats = setOf(BarcodeReader.Format.EAN_13, BarcodeReader.Format.EAN_8, BarcodeReader.Format.UPC_A, BarcodeReader.Format.UPC_E), tryRotate = true),
        )
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        controller.imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
        controller.setImageAnalysisAnalyzer(analysis) { image ->
            image.use {
                if (isActive.value) {
                    reader.read(it).firstNotNullOfOrNull { r -> r.text?.takeIf(OpenFoodFacts::isBarcode) }
                        ?.let { code -> main.execute { currentOnCode.value(code) } }
                }
            }
        }
        controller.bindToLifecycle(owner)
        onDispose {
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            analysis.shutdown()
        }
    }
    LaunchedEffect(torch) { controller.enableTorch(torch) }
    AndroidView(
        factory = { PreviewView(it).apply { this.controller = controller; scaleType = PreviewView.ScaleType.FILL_CENTER } },
        modifier = Modifier.fillMaxSize(),
    )
}
