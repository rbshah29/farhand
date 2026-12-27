package dev.mediaremote.tv

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import java.net.Inet4Address
import java.net.InetAddress
import kotlin.coroutines.resume
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

class TvNetwork(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    fun explain(problem: TvProblem, host: String): TvProblem {
        if (problem != TvProblem.UNREACHABLE && problem != TvProblem.LOST) return problem
        val network = connectivity.activeNetwork ?: return TvProblem.NO_WIFI
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return TvProblem.NO_WIFI
        val local = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        if (!local) return TvProblem.NO_WIFI
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return problem
        val tv = parseIpv4(host) ?: return problem
        val own = connectivity.getLinkProperties(network)?.linkAddresses.orEmpty().filter { it.address is Inet4Address }
        val reachable = own.isEmpty() || own.any { sameSubnet(it.address.address, tv, it.prefixLength) }
        return if (reachable) problem else TvProblem.OTHER_NETWORK
    }

    fun discover(): Flow<List<FoundTv>> = callbackFlow {
        val found = linkedMapOf<String, FoundTv>()
        val toResolve = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        var running = true
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(service: NsdServiceInfo) {
                toResolve.trySend(service)
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                launch {
                    found.remove(service.serviceName)
                    send(found.values.toList())
                }
            }

            override fun onStartDiscoveryFailed(type: String, code: Int) {
                Log.w(TAG, "Discovery did not start: $code")
                running = false
            }

            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
        }
        send(emptyList())
        launch {
            for (service in toResolve) {
                val host = resolve(service)?.hostAddress ?: continue
                found[service.serviceName] = FoundTv(service.serviceName, host)
                send(found.values.toList())
            }
        }
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose { if (running) nsd.stopServiceDiscovery(listener) }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(service: NsdServiceInfo): InetAddress? = suspendCancellableCoroutine { result ->
        nsd.resolveService(
            service,
            object : NsdManager.ResolveListener {
                override fun onServiceResolved(resolved: NsdServiceInfo) = result.resume(resolved.host)
                override fun onResolveFailed(failed: NsdServiceInfo, code: Int) = result.resume(null)
            },
        )
    }

    private companion object {
        const val TAG = "TvNetwork"
        const val SERVICE_TYPE = "_androidtvremote2._tcp"
    }
}

fun parseIpv4(text: String): ByteArray? {
    val parts = text.trim().split(".")
    if (parts.size != 4) return null
    return parts.map { part ->
        if (part.length !in 1..3 || !part.all { it in '0'..'9' }) return null
        part.toInt().takeIf { it <= 255 }?.toByte() ?: return null
    }.toByteArray()
}

fun sameSubnet(a: ByteArray, b: ByteArray, prefixLength: Int): Boolean =
    a.size == b.size && (0 until prefixLength.coerceAtMost(a.size * 8)).all { bit ->
        val mask = 0x80 ushr (bit % 8)
        a[bit / 8].toInt() and mask == b[bit / 8].toInt() and mask
    }
