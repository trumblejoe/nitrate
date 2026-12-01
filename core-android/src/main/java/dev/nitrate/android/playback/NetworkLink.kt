package dev.nitrate.android.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import dev.nitrate.core.playback.NetworkFit
import java.io.File

/**
 * This device's link to the network, for the player's network check ([NetworkFit]): Wi-Fi's
 * receive rate (Android's own figure) or a wired port's speed (the kernel's, where Android lets an
 * app read it). Android's own "bandwidth" figure for wired networks is a fixed guess on many boxes,
 * so it's never used. Null when it can't be told (mobile data, or a wired speed that can't be read).
 */
object NetworkLink {
    /** A link of [mbps], [wired] or Wi-Fi. */
    data class Link(val wired: Boolean, val mbps: Int) {
        val usableBps: Long get() = NetworkFit.usable(mbps, wired)

        fun describe(): String = (if (wired) "wired" else "Wi-Fi") + " link $mbps Mbps (carries about ${usableBps / 1_000_000} Mbps)"
    }

    fun current(context: Context): Link? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(network) ?: return null
        when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> {
                val iface = cm.getLinkProperties(network)?.interfaceName ?: "eth0"
                File("/sys/class/net/$iface/speed").readText().trim().toIntOrNull()?.takeIf { it > 0 }?.let { Link(wired = true, mbps = it) }
            }
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                val mbps = if (Build.VERSION.SDK_INT >= 29) {
                    (caps.transportInfo as? WifiInfo)?.let { it.rxLinkSpeedMbps.takeIf { r -> r > 0 } ?: it.linkSpeed }
                } else {
                    @Suppress("DEPRECATION")
                    context.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo?.linkSpeed
                }
                mbps?.takeIf { it > 0 }?.let { Link(wired = false, mbps = it) }
            }
            else -> null
        }
    }.getOrNull()

    /** The active network, to keep a measured speed for it ([measured]) until it changes. */
    fun key(context: Context): String? = runCatching { context.getSystemService(ConnectivityManager::class.java)?.activeNetwork?.toString() }.getOrNull()

    /** Speeds measured to the server on each network this run (network key → bps). */
    val measured = java.util.concurrent.ConcurrentHashMap<String, Long>()
}
