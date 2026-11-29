package io.github.michaelmassoni.tessera.authenticator.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.michaelmassoni.tessera.authenticator.R
import io.github.michaelmassoni.tessera.authenticator.engine.Account
import io.github.michaelmassoni.tessera.authenticator.engine.OtpUri
import io.github.michaelmassoni.tessera.authenticator.engine.Scanned
import io.github.michaelmassoni.tessera.authenticator.engine.TransferCollector
import io.github.michaelmassoni.tessera.core.barcode.Barcode
import io.github.michaelmassoni.tessera.core.barcode.ScannerScreen
import io.github.michaelmassoni.tessera.core.barcode.ScannerSlot
import io.github.michaelmassoni.tessera.core.barcode.rememberCameraPermission
import kotlinx.coroutines.delay
import io.github.michaelmassoni.tessera.core.design.R as DesignR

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
    val permission = rememberCameraPermission()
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

    fun onCode(code: Barcode) {
        val text = code.text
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
        granted = permission.granted,
        progress = progress,
        problem = problem,
        onAllow = permission.request,
        deniedOnce = permission.deniedOnce,
        onEnterKey = onEnterKey,
        onScreenshot = onScreenshot,
        onBack = onBack,
        onCode = ::onCode,
        viewfinder = scanner,
    )
}

@Composable
internal fun ScanScreen(
    granted: Boolean,
    progress: Pair<Int, Int>?,
    problem: Int,
    onAllow: () -> Unit,
    onEnterKey: () -> Unit,
    onScreenshot: () -> Unit,
    onBack: () -> Unit,
    onCode: (Barcode) -> Unit,
    viewfinder: @Composable (ScannerSlot) -> Unit,
    modifier: Modifier = Modifier,
    deniedOnce: Boolean = false,
) {
    ScannerScreen(
        title = stringResource(R.string.scan_title),
        status =
            when {
                problem != 0 -> stringResource(problem)
                progress != null -> stringResource(R.string.scan_transfer, progress.first, progress.second)
                else -> stringResource(R.string.scan_hint)
            },
        isProblem = problem != 0,
        granted = granted,
        deniedOnce = deniedOnce,
        cameraNeededText = stringResource(R.string.camera_needed_text),
        onAllow = onAllow,
        onBack = onBack,
        onCode = onCode,
        viewfinder = viewfinder,
        modifier = modifier,
    ) {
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
