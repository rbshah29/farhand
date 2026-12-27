package dev.mediaremote.tv

private const val CONFIGURE = 1
private const val SET_ACTIVE = 2
private const val PING_REQUEST = 8
private const val PING_RESPONSE = 9
private const val KEY = 10
private const val IME_KEY = 20
private const val IME_EDIT = 21
private const val IME_SHOW = 22
private const val START = 40
private const val SET_VOLUME = 50
private const val APP_LINK = 90
private const val SHORT_PRESS = 3

object TvFeature {
    const val PING = 1
    const val KEYS = 1 shl 1
    const val TEXT = 1 shl 2
    const val POWER = 1 shl 5
    const val VOLUME = 1 shl 6
    const val APP_LINKS = 1 shl 9
    const val WANTED = PING or KEYS or TEXT or POWER or VOLUME or APP_LINKS
}

data class TextCounters(val ime: Int = 0, val field: Int = 0)

sealed interface TvMessage {
    data class Configure(val features: Int) : TvMessage
    data object SetActive : TvMessage
    data class Ping(val id: Int) : TvMessage
    data class Started(val on: Boolean) : TvMessage
    data class VolumeChanged(val volume: TvVolume) : TvMessage
    data class AppFocused(val counters: TextCounters) : TvMessage
    data class FieldFocused(val field: Int) : TvMessage
    data class TextEdited(val counters: TextCounters) : TvMessage
    data object Other : TvMessage
}

object TvMessages {
    fun decode(bytes: ByteArray): TvMessage {
        val message = ProtoMessage(bytes)
        message.message(CONFIGURE)?.let { return TvMessage.Configure(it.int(1)) }
        if (SET_ACTIVE in message) return TvMessage.SetActive
        message.message(PING_REQUEST)?.let { return TvMessage.Ping(it.int(1)) }
        message.message(START)?.let { return TvMessage.Started(it.int(1) != 0) }
        message.message(SET_VOLUME)?.let {
            return TvMessage.VolumeChanged(TvVolume(level = it.int(7), max = it.int(6), muted = it.int(8) != 0))
        }
        message.message(IME_KEY)?.let {
            return TvMessage.AppFocused(TextCounters(it.message(1)?.int(1) ?: 0, it.message(2)?.int(1) ?: 0))
        }
        message.message(IME_SHOW)?.let { return TvMessage.FieldFocused(it.message(2)?.int(1) ?: 0) }
        message.message(IME_EDIT)?.let { return TvMessage.TextEdited(TextCounters(it.int(1), it.int(2))) }
        return TvMessage.Other
    }

    fun configure(features: Int): ByteArray = proto {
        message(CONFIGURE) {
            int(1, features)
            message(2) {
                int(3, 1)
                string(4, "1")
                string(5, "atvremote")
                string(6, "1.0.0")
            }
        }
    }

    fun setActive(features: Int): ByteArray = proto { message(SET_ACTIVE) { int(1, features) } }

    fun pong(id: Int): ByteArray = proto { message(PING_RESPONSE) { int(1, id) } }

    fun key(key: TvKey): ByteArray = proto {
        message(KEY) {
            int(1, key.code)
            int(2, SHORT_PRESS)
        }
    }

    fun text(text: String, counters: TextCounters): ByteArray = proto {
        message(IME_EDIT) {
            int(1, counters.ime)
            int(2, counters.field)
            message(3) {
                int(1, 1)
                message(2) {
                    int(1, text.length)
                    int(2, text.length)
                    string(3, text)
                }
            }
        }
    }

    fun openLink(link: String): ByteArray = proto { message(APP_LINK) { string(1, link) } }
}
