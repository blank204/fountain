package com.fountain.launcher.notifications

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fountain.launcher.data.CapturedNotificationEntity
import com.fountain.launcher.data.NotificationRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One app's captured notifications, newest first. */
data class InboxGroup(
    val packageName: String,
    val appLabel: String,
    val items: List<CapturedNotificationEntity>,
)

class InboxViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = NotificationRepository(app)

    /** Grouped by app; the app with the most recent notification comes first. */
    val groups: StateFlow<List<InboxGroup>> =
        repo.inbox.map(::groupByApp)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun onClear() {
        viewModelScope.launch { repo.clearInbox() }
    }

    fun onClearApp(packageName: String) {
        viewModelScope.launch { repo.clearApp(packageName) }
    }

    private fun groupByApp(inbox: List<CapturedNotificationEntity>): List<InboxGroup> =
        // The inbox arrives newest first and groupBy keeps encounter order, so both the
        // groups and the items inside them stay newest first.
        inbox.groupBy { it.packageName }.map { (pkg, items) ->
            InboxGroup(pkg, items.first().appLabel, items)
        }
}
