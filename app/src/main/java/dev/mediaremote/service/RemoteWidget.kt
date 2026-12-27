package dev.mediaremote.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews
import com.google.firebase.firestore.FirebaseFirestoreException
import dev.mediaremote.App
import dev.mediaremote.MainActivity
import dev.mediaremote.R
import dev.mediaremote.data.CommandType
import dev.mediaremote.remote.RemoteSummary
import dev.mediaremote.remote.control
import dev.mediaremote.remote.observeRemote
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class RemoteWidget : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        val command = COMMANDS[intent.action]
        if (command == null && intent.action != AppWidgetManager.ACTION_APPWIDGET_UPDATE) {
            super.onReceive(context, intent)
            return
        }
        val app = context.applicationContext as App
        val result = goAsync()
        refresh?.cancel()
        app.scope.launch {
            try {
                withTimeoutOrNull(RECEIVER_LIMIT_MS) { run(app, command) }
            } finally {
                result.finish()
            }
        }
    }

    private suspend fun run(app: App, command: CommandType?) {
        val uid = if (app.firebaseReady) app.auth.uid else null
        val deviceId = app.settings.remoteDevice.first()
        if (uid == null || deviceId == null) {
            show(app, null)
            return
        }
        val error = command?.let { app.control(uid, deviceId, it, timeoutMs = REPLY_MS) }
        refresh?.cancel()
        refresh = app.scope.launch { refresh(app, uid, deviceId, error) }
        if (command == null) refresh?.join()
    }

    private suspend fun refresh(app: App, uid: String, deviceId: String, error: String?) {
        var found = false
        try {
            withTimeoutOrNull(REFRESH_MS) {
                app.observeRemote(uid, deviceId).collect {
                    found = true
                    show(app, it.summary, error)
                }
            }
        } catch (e: FirebaseFirestoreException) {
            Log.w("RemoteWidget", "Could not refresh", e)
        }
        if (!found && error != null) show(app, RemoteSummary("", "Farhand", error, false, false))
    }

    companion object {
        private var refresh: Job? = null
        private const val RECEIVER_LIMIT_MS = 9_000L
        private const val REPLY_MS = 5_000L
        private const val REFRESH_MS = 2_500L
        private const val ACTION_TOGGLE = "dev.mediaremote.widget.TOGGLE"
        private const val ACTION_NEXT = "dev.mediaremote.widget.NEXT"
        private const val ACTION_PREVIOUS = "dev.mediaremote.widget.PREVIOUS"
        private val COMMANDS = mapOf(
            ACTION_TOGGLE to CommandType.TOGGLE,
            ACTION_NEXT to CommandType.NEXT,
            ACTION_PREVIOUS to CommandType.PREVIOUS,
        )

        fun show(context: Context, summary: RemoteSummary?, error: String? = null) {
            val views = RemoteViews(context.packageName, R.layout.widget_remote).apply {
                setTextViewText(R.id.widget_title, summary?.title ?: "Farhand")
                setTextViewText(R.id.widget_subtitle, error ?: summary?.subtitle ?: "Open a device in the app first")
                setImageViewResource(
                    R.id.widget_toggle, if (summary?.isPlaying == true) R.drawable.ic_pause else R.drawable.ic_play,
                )
                setContentDescription(R.id.widget_toggle, if (summary?.isPlaying == true) "Pause" else "Play")
                setOnClickPendingIntent(R.id.widget_root, MainActivity.openRemoteIntent(context))
                setOnClickPendingIntent(R.id.widget_toggle, tap(context, ACTION_TOGGLE))
                setOnClickPendingIntent(R.id.widget_next, tap(context, ACTION_NEXT))
                setOnClickPendingIntent(R.id.widget_previous, tap(context, ACTION_PREVIOUS))
            }
            AppWidgetManager.getInstance(context)
                ?.updateAppWidget(ComponentName(context, RemoteWidget::class.java), views)
        }

        private fun tap(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
            context, 0, Intent(context, RemoteWidget::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
