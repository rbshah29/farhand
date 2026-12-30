package dev.mediaremote.camera

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val PASS_HOST = "https://rtc.live.cloudflare.com/v1/turn/keys"
private const val PASS_TIMEOUT_MS = 15_000
private const val PASS_SECONDS = 86_400L
private val KEY_ID = Regex("[A-Za-z0-9_-]+")
private val SECRET = Regex("[\\x21-\\x7E]+")

data class RelayKey(val id: String, val secret: String)

data class RelayServer(val urls: List<String>, val username: String, val credential: String)

data class RelayPass(val servers: List<RelayServer>, val expiresAtMs: Long, val keyDevice: String? = null)

class RelayKeyException : IOException("Cloudflare did not accept that key. Check the ID and the secret.")

internal suspend fun askCloudflare(key: RelayKey): RelayPass = withContext(Dispatchers.IO) {
    if (!KEY_ID.matches(key.id) || !SECRET.matches(key.secret)) throw RelayKeyException()
    val now = System.currentTimeMillis()
    val connection = URL("$PASS_HOST/${key.id}/credentials/generate-ice-servers").openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "POST"
        connection.connectTimeout = PASS_TIMEOUT_MS
        connection.readTimeout = PASS_TIMEOUT_MS
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer ${key.secret}")
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write("""{"ttl":$PASS_SECONDS}""".toByteArray()) }
        when (val code = connection.responseCode) {
            in 200..299 -> Unit
            in 400..404 -> throw RelayKeyException()
            else -> throw IOException("Cloudflare answered with error $code. Try again later.")
        }
        val servers = relayServersFrom(connection.inputStream.bufferedReader().use { it.readText() })
        RelayPass(servers, now + PASS_SECONDS * 1_000)
    } finally {
        connection.disconnect()
    }
}

internal fun relayServersFrom(body: String): List<RelayServer> = try {
    val servers = JSONObject(body).getJSONArray("iceServers")
    (0 until servers.length()).map { servers.getJSONObject(it) }.mapNotNull { server ->
        val username = server.optString("username").ifEmpty { return@mapNotNull null }
        RelayServer(urlsFrom(server.get("urls")), username, server.getString("credential"))
    }.ifEmpty { throw IOException("Cloudflare sent no relay") }
} catch (e: JSONException) {
    throw IOException("Cloudflare sent an answer Farhand does not understand", e)
}

private fun urlsFrom(value: Any): List<String> =
    if (value is JSONArray) (0 until value.length()).map { value.getString(it) } else listOf(value.toString())
