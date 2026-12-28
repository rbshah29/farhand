package dev.mediaremote.executor

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import dev.mediaremote.R

private val LINK = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)

fun findLink(text: String?): String? =
    text?.let { LINK.find(it)?.value?.trimEnd('.', ',', ')', ']', '!', '?', ';', ':', '\'') }

class Links(private val context: Context) {
    private val notifications = NotificationManagerCompat.from(context)

    @SuppressLint("MissingPermission")
    fun offer(link: String, title: String?) {
        val uri = link.toUri()
        if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrEmpty()) {
            throw CommandException("Only web links can be sent")
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Links sent to this device", NotificationManager.IMPORTANCE_HIGH),
        )
        val blocked = notifications.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE
        if (!notifications.areNotificationsEnabled() || blocked) {
            throw CommandException("Notifications are off on this device, so it cannot show the link")
        }
        notifications.notify(
            link, NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_play)
                .setContentTitle(title?.takeIf { it.isNotBlank() } ?: "Link from your other device")
                .setContentText("Tap to open ${uri.host}")
                .setContentIntent(open(uri))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build(),
        )
    }

    private fun open(uri: Uri): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private companion object {
        const val CHANNEL_ID = "links"
        const val NOTIFICATION_ID = 4
    }
}
