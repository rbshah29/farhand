package dev.mediaremote

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.mediaremote.executor.findLink
import dev.mediaremote.ui.FarhandTheme
import dev.mediaremote.ui.ShareScreen

class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = findLink(intent.getStringExtra(Intent.EXTRA_TEXT))
        val title = intent.getStringExtra(Intent.EXTRA_TITLE) ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
        setContent { FarhandTheme((application as App).settings) { ShareScreen(application as App, link, title, onClose = ::finish) } }
    }
}
