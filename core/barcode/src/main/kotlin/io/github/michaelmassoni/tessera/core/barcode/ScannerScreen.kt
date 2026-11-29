package io.github.michaelmassoni.tessera.core.barcode

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** The camera permission as a scanner screen needs it: asked once on opening, then from a button. */
@Immutable
class CameraPermission(
    val granted: Boolean,
    /** Asked and refused, so the button opens the app's settings instead. */
    val deniedOnce: Boolean,
    val request: () -> Unit,
)

@Composable
fun rememberCameraPermission(): CameraPermission {
    val context = LocalContext.current

    fun check() = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(check()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) {
        if (!granted && !asked) {
            asked = true
            ask.launch(Manifest.permission.CAMERA)
        }
    }
    // Back from the app's settings, where it may have been allowed.
    LifecycleResumeEffect(Unit) {
        granted = check()
        onPauseOrDispose {}
    }
    val deniedOnce = asked && !granted
    return CameraPermission(granted, deniedOnce) {
        if (deniedOnce) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
        } else {
            asked = true
            ask.launch(Manifest.permission.CAMERA)
        }
    }
}

/**
 * A scanner: the camera in a framed window with the torch in the top bar, [status] beneath it
 * (read out as it changes; in the error colour when [isProblem]), and [others] (the other ways to
 * add) at the bottom. [viewfinder] is [CameraScanner] (a stand-in in previews), which sends each
 * code to [onCode]. Without the camera permission, an explanation and a button take its place.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScreen(
    title: String,
    status: String,
    granted: Boolean,
    cameraNeededText: String,
    onAllow: () -> Unit,
    onBack: () -> Unit,
    onCode: (Barcode) -> Unit,
    viewfinder: @Composable (ScannerSlot) -> Unit,
    modifier: Modifier = Modifier,
    isProblem: Boolean = false,
    deniedOnce: Boolean = false,
    others: @Composable ColumnScope.() -> Unit = {},
) {
    var torch by rememberSaveable { mutableStateOf(false) }
    var hasTorch by remember { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.barcode_back))
                    }
                },
                actions = {
                    if (granted && hasTorch) {
                        IconToggleButton(checked = torch, onCheckedChange = { torch = it }) {
                            Icon(
                                painterResource(if (torch) R.drawable.ic_flashlight_off else R.drawable.ic_flashlight_on),
                                stringResource(if (torch) R.string.barcode_torch_off else R.string.barcode_torch_on),
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (granted) {
                Box(
                    Modifier
                        .widthIn(max = 480.dp)
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.extraLarge)
                        .border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary), MaterialTheme.shapes.extraLarge),
                    contentAlignment = Alignment.Center,
                ) {
                    viewfinder(
                        ScannerSlot(Modifier.fillMaxSize().padding(2.dp).clip(MaterialTheme.shapes.extraLarge), torch, onCode) {
                            hasTorch =
                                it
                        },
                    )
                }
                Text(
                    status,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            } else {
                Spacer(Modifier.weight(1f))
                Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(painterResource(R.drawable.ic_qr_code_scanner), null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.barcode_camera_needed),
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            cameraNeededText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = onAllow) {
                            Text(stringResource(if (deniedOnce) R.string.barcode_open_settings else R.string.barcode_allow_camera))
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Column(
                Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = others,
            )
        }
    }
}
