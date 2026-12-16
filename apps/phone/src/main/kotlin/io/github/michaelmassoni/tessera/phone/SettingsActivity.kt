package io.github.michaelmassoni.tessera.phone

import android.app.role.RoleManager
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.settings.ChoiceSetting
import io.github.michaelmassoni.tessera.core.settings.LauncherIcon
import io.github.michaelmassoni.tessera.core.settings.SettingsCategory
import io.github.michaelmassoni.tessera.core.settings.SwitchSetting
import io.github.michaelmassoni.tessera.core.settings.TesseraSettingsActivity
import io.github.michaelmassoni.tessera.phone.data.ScreeningSettings
import io.github.michaelmassoni.tessera.phone.engine.ScreenAction
import io.github.michaelmassoni.tessera.phone.engine.ScreeningRules
import io.github.michaelmassoni.tessera.core.design.R as DesignR

class SettingsActivity : TesseraSettingsActivity() {
    override val launcherIcon =
        LauncherIcon.of(
            glyph = R.drawable.ic_launcher_foreground,
            colourBackground = R.color.ic_launcher_background,
            lightBackground = R.color.ic_launcher_light_background,
            lightForeground = R.color.ic_launcher_light_foreground,
            darkBackground = R.color.ic_launcher_dark_background,
            darkForeground = R.color.ic_launcher_dark_foreground,
        )

    @Composable
    override fun categories(): List<SettingsCategory> {
        var rules by remember { mutableStateOf(ScreeningSettings.get(this)) }
        val isDefault = remember { getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_DIALER) == true }

        fun update(new: ScreeningRules) {
            rules = new
            ScreeningSettings.set(this, new)
        }
        return listOf(
            // docs/phone.md, "Call screening".
            SettingsCategory(
                key = "screening",
                title = stringResource(R.string.settings_screening),
                icon = DesignR.drawable.ic_block,
                summary = stringResource(if (rules.active) R.string.settings_screening_on else R.string.settings_screening_off),
            ) {
                if (!isDefault) Note(stringResource(R.string.screen_needs_default))
                ActionChoice(stringResource(R.string.screen_unknown), rules.unknown) { update(rules.copy(unknown = it)) }
                ActionChoice(stringResource(R.string.screen_hidden), rules.hidden) { update(rules.copy(hidden = it)) }
                ActionChoice(stringResource(R.string.screen_spam), rules.spam) { update(rules.copy(spam = it)) }
                SwitchSetting(
                    title = stringResource(R.string.screen_repeat),
                    summary = stringResource(R.string.screen_repeat_summary),
                    checked = rules.repeatCallers,
                    onCheckedChange = { update(rules.copy(repeatCallers = it)) },
                )
                Note(stringResource(R.string.screen_explain))
            },
        )
    }
}

@Composable
private fun ActionChoice(
    title: String,
    selected: ScreenAction,
    onSelect: (ScreenAction) -> Unit,
) {
    ChoiceSetting(
        title = title,
        options = ScreenAction.entries,
        selected = selected,
        label = {
            stringResource(
                when (it) {
                    ScreenAction.Ring -> R.string.screen_ring
                    ScreenAction.Silence -> R.string.screen_silence
                    ScreenAction.Decline -> R.string.screen_decline
                },
            )
        },
        onSelect = onSelect,
    )
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
