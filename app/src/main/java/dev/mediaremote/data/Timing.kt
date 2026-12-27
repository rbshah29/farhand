package dev.mediaremote.data

const val HEARTBEAT_MS = 60_000L
const val ONLINE_WINDOW_MS = 2 * HEARTBEAT_MS
const val COMMAND_MAX_AGE_MS = 60_000L

fun isOnline(online: Boolean, lastSeenMs: Long?, nowMs: Long): Boolean =
    online && lastSeenMs != null && nowMs - lastSeenMs < ONLINE_WINDOW_MS

fun isLeftover(other: Device, self: Device, previousId: String?, nowMs: Long): Boolean = when {
    other.id == self.id -> false
    other.id == previousId -> true
    else -> !other.stableId && other.model != null && other.model == self.model &&
        !isOnline(other.online, other.lastSeenMs, nowMs)
}

fun isExpired(createdAtMs: Long?, nowMs: Long): Boolean =
    createdAtMs != null && nowMs - createdAtMs > COMMAND_MAX_AGE_MS

fun extrapolatePosition(
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    speed: Float,
    elapsedMs: Long,
): Long {
    val moved = if (isPlaying) positionMs + (elapsedMs.coerceAtLeast(0) * speed).toLong() else positionMs
    return if (durationMs > 0) moved.coerceIn(0, durationMs) else moved.coerceAtLeast(0)
}

fun NowPlaying.positionAt(nowMs: Long): Long =
    extrapolatePosition(positionMs, durationMs, isPlaying, speed, nowMs - (updatedAtMs ?: nowMs))

fun minutesUntil(targetMs: Long, nowMs: Long): Long =
    ((targetMs - nowMs).coerceAtLeast(0) + 59_999) / 60_000
