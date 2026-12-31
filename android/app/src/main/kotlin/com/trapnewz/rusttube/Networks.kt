// Notices when the phone is on another network. What YouTube thought of the old one says
// nothing about the new one.

package com.trapnewz.rusttube

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities

/** The network the phone is on. */
class Connection {
    private var now: Pair<Long, Set<String>?>? = null

    /**
     * Android numbers its networks. A VPN can keep its number with another server, so its name and its addresses count,
     * too. Those of Wi-Fi don't: they change by themselves. The first network is not another one.
     */
    fun isAnother(number: Long, vpn: Set<String>?): Boolean {
        val before = now
        now = number to vpn
        return before != null && before != now
    }
}

object Networks : ConnectivityManager.NetworkCallback() {
    private val connection = Connection()
    private var isVpn = false

    fun open(context: Context) {
        // Some phones with Android 11 refuse this by mistake. The app works without it.
        runCatching { context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(this) }
    }

    /** Android always says this first, and then the addresses. */
    override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
        isVpn = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }

    override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) {
        val addresses = if (isVpn) link.linkAddresses.map { it.toString() }.toSet() + link.interfaceName.orEmpty() else null
        if (!connection.isAnother(network.networkHandle, addresses)) return
        YouTube.networkChanged()
        Playing.networkChanged()
    }
}
