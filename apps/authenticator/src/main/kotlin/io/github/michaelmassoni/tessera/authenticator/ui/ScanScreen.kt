package io.github.michaelmassoni.tessera.authenticator.ui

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import io.github.michaelmassoni.tessera.authenticator.R
import io.github.michaelmassoni.tessera.authenticator.engine.Account
import io.github.michaelmassoni.tessera.authenticator.engine.OtpUri
import io.github.michaelmassoni.tessera.authenticator.engine.Scanned
import io.github.michaelmassoni.tessera.authenticator.engine.TransferCollector
import kotlinx.coroutines.delay
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** What the camera view gets: where to draw, the torch, and where to send each code read. */
class ScannerSlot(
    val modifier: Modifier,
    val torch: Boolean,
    val onCode: (String) -> Unit,
    val onTorchAvailable: (Boolean) -> Unit,
)

/** The Scan screen with its camera permission and what each QR code means. */
@Composable
internal fun ScanRoute(
    scanner: @Composable (ScannerSlot) -> Unit,
    onAdd: (List<Account>) -> Unit,
    onMicrosoft: () -> Unit,
    onEnterKey: () -> Unit,
    onScreenshot: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) {
        if (!granted && !asked) {
            asked = true
            ask.launch(Manifest.permission.CAMERA)
        }
    }
    val collector = remember { TransferCollector() }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var problem by remember { mutableIntStateOf(0) }
    var last by remember { mutableStateOf("") }
    LaunchedEffect(problem, last) {
        if (problem != 0) {
            delay(PROBLEM_MS)
            problem = 0
            last = ""
        }
    }

    fun onCode(text: String) {
        if (text == last) return
        last = text
        when (val s = OtpUri.parseScan(text)) {
            is Scanned.Accounts -> {
                onAdd(s.accounts)
            }

            is Scanned.TransferPart -> {
                val all = collector.offer(s)
                if (all != null) onAdd(all) else progress = collector.scanned to collector.size
            }

            Scanned.MicrosoftPush -> {
                onMicrosoft()
            }

            is Scanned.Unusable -> {
                problem = R.string.unusable
            }

            Scanned.NotOtp -> {
                problem = R.string.not_otp
            }
        }
    }

    ScanScreen(
        granted = granted,
        progress = progress,
        problem = problem,
        onAllow = {
            if (asked && !granted) {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
                )
            } else {
                asked = true
                ask.launch(Manifest.permission.CAMERA)
            }
        },
        deniedOnce = asked,
        onEnterKey = onEnterKey,
        onScreenshot = onScreenshot,
        onBack = onBack,
        viewfinder = { modifier, torch, onTorch -> scanner(ScannerSlot(modifier, torch, ::onCode, onTorch)) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScanScreen(
    granted: Boolean,
    progress: Pair<Int, Int>?,
    problem: Int,
    onAllow: () -> Unit,
    onEnterKey: () -> Unit,
    onScreenshot: () -> Unit,
    onBack: () -> Unit,
    viewfinder: @Composable (Modifier, Boolean, (Boolean) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    deniedOnce: Boolean = false,
) {
    var torch by rememberSaveable { mutableStateOf(false) }
    var hasTorch by remember { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.scan_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    if (granted && hasTorch) {
                        IconToggleButton(checked = torch, onCheckedChange = { torch = it }) {
                            Icon(
                                painterResource(if (torch) R.drawable.ic_flashlight_off else R.drawable.ic_flashlight_on),
                                stringResource(if (torch) R.string.torch_off else R.string.torch_on),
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
                    viewfinder(Modifier.fillMaxSize().padding(2.dp).clip(MaterialTheme.shapes.extraLarge), torch) { hasTorch = it }
                }
                val text =
                    when {
                        problem != 0 -> stringResource(problem)
                        progress != null -> stringResource(R.string.scan_transfer, progress.first, progress.second)
                        else -> stringResource(R.string.scan_hint)
                    }
                Text(
                    text,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (problem != 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                Spacer(Modifier.weight(1f))
                Others(onScreenshot, onEnterKey)
            } else {
                Spacer(Modifier.weight(1f))
                Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(painterResource(R.drawable.ic_qr_code_scanner), null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.camera_needed),
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.camera_needed_text),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = onAllow) {
                            Text(stringResource(if (deniedOnce) R.string.open_settings else R.string.allow_camera))
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Others(onScreenshot, onEnterKey)
            }
        }
    }
}

@Composable
private fun Others(
    onScreenshot: () -> Unit,
    onEnterKey: () -> Unit,
) {
    Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = onScreenshot, modifier = Modifier.fillMaxWidth()) {
            Icon(painterResource(DesignR.drawable.ic_image), null)
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.choose_screenshot))
        }
        OutlinedButton(onClick = onEnterKey, modifier = Modifier.fillMaxWidth()) {
            Icon(painterResource(R.drawable.ic_key), null)
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.enter_key))
        }
    }
}

private const val PROBLEM_MS = 2500L
