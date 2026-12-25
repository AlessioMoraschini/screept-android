package com.amdesigndevelopment.screept

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet6Address

enum class Transport { NONE, LAN, MOBILE, VPN }

/** Tells when the phone goes out from another place: another network, or the same one with other addresses */
class NetworkWatch(context: Context, private val changed: () -> Unit) : ConnectivityManager.NetworkCallback() {

    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private var registered = false
    /** Where we were last time: network and addresses. Null until the first answer, which is not a change */
    private var place: String? = null

    val transport: Transport
        get() {
            val c = manager.getNetworkCapabilities(manager.activeNetwork) ?: return Transport.NONE
            return when {
                c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> Transport.VPN
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Transport.LAN
                else -> Transport.MOBILE
            }
        }

    @Synchronized fun start() {
        if (!registered) {
            place = null
            manager.registerDefaultNetworkCallback(this)
            registered = true
        }
    }

    @Synchronized fun stop() {
        if (registered) manager.unregisterNetworkCallback(this)
        registered = false
    }

    // Always called after a network becomes the default one, and when its addresses change. The temporary IPv6 addresses
    // rotate by themselves while the old ones still work: only the network they belong to counts
    override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
        val addresses = properties.linkAddresses.map { it.address }.filterNot { it.isLinkLocalAddress }
            .map { a -> if (a is Inet6Address) a.address.take(8).joinToString() else a.hostAddress }.toSortedSet()
        if (addresses.isEmpty()) return
        val now = "$network $addresses"
        val before = place
        place = now
        if (before != null && before != now) changed()
    }

    override fun onLost(network: Network) {
        place = "none" // what comes next is a change, even if it is the same network again
    }
}
