package dev.mediaremote

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

enum class ScreenCover(val color: Int, val brightness: Float, val description: String) {
    BLACK(Color.BLACK, 0.01f, "Black screen. Tap to close."),
    LIGHT(0xFFFFD9A0.toInt(), 0.7f, "Night light. Tap to close."),
}

class BlackActivity : ComponentActivity() {
    private val token = Any()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as App
        val view = View(this).apply { setOnClickListener { finish() } }
        setContentView(view)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, view).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        latest = token
        val first = if (intent.getBooleanExtra(EXTRA_LIGHT, false)) ScreenCover.LIGHT else ScreenCover.BLACK
        show(view, first)
        app.cover.value = first
        lifecycleScope.launch {
            combine(app.camera, app.cover) { camera, cover -> cover.takeIf { camera != null } }.collect {
                if (it == null) finish() else show(view, it)
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing && latest === token) (application as App).cover.value = null
        super.onDestroy()
    }

    private fun show(view: View, cover: ScreenCover) {
        view.setBackgroundColor(cover.color)
        view.contentDescription = cover.description
        window.attributes = window.attributes.apply { screenBrightness = cover.brightness }
    }

    companion object {
        private const val EXTRA_LIGHT = "light"
        private var latest: Any? = null

        fun intent(context: Context, cover: ScreenCover): Intent = Intent(context, BlackActivity::class.java)
            .putExtra(EXTRA_LIGHT, cover == ScreenCover.LIGHT)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}
