package dev.mediaremote.tv

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.Closeable
import java.security.interfaces.RSAPublicKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val Context.tvStore by preferencesDataStore("tvs")
private const val CODE_TIMEOUT_MS = 20_000

class TvRepository(private val context: Context) {
    val identity = TvIdentity()
    val network = TvNetwork(context)

    private val tvsKey = stringPreferencesKey("paired")

    val paired: Flow<List<PairedTv>> = context.tvStore.data.map { decode(it[tvsKey]) }

    suspend fun save(tv: PairedTv) = update { list -> list.filter { it.id != tv.id } + tv }

    suspend fun rename(id: String, name: String) {
        val clean = name.trim().ifEmpty { return }
        update { list -> list.map { if (it.id == id) it.copy(name = clean) else it } }
    }

    suspend fun move(id: String, host: String) =
        update { list -> list.map { if (it.id == id) it.copy(host = host) else it } }

    suspend fun forget(id: String) = update { list -> list.filter { it.id != id } }

    suspend fun startPairing(host: String, name: String?): PendingPairing {
        val socket = TvSocket(identity, host, TV_PAIRING_PORT)
        var ready = false
        try {
            return withContext(Dispatchers.IO) { requestCode(socket, host, name) }.also { ready = true }
        } catch (e: TvException) {
            throw TvException(network.explain(e.problem, host), e)
        } finally {
            if (!ready) socket.close()
        }
    }

    private fun requestCode(socket: TvSocket, host: String, name: String?): PendingPairing {
        socket.connect(expectedId = null, readTimeoutMs = CODE_TIMEOUT_MS)
        val certificate = socket.tvCertificate
        val tvKey = certificate.publicKey as? RSAPublicKey ?: throw TvException(TvProblem.NOT_ANDROID_TV)
        val pairing = TvPairing(socket, identity.publicKey, tvKey)
        pairing.requestCode(Build.MODEL)
        val label = name ?: tvNameFrom(certificate) ?: "Android TV"
        return PendingPairing(this, socket, pairing, PairedTv(tvId(certificate), label, host))
    }

    private suspend fun update(change: (List<PairedTv>) -> List<PairedTv>) {
        context.tvStore.edit { it[tvsKey] = encode(change(decode(it[tvsKey]))) }
    }

    private fun encode(tvs: List<PairedTv>): String = JSONArray(
        tvs.map { JSONObject(mapOf("id" to it.id, "name" to it.name, "host" to it.host)) },
    ).toString()

    private fun decode(json: String?): List<PairedTv> {
        val array = JSONArray(json ?: return emptyList())
        return List(array.length()) { index ->
            val tv = array.getJSONObject(index)
            PairedTv(tv.getString("id"), tv.getString("name"), tv.getString("host"))
        }
    }
}

class PendingPairing(
    private val repository: TvRepository,
    private val socket: TvSocket,
    private val pairing: TvPairing,
    val tv: PairedTv,
) : Closeable by socket {
    suspend fun finish(code: String): PairedTv = withContext(Dispatchers.IO) {
        pairing.submitCode(code)
        repository.save(tv)
        close()
        tv
    }
}
