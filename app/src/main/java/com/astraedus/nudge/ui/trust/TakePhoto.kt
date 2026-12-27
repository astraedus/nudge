package com.astraedus.nudge.ui.trust

import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.astraedus.nudge.R
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Takes the photo for a receipt: a full-screen preview, a shutter, and a switch between the two
 * cameras. The camera is open only while this is on screen.
 *
 * This is the ONE place Nudge takes a picture. It goes from the camera to memory, is re-encoded
 * ([ReceiptJpeg]) and handed to [onTaken]; nothing else ever writes it, and never to the gallery.
 */
@Composable
internal fun TakePhoto(onTaken: (ByteArray) -> Unit, onFailed: () -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val currentOnFailed by rememberUpdatedState(onFailed)
    val currentOnTaken by rememberUpdatedState(onTaken)

    var front by rememberSaveable { mutableStateOf(true) }
    var canSwitch by remember { mutableStateOf(false) }
    var taking by remember { mutableStateOf(false) }
    // Not [front]: a phone with one camera uses that one whichever was asked for.
    var mirror by remember { mutableStateOf(true) }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val capture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(ReceiptJpeg.MAX_SIDE, ReceiptJpeg.MAX_SIDE * 3 / 4),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()
            )
            .build()
    }
    val encoder = remember { Executors.newSingleThreadExecutor() }
    // Closed while the picture was still being taken: it is dropped, not kept.
    val closed = remember { AtomicBoolean(false) }
    DisposableEffect(Unit) {
        onDispose {
            closed.set(true)
            encoder.shutdown()
        }
    }

    DisposableEffect(owner, front) {
        val preview = Preview.Builder().build()
        var provider: ProcessCameraProvider? = null
        var disposed = false
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (disposed) return@addListener
            try {
                val cameras = future.get()
                val hasFront = cameras.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                val hasBack = cameras.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                canSwitch = hasFront && hasBack
                val selector = when {
                    front && hasFront || !hasBack -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> CameraSelector.DEFAULT_BACK_CAMERA
                }
                mirror = selector == CameraSelector.DEFAULT_FRONT_CAMERA
                preview.setSurfaceProvider(previewView.surfaceProvider)
                cameras.bindToLifecycle(owner, selector, preview, capture)
                provider = cameras
            } catch (e: Exception) {
                currentOnFailed()
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            disposed = true
            provider?.unbind(preview, capture)
        }
    }

    val shoot = {
        taking = true
        previewView.display?.let { capture.targetRotation = it.rotation }
        val main = ContextCompat.getMainExecutor(context)
        capture.takePicture(encoder, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val jpeg = runCatching {
                    image.use { ReceiptJpeg.encode(it.toBitmap(), it.imageInfo.rotationDegrees, mirror) }
                }.getOrNull()
                main.execute { if (closed.get()) Unit else if (jpeg != null) currentOnTaken(jpeg) else currentOnFailed() }
            }

            override fun onError(exception: ImageCaptureException) = main.execute { if (!closed.get()) currentOnFailed() }
        })
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close), tint = Color.White)
            }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().systemBarsPadding().padding(24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f))
            Shutter(enabled = !taking, onClick = shoot)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (canSwitch) {
                    IconButton(onClick = { front = !front }, enabled = !taking) {
                        Icon(
                            Icons.Outlined.Cameraswitch,
                            contentDescription = stringResource(R.string.trust_camera_switch),
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Shutter(enabled: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.trust_camera_take)
    Box(
        Modifier
            .size(76.dp)
            .clip(CircleShape)
            .border(4.dp, Color.White, CircleShape)
            .padding(9.dp)
            .background(Color.White.copy(alpha = if (enabled) 1f else 0.4f), CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
    )
}
