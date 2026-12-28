package dev.mediaremote.executor

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.Rating
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import dev.mediaremote.data.CommandType
import dev.mediaremote.data.CustomAction
import dev.mediaremote.data.MediaApp
import dev.mediaremote.data.NowPlaying
import dev.mediaremote.data.PlaybackOptions
import dev.mediaremote.data.RepeatMode
import dev.mediaremote.data.extrapolatePosition
import dev.mediaremote.service.MediaListener
import dev.mediaremote.service.RemoteService

class MediaSessions(private val context: Context, private val onChanged: () -> Unit) {
    val appInfo = AppInfo(context)

    var artworkStale = true
        private set

    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(context, MediaListener::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val focus = Focus()
    private val hold = Hold()
    private var players: List<Player> = emptyList()
    private var started = false

    private inner class Player(val controller: MediaController) {
        val packageName: String get() = controller.packageName
        val compat = MediaControllerCompat(context, MediaSessionCompat.Token.fromToken(controller.sessionToken))

        private val callback = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) = changed()
            override fun onMetadataChanged(metadata: MediaMetadata?) {
                artworkStale = true
                changed()
            }
        }
        private val compatCallback = object : MediaControllerCompat.Callback() {
            override fun onSessionReady() = changed()
            override fun onShuffleModeChanged(shuffleMode: Int) = changed()
            override fun onRepeatModeChanged(repeatMode: Int) = changed()
        }

        fun watch() {
            controller.registerCallback(callback, handler)
            compat.registerCallback(compatCallback, handler)
        }

        fun unwatch() {
            controller.unregisterCallback(callback)
            compat.unregisterCallback(compatCallback)
        }
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { track(it.orEmpty()) }

    fun start(): Boolean {
        if (started) return true
        return try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, listener, handler)
            started = true
            track(manager.getActiveSessions(listener))
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun stop() {
        if (started) manager.removeOnActiveSessionsChangedListener(sessionsListener)
        started = false
        players.forEach { it.unwatch() }
        players = emptyList()
    }

    fun apps(): List<MediaApp> = players.distinctBy { it.packageName }.map { player ->
        MediaApp(
            packageName = player.packageName,
            label = appInfo.label(player.packageName),
            isPlaying = players.any { it.packageName == player.packageName && isPlaying(it.controller) },
        )
    }

    fun nowPlaying(): NowPlaying? {
        val player = pick(null) ?: return null
        val controller = player.controller
        val metadata = controller.metadata
        val state = controller.playbackState
        return NowPlaying(
            app = controller.packageName,
            title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).orEmpty(),
            artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE).orEmpty(),
            isPlaying = isPlaying(controller),
            positionMs = position(controller),
            durationMs = duration(controller),
            speed = state?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            updatedAtMs = null,
            options = options(player),
        )
    }

    fun takeArtwork(): Bitmap? {
        artworkStale = false
        val metadata = pick(null)?.controller?.metadata ?: return null
        return metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
    }

    fun pauseAll() {
        players.map { it.controller }.filter(::isPlaying).forEach { it.transportControls.pause() }
    }

    fun pauseEverything() {
        if (!start()) throw CommandException("Notification access is not granted on this device")
        pauseAll()
    }

    fun holdAll() {
        if (!start()) throw CommandException("Notification access is not granted on this device")
        hold.start(playingApps())
        pauseAll()
    }

    fun releaseHeld() {
        hold.release(playingApps()).forEach { app -> pick(app)?.controller?.transportControls?.play() }
    }

    fun untilTrackEnds(app: String?): () -> TimeLeft? {
        val first = pick(app)?.controller ?: throw CommandException("Nothing is playing on this device")
        if (duration(first) <= 0) throw CommandException("${appInfo.label(first.packageName)} does not say when this ends")
        val packageName = first.packageName
        var track = trackOf(first)
        var lastLeft = 0L
        return {
            pick(packageName)?.controller?.takeIf { duration(it) > 0 && (trackOf(it) == track || lastLeft > SKIPPED_MS) }?.let {
                track = trackOf(it)
                val speed = it.playbackState?.playbackSpeed?.takeIf { value -> value > 0f } ?: 1f
                lastLeft = ((duration(it) - position(it)) / speed).toLong()
                TimeLeft(lastLeft, moving = isPlaying(it))
            }
        }
    }

    private fun trackOf(controller: MediaController): String? =
        controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)

    private fun playingApps(): Set<String> =
        players.filter { isPlaying(it.controller) }.map { it.packageName }.toSet()

    fun run(type: CommandType, payload: Map<String, Any?>) {
        if (!start()) throw CommandException("Notification access is not granted on this device")
        val app = payload["app"] as? String
        val player = pick(app)
            ?: throw CommandException(
                if (app == null) "Nothing is playing on this device" else "${appInfo.label(app)} is no longer open",
            )
        val controller = player.controller
        val controls = controller.transportControls
        when (type) {
            CommandType.PLAY -> controls.play()
            CommandType.PAUSE -> controls.pause()
            CommandType.TOGGLE -> if (isPlaying(controller)) controls.pause() else controls.play()
            CommandType.NEXT -> controls.skipToNext()
            CommandType.PREVIOUS -> controls.skipToPrevious()
            CommandType.SEEK -> {
                val target = payload.number("positionMs")?.toLong()
                    ?: payload.number("seekMs")?.let { position(controller) + it.toLong() }
                    ?: throw CommandException("Seek needs a position")
                val duration = duration(controller)
                controls.seekTo(if (duration > 0) target.coerceIn(0, duration) else target.coerceAtLeast(0))
            }
            CommandType.SELECT_APP -> {
                focus.choose(app ?: throw CommandException("Choosing an app needs its name"))
                onChanged()
            }
            CommandType.SPEED -> {
                val speed = payload.number("speed")?.toFloat() ?: throw CommandException("Speed needs a value")
                controls.setPlaybackSpeed(speed.coerceIn(0.25f, 4f))
            }
            CommandType.SHUFFLE -> player.compat.transportControls.setShuffleMode(
                if (payload["on"] == true) PlaybackStateCompat.SHUFFLE_MODE_ALL else PlaybackStateCompat.SHUFFLE_MODE_NONE,
            )
            CommandType.REPEAT -> player.compat.transportControls.setRepeatMode(
                when (RepeatMode.fromWire(payload["mode"] as? String)) {
                    RepeatMode.OFF -> PlaybackStateCompat.REPEAT_MODE_NONE
                    RepeatMode.ALL -> PlaybackStateCompat.REPEAT_MODE_ALL
                    RepeatMode.ONE -> PlaybackStateCompat.REPEAT_MODE_ONE
                    null -> throw CommandException("Repeat needs a mode")
                },
            )
            CommandType.LIKE -> controls.setRating(likeRating(controller, payload["liked"] == true))
            CommandType.CUSTOM -> {
                val action = controller.playbackState?.customActions?.firstOrNull { it.action == payload["id"] }
                    ?: throw CommandException("${appInfo.label(player.packageName)} no longer offers that button")
                controls.sendCustomAction(action, action.extras)
            }
            else -> throw CommandException("Not a media command: ${type.wire}")
        }
    }

    private fun track(updated: List<MediaController>) {
        players.forEach { it.unwatch() }
        players = updated.filterNot(RemoteService::isMirror).map { Player(it) }
        players.forEach { it.watch() }
        artworkStale = true
        changed()
    }

    private fun changed() {
        focus.update(
            open = players.map { it.packageName },
            nowPlaying = playingApps(),
        )
        hold.update(playingApps())
        onChanged()
    }

    private fun pick(packageName: String?): Player? {
        val app = packageName ?: focus.current(players.map { it.packageName })
        val candidates = players.filter { it.packageName == app }
        return candidates.firstOrNull { isPlaying(it.controller) } ?: candidates.firstOrNull()
    }

    private fun options(player: Player): PlaybackOptions {
        val state = player.controller.playbackState ?: return PlaybackOptions(canSeek = false)
        fun can(action: Long) = state.actions and action != 0L
        return PlaybackOptions(
            canSeek = can(PlaybackState.ACTION_SEEK_TO),
            canSetSpeed = can(PlaybackStateCompat.ACTION_SET_PLAYBACK_SPEED),
            shuffle = if (can(PlaybackStateCompat.ACTION_SET_SHUFFLE_MODE)) {
                player.compat.shuffleMode > PlaybackStateCompat.SHUFFLE_MODE_NONE
            } else {
                null
            },
            repeat = if (can(PlaybackStateCompat.ACTION_SET_REPEAT_MODE)) {
                when (player.compat.repeatMode) {
                    PlaybackStateCompat.REPEAT_MODE_ONE -> RepeatMode.ONE
                    PlaybackStateCompat.REPEAT_MODE_ALL, PlaybackStateCompat.REPEAT_MODE_GROUP -> RepeatMode.ALL
                    else -> RepeatMode.OFF
                }
            } else {
                null
            },
            liked = if (can(PlaybackState.ACTION_SET_RATING)) liked(player.controller) else null,
            custom = state.customActions.take(MAX_CUSTOM_ACTIONS).map { CustomAction(it.action, it.name.toString()) },
        )
    }

    private fun liked(controller: MediaController): Boolean? {
        val rating = controller.metadata?.getRating(MediaMetadata.METADATA_KEY_USER_RATING)
        return when (controller.ratingType) {
            Rating.RATING_HEART -> rating?.hasHeart() == true
            Rating.RATING_THUMB_UP_DOWN -> rating?.isThumbUp == true
            else -> null
        }
    }

    private fun likeRating(controller: MediaController, liked: Boolean): Rating = when (controller.ratingType) {
        Rating.RATING_HEART -> Rating.newHeartRating(liked)
        Rating.RATING_THUMB_UP_DOWN ->
            if (liked) Rating.newThumbRating(true) else Rating.newUnratedRating(Rating.RATING_THUMB_UP_DOWN)
        else -> throw CommandException("${appInfo.label(controller.packageName)} does not support likes")
    }

    private fun isPlaying(controller: MediaController): Boolean = when (controller.playbackState?.state) {
        PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING -> true
        else -> false
    }

    private fun duration(controller: MediaController): Long =
        controller.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0) ?: 0

    private fun position(controller: MediaController): Long {
        val state = controller.playbackState ?: return 0
        return extrapolatePosition(
            positionMs = state.position.coerceAtLeast(0),
            durationMs = duration(controller),
            isPlaying = state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0,
            speed = state.playbackSpeed,
            elapsedMs = SystemClock.elapsedRealtime() - state.lastPositionUpdateTime,
        )
    }

    private fun Map<String, Any?>.number(key: String): Number? = this[key] as? Number

    private companion object {
        const val SKIPPED_MS = 5_000L
        const val MAX_CUSTOM_ACTIONS = 6
    }
}
