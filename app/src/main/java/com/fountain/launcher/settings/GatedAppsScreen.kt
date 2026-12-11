package com.fountain.launcher.settings

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fountain.launcher.common.AccessibilityUtil
import com.fountain.launcher.data.PauseRuleEntity
import com.fountain.launcher.gate.PAUSE_CHOICES_SECONDS
import com.fountain.launcher.gate.PauseDefaults
import com.fountain.launcher.gate.pauseLabel
import com.fountain.launcher.gate.ruleSummary
import com.fountain.launcher.home.AppEntry
import com.fountain.launcher.ui.theme.FountainPalette

/**
 * Settings surface, so it renders in color (not the monochrome home). A switch per app
 * toggles the time gate; changes persist immediately via the view model.
 */
@Composable
fun GatedAppsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: GatedAppsViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // The timed app whose pause settings are open, if any.
    var sheetFor by remember { mutableStateOf<AppEntry?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(FountainPalette.Background),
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
            Column {
                Text(
                    text = "Gated apps",
                    style = MaterialTheme.typography.titleLarge,
                    color = FountainPalette.Mono6,
                )
                Text(
                    text = "Opening these asks for a time budget first.",
                    style = MaterialTheme.typography.labelSmall,
                    color = FountainPalette.Mono3,
                )
            }
        }

        if (!rememberAccessibilityEnabled()) {
            ForceKickBanner()
        }

        TextField(
            value = state.query,
            onValueChange = viewModel::onQueryChange,
            singleLine = true,
            placeholder = { Text("search", style = MaterialTheme.typography.bodyLarge) },
            textStyle = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = FountainPalette.Surface,
                unfocusedContainerColor = FountainPalette.Surface,
                focusedTextColor = FountainPalette.Mono6,
                unfocusedTextColor = FountainPalette.Mono5,
                focusedPlaceholderColor = FountainPalette.Mono3,
                unfocusedPlaceholderColor = FountainPalette.Mono3,
                cursorColor = FountainPalette.PurplePrimary,
                focusedIndicatorColor = FountainPalette.PurpleDeep,
                unfocusedIndicatorColor = FountainPalette.Mono2,
            ),
        )

        when {
            state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator(color = FountainPalette.PurplePrimary)
            }
            else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(state.apps, key = { it.packageName + it.component.className }) { app ->
                    val rule = state.rules[app.packageName]
                    GatedRow(
                        app = app,
                        gated = app.packageName in state.gatedPackages,
                        summary = rule?.let { ruleSummary(it.pauseSeconds, it.grows) },
                        onOpen = { sheetFor = app },
                        onToggle = { checked -> viewModel.onToggle(app, checked) },
                    )
                }
            }
        }
    }

    sheetFor?.let { app ->
        PauseSheet(
            app = app,
            rule = state.rules[app.packageName],
            defaults = state.defaults,
            onSetPause = { viewModel.onSetPause(app.packageName, it) },
            onSetGrows = { viewModel.onSetGrows(app.packageName, it) },
            onDismiss = { sheetFor = null },
        )
    }
}

/** Re-reads the accessibility grant each time the screen resumes (e.g. back from Settings). */
@Composable
private fun rememberAccessibilityEnabled(): Boolean {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var enabled by remember { mutableStateOf(AccessibilityUtil.isServiceEnabled(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                enabled = AccessibilityUtil.isServiceEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return enabled
}

@Composable
private fun ForceKickBanner() {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(FountainPalette.PurpleDeep)
            .clickable { AccessibilityUtil.openSettings(context) }
            .padding(16.dp),
    ) {
        Text(
            text = "Closing apps when time is up is off",
            style = MaterialTheme.typography.bodyLarge,
            color = FountainPalette.Mono6,
        )
        Text(
            text = "Fountain can still ask how long you want, but it can't send you home when the time runs out. Tap to turn on Accessibility for Fountain.",
            style = MaterialTheme.typography.labelSmall,
            color = FountainPalette.Mono5,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun GatedRow(
    app: AppEntry,
    gated: Boolean,
    summary: String?,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            // A timed app's row opens its pause settings; the switch still turns timing off.
            .clickable { if (gated) onOpen() else onToggle(true) }
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        ColorAppIcon(app.icon)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.label,
                style = MaterialTheme.typography.bodyLarge,
                color = FountainPalette.Mono5,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (gated && summary != null) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = FountainPalette.Mono3,
                )
            }
        }
        Switch(
            checked = gated,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = FountainPalette.MagentaHi,
                checkedTrackColor = FountainPalette.PurpleDeep,
                uncheckedThumbColor = FountainPalette.Mono4,
                uncheckedTrackColor = FountainPalette.Mono1,
            ),
        )
    }
}

@Composable
private fun ColorAppIcon(drawable: Drawable) {
    val image = androidx.compose.runtime.remember(drawable) {
        drawable.toBitmap(width = 144, height = 144).asImageBitmap()
    }
    Image(
        bitmap = image,
        contentDescription = null,
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(8.dp)),
    )
}

/** Choice value meaning "use the default" in the per-app sheet. */
private const val USE_DEFAULT = -1

/** One timed app's own pause settings. Each one can go back to the default. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PauseSheet(
    app: AppEntry,
    rule: PauseRuleEntity?,
    defaults: PauseDefaults,
    onSetPause: (Int?) -> Unit,
    onSetGrows: (Boolean?) -> Unit,
    onDismiss: () -> Unit,
) {
    // The page background, so the unselected chips (Surface) stand out against it.
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = FountainPalette.Background) {
        Column(modifier = Modifier.padding(bottom = 24.dp)) {
            Text(
                text = app.label,
                style = MaterialTheme.typography.titleLarge,
                color = FountainPalette.Mono6,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            ChoiceRow(
                title = "Pause before reopening",
                choices = listOf(USE_DEFAULT to "Default (${pauseLabel(defaults.pauseSeconds)})") +
                    PAUSE_CHOICES_SECONDS.map { it to pauseLabel(it) },
                selected = rule?.pauseSeconds ?: USE_DEFAULT,
                onSelect = { onSetPause(it.takeIf { v -> v != USE_DEFAULT }) },
            )
            ChoiceRow(
                title = "Grow with each reopen",
                choices = listOf(
                    USE_DEFAULT to "Default (${if (defaults.grows) "On" else "Off"})",
                    1 to "On",
                    0 to "Off",
                ),
                selected = when (rule?.grows) { null -> USE_DEFAULT; true -> 1; false -> 0 },
                onSelect = { onSetGrows(if (it == USE_DEFAULT) null else it == 1) },
            )
        }
    }
}
