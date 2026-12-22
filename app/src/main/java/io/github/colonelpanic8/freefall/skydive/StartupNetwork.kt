package io.github.colonelpanic8.freefall.skydive

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import java.io.Closeable

/** Track only the system default. Skydive must follow the user's VPN and network policy. */
internal class StartupNetwork(
    context: Context,
) : Closeable {
    private val connectivity = checkNotNull(context.getSystemService(ConnectivityManager::class.java))
    private val lock = Any()
    private val ready = MutableStateFlow<Network?>(null)
    private var default: Network? = null
    private var blocked = false
    private var usable = false
    private val callback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                synchronized(lock) {
                    default = network
                    blocked = false
                    usable = false
                    ready.value = null
                }
                // Android 7 does not always deliver capabilities immediately after onAvailable.
                if (android.os.Build.VERSION.SDK_INT < 26) {
                    connectivity.getNetworkCapabilities(network)?.let { onCapabilitiesChanged(network, it) }
                }
            }

            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities,
            ) {
                val validated =
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                synchronized(lock) {
                    if (network != default) return
                    usable = validated
                    ready.value = network.takeIf { usable && !blocked }
                }
                Log.i(
                    "FreefallNetwork",
                    "Default network validated=$validated vpn=${capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)}",
                )
            }

            override fun onBlockedStatusChanged(
                network: Network,
                isBlocked: Boolean,
            ) {
                synchronized(lock) {
                    if (network != default) return
                    blocked = isBlocked
                    ready.value = network.takeIf { usable && !blocked }
                }
            }

            override fun onLost(network: Network) {
                synchronized(lock) {
                    if (network != default) return
                    default = null
                    ready.value = null
                }
            }
        }

    init {
        connectivity.registerDefaultNetworkCallback(callback)
        connectivity.activeNetwork?.let { active ->
            connectivity.getNetworkCapabilities(active)?.let { capabilities ->
                val validated =
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (validated) {
                    synchronized(lock) {
                        if (default == null) {
                            default = active
                            usable = true
                            blocked = false
                            ready.value = active
                        }
                    }
                }
            }
        }
    }

    suspend fun awaitReady(): Network = ready.filterNotNull().first()

    fun checkCurrent(network: Network) {
        if (network != ready.value || network != connectivity.activeNetwork) throw OfferNotSent()
    }

    override fun close() {
        connectivity.unregisterNetworkCallback(callback)
    }
}

internal suspend fun <T> retryUnsentOffer(attempt: suspend () -> T): T =
    try {
        attempt()
    } catch (_: OfferNotSent) {
        delay(400)
        attempt()
    }
