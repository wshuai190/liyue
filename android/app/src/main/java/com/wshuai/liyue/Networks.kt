package com.wshuai.liyue

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import java.net.Inet6Address
import java.security.MessageDigest

/**
 * Tells [SecondSource] when the phone uses another network. YouTube refuses networks, not phones: what one of
 * them was told says nothing about the next one.
 */
internal object Networks {
    fun watch(ctx: Context) {
        val manager = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                // The system tells what a network can do first and then its addresses.
                private var mobile = false
                /** The network whose addresses are still to come; the first one after the start is no change. */
                private var fresh = false
                private var first = true
                override fun onAvailable(network: Network) { fresh = !first; first = false }
                override fun onCapabilitiesChanged(network: Network, can: NetworkCapabilities) {
                    mobile = can.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                }
                override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) {
                    SecondSource.moved(name(link, mobile))
                    if (fresh) { fresh = false; SecondSource.reconnected() }
                }
            })
        }.onFailure { android.util.Log.w("Liyue", "Cannot follow the network", it) }
    }

    /**
     * Recognises a network on this phone and means nothing anywhere else. A mobile network gives out a new
     * address with each connection and is a new one then; Wi-Fi is known by its router.
     */
    private fun name(link: LinkProperties, mobile: Boolean): String {
        val own = link.linkAddresses.map { it.address }.filterNot { it.isLinkLocalAddress || it.isLoopbackAddress }
        // Of an IPv6 address only the first half belongs to the connection.
        val ours = own.firstOrNull { it is Inet6Address }?.address?.take(8) ?: own.firstOrNull()?.address?.toList().orEmpty()
        val router = link.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway?.hostAddress }.sorted()
        val text = if (mobile) "mobile $ours" else "$router ${link.domains} ${if (Build.VERSION.SDK_INT >= 30) link.dhcpServerAddress?.hostAddress else ""}"
        return short(text)
    }

    private fun short(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
}
