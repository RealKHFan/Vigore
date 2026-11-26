package io.github.realkhfan.vigore.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import android.os.Process
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.ffmpegkit.tesseract.TesseractConfig
import dev.ffmpegkit.tesseract.TesseractOCR
import io.github.realkhfan.vigore.data.Label
import io.github.realkhfan.vigore.data.LabelValues
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** On-device text recognition: Tesseract with the German and English models. The library ships 64-bit ARM only. */
object LabelReader {
    val available: Boolean get() = Process.is64Bit() && "arm64-v8a" in Build.SUPPORTED_64_BIT_ABIS

    /**
     * The text on [photo]. The engine is started and stopped for each photo, so leaving the screen while it reads
     * can't free it under the running read.
     */
    suspend fun read(context: Context, photo: Bitmap): String = withContext(Dispatchers.Default) {
        val ocr = TesseractOCR()
        try {
            // Page mode 6 reads a table row by row, keeping each name on the line with its numbers.
            ocr.initialize(context, "deu+eng", TesseractConfig(pageSegMode = 6))
            ocr.recognize(photo).text
        } finally {
            ocr.release()
        }
    }
}

/** A photo held in memory only, turned upright. */
suspend fun LifecycleCameraController.photo(): Bitmap = suspendCancellableCoroutine { done ->
    takePicture(Dispatchers.Default.asExecutor(), object : ImageCapture.OnImageCapturedCallback() {
        override fun onCaptureSuccess(image: ImageProxy) {
            val upright = try {
                val b = image.toBitmap()
                val turn = image.imageInfo.rotationDegrees
                if (turn == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(turn.toFloat()) }, true)
            } catch (e: Exception) {
                done.resumeWithException(e)
                return
            } finally {
                image.close()
            }
            done.resume(upright)
        }

        override fun onError(e: ImageCaptureException) = done.resumeWithException(e)
    })
}

/**
 * Photographs a nutrition table and reads it on the phone. [onRead] gets the values when at least one was found;
 * otherwise the screen stays open and says what to try.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabelScanScreen(onClose: () -> Unit, onRead: (LabelValues) -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var torch by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Read the label") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close") } },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            CameraPermission("Vigore needs the camera to read the nutrition table. The photo stays in memory while it's read and is dropped after.") {
                val controller = rememberCapture(torch)
                Box(Modifier.fillMaxSize()) {
                    AndroidView(
                        factory = { PreviewView(it).apply { this.controller = controller; scaleType = PreviewView.ScaleType.FILL_CENTER } },
                        modifier = Modifier.fillMaxSize(),
                    )
                    CameraHint(
                        if (reading) "Reading the label…" else problem ?: "Fill the picture with the nutrition table, straight and well lit",
                        Modifier.align(Alignment.TopCenter),
                    )
                    if (reading) {
                        CircularProgressIndicator(Modifier.align(Alignment.BottomCenter).padding(24.dp).size(48.dp))
                    } else {
                        Button(
                            onClick = {
                                reading = true
                                scope.launch {
                                    val read = try {
                                        Label.parse(LabelReader.read(context, controller.photo()))
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Throwable) { // camera error, or the reader failing to start on this phone
                                        null
                                    }
                                    reading = false
                                    problem = when {
                                        read == null -> "Couldn't take or read the photo. Try again."
                                        read.values.isEmpty() -> "No nutrition table found. Come closer, hold still, avoid glare."
                                        else -> null
                                    }
                                    if (read != null && read.values.isNotEmpty()) onRead(read)
                                }
                            },
                            modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp),
                        ) { Text("Take photo") }
                    }
                    TorchButton(torch, Modifier.align(Alignment.BottomEnd)) { torch = !torch }
                }
            }
        }
    }
}

/** The camera with only photo capture, about 3 MP: plenty for label text, quick to read, and more than progress photos keep. */
@Composable
fun rememberCapture(torch: Boolean, front: Boolean = false): LifecycleCameraController {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val controller = remember { LifecycleCameraController(context) }
    DisposableEffect(owner) {
        controller.setEnabledUseCases(CameraController.IMAGE_CAPTURE)
        controller.imageCaptureResolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(ResolutionStrategy(Size(2048, 1536), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
        controller.bindToLifecycle(owner)
        onDispose { controller.unbind() }
    }
    LaunchedEffect(torch) { controller.enableTorch(torch) }
    LaunchedEffect(front) { controller.cameraSelector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA }
    return controller
}
