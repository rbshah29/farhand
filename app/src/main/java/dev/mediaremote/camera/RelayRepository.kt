package dev.mediaremote.camera

import android.util.Log
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import dev.mediaremote.data.Settings
import dev.mediaremote.data.Vault
import dev.mediaremote.data.userDoc
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.PeerConnection.IceServer
import java.io.IOException

private const val TAG = "Relay"
private const val READ_MS = 3_000L
private const val CHECK_MS = 30 * 60_000L
private const val RENEW_BEFORE_MS = 12 * 60 * 60_000L

class RelayRepository(
    private val settings: Settings,
    private val vault: Vault = Vault("farhand_relay"),
    private val newPass: suspend (RelayKey) -> RelayPass = ::askCloudflare,
) {
    fun observe(uid: String): Flow<RelayPass?> = relayDoc(uid).snapshots().map(::passFrom)

    suspend fun servers(uid: String): List<IceServer> {
        val pass = try {
            withTimeoutOrNull(READ_MS) { passFrom(relayDoc(uid).get().await()) }
        } catch (e: FirebaseFirestoreException) {
            Log.w(TAG, "Could not read the relay", e)
            null
        }
        if (pass == null || pass.expiresAtMs <= System.currentTimeMillis()) return emptyList()
        return pass.servers.map {
            IceServer.builder(it.urls).setUsername(it.username).setPassword(it.credential).createIceServer()
        }
    }

    suspend fun turnOn(uid: String, key: RelayKey) {
        val pass = newPass(key)
        publish(uid, pass)
        settings.setRelayKey(vault.lock("${key.id}\n${key.secret}"))
    }

    suspend fun turnOff(uid: String) {
        forgetKey()
        relayDoc(uid).delete().await()
    }

    suspend fun forgetKey() = settings.setRelayKey(null)

    suspend fun keepFresh(uid: String): Nothing {
        while (true) {
            try {
                renew(uid)
            } catch (e: IOException) {
                Log.w(TAG, "Could not renew the relay", e)
            } catch (e: FirebaseFirestoreException) {
                Log.w(TAG, "Could not renew the relay", e)
            }
            delay(CHECK_MS)
        }
    }

    suspend fun renew(uid: String) {
        val key = key() ?: return
        val shared = relayDoc(uid).get(Source.SERVER).await()
        val pass = passFrom(shared)
        val movedAway = pass?.keyDevice != null && pass.keyDevice != settings.deviceId()
        if (!shared.exists() || movedAway) return forgetKey()
        val left = (pass?.expiresAtMs ?: 0) - System.currentTimeMillis()
        if (left < RENEW_BEFORE_MS || pass?.keyDevice == null) publish(uid, newPass(key))
    }

    private suspend fun key(): RelayKey? {
        val (id, secret) = settings.relayKey.first()?.let(vault::unlock)?.split("\n")?.takeIf { it.size == 2 } ?: return null
        return RelayKey(id, secret)
    }

    private suspend fun publish(uid: String, pass: RelayPass) {
        val servers = pass.servers.map { mapOf("urls" to it.urls, "username" to it.username, "credential" to it.credential) }
        val shared = mapOf("servers" to servers, "expiresAt" to pass.expiresAtMs, "keyDevice" to settings.deviceId())
        relayDoc(uid).set(shared).await()
    }

    private fun passFrom(doc: DocumentSnapshot): RelayPass? {
        val expiresAt = doc.getLong("expiresAt") ?: return null
        val servers = (doc.get("servers") as? List<*>).orEmpty().mapNotNull { entry ->
            val server = entry as? Map<*, *> ?: return@mapNotNull null
            RelayServer(
                urls = (server["urls"] as? List<*>).orEmpty().filterIsInstance<String>().ifEmpty { return@mapNotNull null },
                username = server["username"] as? String ?: return@mapNotNull null,
                credential = server["credential"] as? String ?: return@mapNotNull null,
            )
        }
        return RelayPass(servers, expiresAt, doc.getString("keyDevice"))
    }

    private fun relayDoc(uid: String): DocumentReference = userDoc(uid).collection("relay").document("pass")
}
