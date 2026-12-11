package com.fountain.launcher.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fountain.launcher.common.AccessibilityUtil
import com.fountain.launcher.common.NotificationAccessUtil
import com.fountain.launcher.common.SystemAccess
import com.fountain.launcher.data.FountainSettings
import com.fountain.launcher.data.SettingsRepository
import com.fountain.launcher.fountain.FountainScreen
import com.fountain.launcher.home.HomeScreen
import com.fountain.launcher.notifications.InboxScreen
import com.fountain.launcher.onboarding.OnboardingScreen
import com.fountain.launcher.settings.AboutScreen
import com.fountain.launcher.settings.GatedAppsScreen
import com.fountain.launcher.settings.HiddenAppsScreen
import com.fountain.launcher.settings.NotificationRulesScreen
import com.fountain.launcher.settings.PreferencesScreen
import com.fountain.launcher.settings.SettingsHubScreen
import com.fountain.launcher.ui.theme.FountainPalette
import com.fountain.launcher.ui.theme.FountainTheme
import kotlinx.coroutines.launch

/** Screens reachable from the launcher host. Kept as a tiny enum — no nav library needed yet. */
private enum class Screen {
    Home, Onboarding, Settings, GatedApps, NotificationRules, Inbox, Behavior, HiddenApps, About
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            FountainTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = FountainPalette.Mono0,
                ) {
                    FountainApp()
                }
            }
        }
    }
}

@Composable
private fun FountainApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsFlow = remember { SettingsRepository(context).settings }
    // initialValue marks onboarding "seen" so the first-run screen never flashes before
    // the real value loads; the real value drives the effect below.
    val settings by settingsFlow.collectAsStateWithLifecycle(
        initialValue = FountainSettings(onboardingSeen = true)
    )

    var screen by rememberSaveable { mutableStateOf(Screen.Home) }
    // The home screen has two pages: the fountain (first) and the app list (swipe up).
    var showFountain by rememberSaveable { mutableStateOf(true) }

    // The Home button re-delivers the HOME intent to this singleTask activity. Treat it
    // like every launcher does: leave Fountain's own settings and go to the first page.
    // Onboarding is exempt so a stray Home press doesn't abandon first-run setup.
    val activity = context as? ComponentActivity
    DisposableEffect(activity) {
        val listener = Consumer<Intent> { intent ->
            if (intent.hasCategory(Intent.CATEGORY_HOME) && screen != Screen.Onboarding) {
                screen = Screen.Home
                showFountain = true
            }
        }
        activity?.addOnNewIntentListener(listener)
        onDispose { activity?.removeOnNewIntentListener(listener) }
    }

    // Coming back to the home screen (after unlocking, or leaving an app) lands on the
    // fountain page. Only from Home: returning from a system settings page opened by
    // Fountain's own settings must not throw the user out of them.
    var permCheck by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permCheck++
                if (screen == Screen.Home) showFountain = true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // First run: drop into onboarding once.
    var onboardingRouted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(settings.onboardingSeen) {
        if (!settings.onboardingSeen && !onboardingRouted) {
            onboardingRouted = true
            screen = Screen.Onboarding
        }
    }

    val setupIncomplete = remember(permCheck) {
        !SystemAccess.isDefaultLauncher(context) ||
            !AccessibilityUtil.isServiceEnabled(context) ||
            !NotificationAccessUtil.isEnabled(context)
    }

    // The fountain page is full-bleed so the fountain runs edge to edge; everything else
    // is inset from the status bar and nav buttons.
    if (screen == Screen.Home && showFountain) {
        // The first home page: Back has nowhere to go, so swallow it rather than letting
        // the system finish the launcher activity.
        BackHandler {}
        FountainScreen(onOpenApps = { showFountain = false })
    } else Box(Modifier.fillMaxSize().systemBarsPadding()) {
        when (screen) {
            Screen.Home -> {
                // Back from the app list returns to the fountain page.
                BackHandler { showFountain = true }
                HomeScreen(
                    onOpenSettings = { screen = Screen.Settings },
                    setupIncomplete = setupIncomplete,
                    onFinishSetup = { screen = Screen.Onboarding },
                    onBack = { showFountain = true },
                )
            }

            Screen.Onboarding -> {
                BackHandler { screen = Screen.Home }
                OnboardingScreen(
                    onFinish = {
                        scope.launch { SettingsRepository(context).setOnboardingSeen(true) }
                        screen = Screen.Home
                    }
                )
            }

            Screen.Settings -> {
                BackHandler { screen = Screen.Home }
                SettingsHubScreen(
                    onGated = { screen = Screen.GatedApps },
                    onNotifications = { screen = Screen.NotificationRules },
                    onInbox = { screen = Screen.Inbox },
                    onBehavior = { screen = Screen.Behavior },
                    onHidden = { screen = Screen.HiddenApps },
                    onAbout = { screen = Screen.About },
                    onBack = { screen = Screen.Home },
                )
            }

            Screen.GatedApps -> {
                BackHandler { screen = Screen.Settings }
                GatedAppsScreen(onBack = { screen = Screen.Settings })
            }

            Screen.NotificationRules -> {
                BackHandler { screen = Screen.Settings }
                NotificationRulesScreen(onBack = { screen = Screen.Settings })
            }

            Screen.Inbox -> {
                BackHandler { screen = Screen.Settings }
                InboxScreen(onBack = { screen = Screen.Settings })
            }

            Screen.Behavior -> {
                BackHandler { screen = Screen.Settings }
                PreferencesScreen(onBack = { screen = Screen.Settings })
            }

            Screen.HiddenApps -> {
                BackHandler { screen = Screen.Settings }
                HiddenAppsScreen(onBack = { screen = Screen.Settings })
            }

            Screen.About -> {
                BackHandler { screen = Screen.Settings }
                AboutScreen(onBack = { screen = Screen.Settings })
            }
        }
    }
}
