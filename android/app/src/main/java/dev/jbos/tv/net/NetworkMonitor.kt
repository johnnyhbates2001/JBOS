package dev.jbos.tv.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dev.jbos.data.log.JbosLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the device has an internet connection, from the system's default network.
 *
 * Fails open: if the system can't tell, it reports online, so the "No internet" banner never
 * shows by mistake. "Validated" is not required, because some networks block the system's own
 * connectivity check while the provider still works.
 */
class NetworkMonitor(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val _online = MutableStateFlow(currentlyOnline())

    /** True while there is a connection with internet access. */
    val online: StateFlow<Boolean> = _online.asStateFlow()

    /** Set by tests: when not null, it replaces what the system reports. */
    private var forced: Boolean? = null

    init {
        try {
            manager?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    report(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
                }

                override fun onLost(network: Network) = report(false)
            })
        } catch (e: Exception) {
            // Some devices limit callbacks; stay "online" rather than guessing.
            JbosLog.w(TAG, "Couldn't watch the network", e)
        }
    }

    private fun report(isOnline: Boolean) {
        if (forced != null) return
        if (_online.value != isOnline) JbosLog.i(TAG, if (isOnline) "Internet connection is back" else "No internet connection")
        _online.value = isOnline
    }

    private fun currentlyOnline(): Boolean = try {
        val caps = manager?.let { it.getNetworkCapabilities(it.activeNetwork) }
        // No active network at all is "offline"; an unreadable state is "online".
        if (manager?.activeNetwork == null) false
        else caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ?: true
    } catch (e: Exception) {
        true
    }

    /** For tests: pretend to be online or offline; null goes back to what the system reports. */
    fun forceForTest(isOnline: Boolean?) {
        forced = isOnline
        _online.value = isOnline ?: currentlyOnline()
    }

    private companion object {
        const val TAG = "Network"
    }
}
