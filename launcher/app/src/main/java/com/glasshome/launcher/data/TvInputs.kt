package com.glasshome.launcher.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager

/** A TV source: HDMI, AV or the antenna/cable tuner. */
class TvInputItem(val id: String, val label: String, val type: Int) {
    val isTuner: Boolean get() = type == TvInputInfo.TYPE_TUNER
}

object TvInputs {

    /** Hardware inputs only (HDMI 1, HDMI 2, AV, TV), in the order the reference shows them. */
    fun load(context: Context): List<TvInputItem> {
        val manager = context.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return emptyList()
        return runCatching {
            manager.tvInputList
                .filter { info ->
                    // Apps such as VLC register "preview" inputs that look like tuners: keep only
                    // the TV's own hardware sources and its built-in tuner.
                    val builtIn = (info.serviceInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    !info.isHidden(context) &&
                        (info.isPassthroughInput || (info.type == TvInputInfo.TYPE_TUNER && builtIn))
                }
                .map { TvInputItem(it.id, labelFor(it, context), it.type) }
                .sortedWith(compareBy<TvInputItem>({ orderOf(it.type) }, { it.label }))
        }.getOrDefault(emptyList())
    }

    private fun labelFor(info: TvInputInfo, context: Context): String {
        val raw = runCatching { info.loadLabel(context).toString().trim() }.getOrDefault("")
        val hdmi = Regex("^HDMI\\s*(\\d+)", RegexOption.IGNORE_CASE).find(raw)
        return when {
            hdmi != null -> "HDMI ${hdmi.groupValues[1]}"
            raw.isNotEmpty() && info.type != TvInputInfo.TYPE_TUNER -> raw
            info.type == TvInputInfo.TYPE_TUNER -> "TV"
            info.type == TvInputInfo.TYPE_COMPOSITE -> "AV"
            info.type == TvInputInfo.TYPE_COMPONENT -> "Component"
            info.type == TvInputInfo.TYPE_VGA -> "VGA"
            else -> raw.ifEmpty { "Input" }
        }
    }

    private fun orderOf(type: Int) = when (type) {
        TvInputInfo.TYPE_HDMI -> 0
        TvInputInfo.TYPE_TUNER -> 2
        else -> 1
    }
}

/**
 * The Wi-Fi network's name when connected over Wi-Fi (else "Wi-Fi"), "Ethernet" or "Offline",
 * for the network pill and the Settings sheet.
 */
fun networkLabel(context: Context): String = runCatching {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return "Network"
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "Offline"
    when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> wifiName(context) ?: "Wi-Fi"
        else -> "Online"
    }
}.getOrDefault("Network")

/**
 * The connected Wi-Fi network's name. Android only reveals it to apps with location access
 * while location is on (tv install grants that); otherwise this returns null.
 */
@Suppress("DEPRECATION")
private fun wifiName(context: Context): String? {
    val wifi = context.applicationContext.getSystemService(WifiManager::class.java) ?: return null
    val ssid = wifi.connectionInfo?.ssid?.removeSurrounding("\"")?.trim() ?: return null
    return ssid.takeIf { it.isNotEmpty() && it != "<unknown ssid>" && it != "0x" }
}
