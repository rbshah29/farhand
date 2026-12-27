package dev.mediaremote.tv

import java.io.IOException

const val TV_REMOTE_PORT = 6466
const val TV_PAIRING_PORT = 6467

data class PairedTv(val id: String, val name: String, val host: String)

data class FoundTv(val name: String, val host: String)

enum class TvKey(val code: Int) {
    UP(19),
    DOWN(20),
    LEFT(21),
    RIGHT(22),
    OK(23),
    BACK(4),
    HOME(3),
    VOLUME_UP(24),
    VOLUME_DOWN(25),
    MUTE(164),
    POWER(26),
    PLAY_PAUSE(85),
    ENTER(66),
    DELETE(67),
}

enum class TvApp(val label: String, val link: String) {
    NETFLIX("Netflix", "netflix://"),
    YOUTUBE("YouTube", "vnd.youtube://"),
    PRIME_VIDEO("Prime Video", "https://app.primevideo.com"),
}

enum class TvProblem(val message: String, val retry: Boolean = true) {
    NO_WIFI("This phone isn't on Wi-Fi. Connect it to the same Wi-Fi as the TV."),
    OTHER_NETWORK("This phone seems to be on a different network from the TV. Connect both to the same Wi-Fi."),
    UNREACHABLE("The TV isn't answering. It may be off, or on a different Wi-Fi."),
    NOT_ANDROID_TV("Something answered, but it doesn't offer the Android TV remote."),
    LOST("Lost the connection to the TV."),
    NOT_PAIRED("The TV no longer accepts this phone. Forget the TV, then pair it again.", retry = false),
    WRONG_TV("A different device answered at the TV's address. If you reset the TV, forget it and pair again.", retry = false),
    REJECTED("The TV rejected the pairing. Start again to get a new code."),
    WRONG_CODE("That code doesn't match. Check the code on the TV."),
}

class TvException(val problem: TvProblem, cause: Throwable? = null) : IOException(problem.message, cause)

data class TvVolume(val level: Int, val max: Int, val muted: Boolean)

enum class TvLinkStatus { CONNECTING, CONNECTED, FAILED }

data class TvState(
    val status: TvLinkStatus = TvLinkStatus.CONNECTING,
    val problem: TvProblem? = null,
    val on: Boolean = false,
    val volume: TvVolume? = null,
    val canType: Boolean = false,
    val canOpenApps: Boolean = false,
)
