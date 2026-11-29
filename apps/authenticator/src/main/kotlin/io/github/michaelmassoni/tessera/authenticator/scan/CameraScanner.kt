package io.github.michaelmassoni.tessera.authenticator.scan

import android.util.Size
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.michaelmassoni.tessera.authenticator.R
import io.github.michaelmassoni.tessera.authenticator.ui.ScannerSlot
import kotlinx.coroutines.awaitCancellation
import java.util.concurrent.Executors

/**
 * The back camera through CameraX's Compose viewfinder, each frame read for a QR code. Bound to
 * the screen's lifecycle, so the camera is released when the screen goes.
 */
@Composable
fun CameraScanner(
    slot: ScannerSlot,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var request by remember { mutableStateOf<SurfaceRequest?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val onCode by rememberUpdatedState(slot.onCode)
    val onTorchAvailable by rememberUpdatedState(slot.onTorchAvailable)

    LaunchedEffect(owner) {
        val provider = ProcessCameraProvider.awaitInstance(context)
        val preview = Preview.Builder().build().apply { setSurfaceProvider { request = it } }
        val main = ContextCompat.getMainExecutor(context)
        val worker = Executors.newSingleThreadExecutor()
        val analysis =
            ImageAnalysis
                .Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setResolutionSelector(
                    ResolutionSelector
                        .Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                        ).build(),
                ).build()
        analysis.setAnalyzer(worker, QrReader.Analyzer { text -> main.execute { onCode(text) } })
        try {
            camera =
                runCatching { provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis) }
                    .recoverCatching { provider.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis) }
                    .getOrNull()
            onTorchAvailable(camera?.cameraInfo?.hasFlashUnit() == true)
            awaitCancellation()
        } finally {
            provider.unbind(preview, analysis)
            worker.shutdown()
        }
    }
    LaunchedEffect(camera, slot.torch) {
        camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(slot.torch)
    }
    val description = stringResource(R.string.viewfinder)
    request?.let {
        CameraXViewfinder(
            surfaceRequest = it,
            modifier =
                slot.modifier.then(modifier).semantics {
                    contentDescription =
                        description
                },
        )
    }
}
