package com.tpa.snakewars

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.Inet4Address

private const val TAG = "LocalGames"
private const val SERVICE_TYPE = "_snakewars._tcp"
private const val ADDRESS_KEY = "address"

data class FoundGame(val name: String, val url: String)

/** Makes a hosted game show up on other phones on the same network. */
class GameAnnouncer(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private var listener: NsdManager.RegistrationListener? = null

    fun start(name: String, port: Int, address: String?) {
        stop()
        val service = NsdServiceInfo().apply {
            serviceName = name
            serviceType = SERVICE_TYPE
            this.port = port
            // Phones may otherwise be given an IPv6 address, which the server doesn't listen on.
            if (address != null) setAttribute(ADDRESS_KEY, address)
        }
        listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) {
                // Others can still join with the QR code or the address.
                Log.w(TAG, "The game can't be announced: error $error")
            }
        }.also { nsd.registerService(service, NsdManager.PROTOCOL_DNS_SD, it) }
    }

    fun stop() {
        listener?.let(nsd::unregisterService)
        listener = null
    }
}

/** Looks for games hosted on the same network. Use from the main thread. */
class GameFinder(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())

    // Without this, Android 12 and older drop the announcements of other phones.
    private val multicast = context.applicationContext.getSystemService(WifiManager::class.java)
        .createMulticastLock(TAG).apply { setReferenceCounted(false) }

    private val found = MutableStateFlow<List<FoundGame>>(emptyList())
    val games: StateFlow<List<FoundGame>> = found.asStateFlow()

    private var listener: NsdManager.DiscoveryListener? = null

    // Android looks up one service at a time.
    private val toResolve = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    fun start() {
        if (listener != null) return
        found.value = emptyList()
        multicast.acquire()
        listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) = onMain(this) {
                toResolve += info
                resolveNext()
            }

            override fun onServiceLost(info: NsdServiceInfo) = onMain(this) {
                toResolve.removeAll { it.serviceName == info.serviceName }
                found.update { games -> games.filter { it.name != info.serviceName } }
            }

            override fun onStartDiscoveryFailed(type: String, error: Int) {
                Log.w(TAG, "Can't look for games: error $error")
            }

            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
        }.also { nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, it) }
    }

    fun stop() {
        val current = listener ?: return
        listener = null
        toResolve.clear()
        multicast.release()
        try {
            nsd.stopServiceDiscovery(current)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "The search had already ended", e)
        }
    }

    private fun onMain(source: NsdManager.DiscoveryListener, action: () -> Unit) {
        main.post { if (listener === source) action() }
    }

    @Suppress("DEPRECATION") // The replacement needs Android 14.
    private fun resolveNext() {
        if (resolving) return
        val next = toResolve.removeFirstOrNull() ?: return
        resolving = true
        nsd.resolveService(next, object : NsdManager.ResolveListener {
            override fun onServiceResolved(info: NsdServiceInfo) = finish {
                val address = info.attributes[ADDRESS_KEY]?.decodeToString()
                    ?: (info.host as? Inet4Address)?.hostAddress
                    ?: return@finish
                val game = FoundGame(info.serviceName, "http://$address:${info.port}")
                found.update { games -> games.filter { it.name != game.name } + game }
            }

            override fun onResolveFailed(info: NsdServiceInfo, error: Int) = finish {
                Log.w(TAG, "Can't look up ${info.serviceName}: error $error")
            }

            private fun finish(action: () -> Unit) {
                main.post {
                    resolving = false
                    if (listener != null) action()
                    resolveNext()
                }
            }
        })
    }
}
