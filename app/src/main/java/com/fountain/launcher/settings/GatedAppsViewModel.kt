package com.fountain.launcher.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fountain.launcher.data.FountainDatabase
import com.fountain.launcher.data.GatedAppRepository
import com.fountain.launcher.data.PauseRuleEntity
import com.fountain.launcher.data.SettingsRepository
import com.fountain.launcher.gate.PauseDefaults
import com.fountain.launcher.home.AppEntry
import com.fountain.launcher.home.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class GatedAppsUiState(
    val loading: Boolean = true,
    val query: String = "",
    val apps: List<AppEntry> = emptyList(),
    val gatedPackages: Set<String> = emptySet(),
    /** Per-app reopen-pause settings, by package. Apps without one use [defaults]. */
    val rules: Map<String, PauseRuleEntity> = emptyMap(),
    val defaults: PauseDefaults = PauseDefaults(),
)

/** Multi-select picker: designate any installed app as time-gated (spec §2.3). */
class GatedAppsViewModel(app: Application) : AndroidViewModel(app) {

    private val appRepo = AppRepository(app)
    private val gatedRepo = GatedAppRepository(app)
    private val ruleDao = FountainDatabase.get(app).pauseRuleDao()

    private val allApps = MutableStateFlow<List<AppEntry>>(emptyList())
    private val query = MutableStateFlow("")
    private val loading = MutableStateFlow(true)

    private val pauseSettings = combine(
        ruleDao.observeAll().map { rules -> rules.associateBy { it.packageName } },
        SettingsRepository(app).settings.map { it.pauseDefaults },
    ) { rules, defaults -> rules to defaults }

    val uiState: StateFlow<GatedAppsUiState> =
        combine(allApps, query, loading, gatedRepo.gatedPackages, pauseSettings) { apps, q, isLoading, gated, pause ->
            val filtered =
                if (q.isBlank()) apps
                else apps.filter { it.label.contains(q.trim(), ignoreCase = true) }
            GatedAppsUiState(
                loading = isLoading,
                query = q,
                apps = filtered,
                gatedPackages = gated,
                rules = pause.first,
                defaults = pause.second,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GatedAppsUiState())

    init {
        viewModelScope.launch {
            val apps = withContext(Dispatchers.IO) { appRepo.loadApps(includeHidden = true) }
            allApps.value = apps
            loading.value = false
        }
    }

    fun onQueryChange(newQuery: String) {
        query.value = newQuery
    }

    fun onToggle(app: AppEntry, gated: Boolean) {
        viewModelScope.launch { gatedRepo.setGated(app.packageName, gated) }
    }

    /** Sets this app's own pause; null goes back to the default. */
    fun onSetPause(packageName: String, seconds: Int?) = updateRule(packageName) { it.copy(pauseSeconds = seconds) }

    /** Sets whether this app's pause grows; null goes back to the default. */
    fun onSetGrows(packageName: String, grows: Boolean?) = updateRule(packageName) { it.copy(grows = grows) }

    private fun updateRule(packageName: String, change: (PauseRuleEntity) -> PauseRuleEntity) {
        viewModelScope.launch {
            val current = ruleDao.get(packageName) ?: PauseRuleEntity(packageName, null, null)
            val updated = change(current)
            // A rule that overrides nothing is not kept.
            if (updated.pauseSeconds == null && updated.grows == null) ruleDao.delete(packageName)
            else ruleDao.upsert(updated)
        }
    }
}
