package dev.mediaremote.service

import android.service.notification.NotificationListenerService
import dev.mediaremote.App
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MediaListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onListenerConnected() {
        scope.launch { CommandService.startIfEnabled(application as App) }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
