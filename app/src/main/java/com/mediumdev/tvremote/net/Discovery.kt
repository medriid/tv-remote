package com.mediumdev.tvremote.net

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress

data class FoundTv(val name: String, val host: String)

/** TVs and boxes on this network that offer Android's remote service. */
object Discovery {
    private const val TYPE = "_androidtvremote2._tcp"

    /** The TVs seen so far, again whenever one comes or goes. Searches for as long as it is collected. */
    fun tvs(context: Context): Flow<List<FoundTv>> = callbackFlow {
        val nsd = context.getSystemService(NsdManager::class.java)
        val found = LinkedHashMap<String, FoundTv>()
        val lost = HashSet<String>()
        val waiting = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val search = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) { lost -= info.serviceName; waiting.trySend(info) }
            override fun onServiceLost(info: NsdServiceInfo) {
                lost += info.serviceName
                if (found.remove(info.serviceName) != null) trySend(found.values.toList())
            }
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, error: Int) { close() }
            override fun onStopDiscoveryFailed(type: String, error: Int) {}
        }
        nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, search)
        // Android resolves one service at a time.
        launch {
            for (info in waiting) {
                val host = resolve(nsd, info) ?: continue
                if (info.serviceName in lost) continue
                found[info.serviceName] = FoundTv(info.serviceName, host)
                trySend(found.values.toList())
            }
        }
        awaitClose { runCatching { nsd.stopServiceDiscovery(search) } }
    }

    /** Where the TV with this name is now, in case the router gave it a new address. */
    suspend fun find(context: Context, name: String, millis: Long): String? = withTimeoutOrNull(millis) {
        tvs(context).first { list -> list.any { it.name == name } }.first { it.name == name }.host
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(nsd: NsdManager, info: NsdServiceInfo): String? {
        val answer = CompletableDeferred<String?>()
        runCatching {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, error: Int) { answer.complete(null) }
                override fun onServiceResolved(info: NsdServiceInfo) {
                    val all = if (Build.VERSION.SDK_INT >= 34) info.hostAddresses else listOfNotNull(info.host)
                    answer.complete((all.firstOrNull { it is Inet4Address } ?: all.firstOrNull())?.hostAddress)
                }
            })
        }.onFailure { return null }
        return withTimeoutOrNull(5000) { answer.await() }
    }
}

/** Wakes a TV whose network stays awake while it is off. */
object WakeOnLan {
    fun send(mac: String, host: String) {
        val address = mac.split(':', '-').mapNotNull { it.toIntOrNull(16)?.toByte() }.toByteArray()
        if (address.size != 6) return
        val packet = ByteArray(6) { -1 } + ByteArray(96) { address[it % 6] }
        val targets = listOf("255.255.255.255", host.substringBeforeLast('.', "") + ".255")
        DatagramSocket().use { socket ->
            socket.broadcast = true
            for (target in targets) runCatching {
                socket.send(DatagramPacket(packet, packet.size, InetAddress.getByName(target), 9))
            }
        }
    }
}
