package com.fountain.launcher.onboarding

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.fountain.launcher.common.AccessibilityUtil
import com.fountain.launcher.common.NotificationAccessUtil
import com.fountain.launcher.common.SystemAccess
import com.fountain.launcher.compliance.DisclosureGate
import com.fountain.launcher.compliance.SensitiveService
import com.fountain.launcher.data.SettingsRepository
import com.fountain.launcher.ui.theme.FountainPalette
import kotlinx.coroutines.launch

/**
 * First-run setup (spec §4). Steps are ordered by importance — default launcher and the
 * Samsung battery step first, since without them force-kick silently fails. Statuses
 * refresh whenever the screen resumes, so it's resumable rather than a one-shot wizard.
 */
@Composable
fun OnboardingScreen(onFinish: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    // Play requires a prominent disclosure before a sensitive service is granted. This
    // holds whichever one is being disclosed; the gate renders over the step list.
    var pendingDisclosure by remember { mutableStateOf<SensitiveService?>(null) }

    var refresh by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refresh++ }

    // Reading `refresh` here makes every status below recompute on resume.
    @Suppress("UNUSED_EXPRESSION") refresh

    val postNotifGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED

    Box(modifier.fillMaxSize()) {
        Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FountainPalette.Background)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Set up Fountain",
            style = MaterialTheme.typography.titleLarge,
            color = FountainPalette.Mono6,
        )
        Text(
            text = "Go through these in order. Optional ones can be skipped, and you can turn any of them off later in your phone’s settings.",
            style = MaterialTheme.typography.labelSmall,
            color = FountainPalette.Mono3,
        )

        Step(
            title = "Make Fountain your home",
            why = "So pressing Home opens Fountain instead of your phone’s usual home screen.",
            done = SystemAccess.isDefaultLauncher(context),
            action = "Choose",
            onAction = { SystemAccess.openHomeSettings(context) },
        )
        Step(
            title = "Keep Fountain running",
            why = "Samsung pauses apps it thinks you aren’t using. Allow this so time limits and notifications keep working while your phone sits idle. Then also add Fountain to “Never sleeping apps” in Battery settings.",
            done = SystemAccess.isIgnoringBatteryOptimizations(context),
            action = "Allow",
            onAction = { SystemAccess.requestIgnoreBatteryOptimizations(context) },
        )
        Step(
            title = "Close apps when time is up",
            why = "Uses Accessibility to see which app is open, so Fountain can send you back home when the time you picked for an app runs out.",
            done = AccessibilityUtil.isServiceEnabled(context),
            action = "Enable",
            onAction = { pendingDisclosure = SensitiveService.ACCESSIBILITY },
        )
        Step(
            title = "Collect notifications",
            why = "Optional. Fountain gathers notifications into its own inbox so you can read them later, and can silence the apps you choose.",
            done = NotificationAccessUtil.isEnabled(context),
            action = "Grant",
            onAction = { pendingDisclosure = SensitiveService.NOTIFICATION_LISTENER },
        )
        Step(
            title = "Let Fountain notify you",
            why = "Optional. Shows how much time an app has left, and tells you when something new lands in the inbox.",
            done = postNotifGranted,
            action = "Allow",
            onAction = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            },
        )
        Step(
            title = "Close apps right on time",
            why = "Recommended. Lets Fountain close an app the minute its time runs out, even while your phone is asleep. Without it, Android may let it run a few minutes over.",
            done = SystemAccess.canScheduleExactAlarms(context),
            action = "Allow",
            onAction = { SystemAccess.openExactAlarmSettings(context) },
        )
        Button(
            onClick = onFinish,
            colors = ButtonDefaults.buttonColors(
                containerColor = FountainPalette.PurplePrimary,
                contentColor = FountainPalette.Mono6,
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) {
            Text("Done", style = MaterialTheme.typography.bodyLarge)
        }
        }

        // Consent is persisted before the system settings screen opens. A Step only
        // renders its action button while the service is off, so gating the grant
        // action gates every enable — no extra conditions needed.
        pendingDisclosure?.let { service ->
            DisclosureGate(
                service = service,
                onConsent = {
                    scope.launch {
                        val repo = SettingsRepository(context)
                        when (service) {
                            SensitiveService.ACCESSIBILITY -> repo.setConsentAccessibility(true)
                            SensitiveService.NOTIFICATION_LISTENER -> repo.setConsentNotifications(true)
                        }
                    }
                    when (service) {
                        SensitiveService.ACCESSIBILITY -> AccessibilityUtil.openSettings(context)
                        SensitiveService.NOTIFICATION_LISTENER -> NotificationAccessUtil.openSettings(context)
                    }
                    pendingDisclosure = null
                },
                onDismiss = { pendingDisclosure = null },
            )
        }
    }
}

@Composable
private fun Step(
    title: String,
    why: String,
    done: Boolean,
    action: String,
    onAction: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(FountainPalette.Surface)
            .padding(16.dp),
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = (if (done) "✓ " else "") + title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (done) FountainPalette.CyanGlow else FountainPalette.Mono6,
            )
            Text(
                text = why,
                style = MaterialTheme.typography.labelSmall,
                color = FountainPalette.Mono3,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        // A granted step offers nothing, so the only way to reach a grant is while it is
        // still off. The disclosure gating relies on that.
        if (!done) {
            TextButton(onClick = onAction) {
                Text(action, color = FountainPalette.MagentaHi)
            }
        }
    }
}
