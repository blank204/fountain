package com.fountain.launcher.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fountain.launcher.gate.CAP_CHOICES_SECONDS
import com.fountain.launcher.gate.PAUSE_CHOICES_SECONDS
import com.fountain.launcher.gate.WINDOW_CHOICES_MINUTES
import com.fountain.launcher.gate.pauseLabel
import com.fountain.launcher.ui.theme.FountainPalette

/** Behavior settings: the DataStore toggles, made reachable (spec §2.3/§2.5). */
@Composable
fun PreferencesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PreferencesViewModel = viewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val pause = settings.pauseDefaults

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(FountainPalette.Background)
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            Text(
                text = "←",
                style = MaterialTheme.typography.titleLarge,
                color = FountainPalette.Mono5,
                modifier = Modifier.clickable(onClick = onBack).padding(end = 4.dp),
            )
            Text(
                text = "Behavior",
                style = MaterialTheme.typography.titleLarge,
                color = FountainPalette.Mono6,
            )
        }

        ChoiceRow(
            title = "Pause before reopening",
            subtitle = "When you reopen a timed app soon after using it, wait this long first. Each app can have its own in Gated apps.",
            choices = PAUSE_CHOICES_SECONDS.map { it to pauseLabel(it) },
            selected = pause.pauseSeconds,
            onSelect = viewModel::setPauseSeconds,
        )
        if (pause.pauseSeconds > 0) {
            ChoiceRow(
                title = "Counts as a reopen within",
                choices = WINDOW_CHOICES_MINUTES.map { it to "$it min" },
                selected = pause.windowMinutes,
                onSelect = viewModel::setPauseWindowMinutes,
            )
            ToggleRow(
                title = "Grow with each reopen",
                subtitle = "Each reopen within an hour doubles the pause. An hour away resets it.",
                checked = pause.grows,
                onCheckedChange = viewModel::setPauseGrows,
            )
            if (pause.grows) {
                ChoiceRow(
                    title = "Longest pause",
                    choices = CAP_CHOICES_SECONDS.map { it to pauseLabel(it) },
                    selected = pause.capSeconds,
                    onSelect = viewModel::setPauseCapSeconds,
                )
            }
        }

        ToggleRow(
            title = "Read notifications",
            subtitle = "Master switch. Off: Fountain ignores all notifications and leaves them in the normal shade, whatever your per-app rules say.",
            checked = settings.notificationReadingEnabled,
            onCheckedChange = viewModel::setNotificationReading,
        )
    }
}
