package app.snaplauncher

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class WifiNet(val ssid: String, val secured: Boolean, val level: Int)

/**
 * Read-only Wi-Fi: what you are connected to and what is around. Android stopped letting apps join networks or switch
 * Wi-Fi on (API 29+), so joining is handed to the system Wi-Fi settings.
 */
@SuppressLint("MissingPermission")
class WifiCtl(private val ctx: Context) {
    private val wm = ctx.applicationContext.getSystemService(WifiManager::class.java)
    private val cm = ctx.getSystemService(ConnectivityManager::class.java)
    val available get() = wm != null || BuildConfig.DEMO
    var enabled by mutableStateOf(wm?.isWifiEnabled == true)
    var connected by mutableStateOf(false)
    var ssid by mutableStateOf<String?>(null)
    var level by mutableIntStateOf(0)
    var ethernet by mutableStateOf(false)
    var scanning by mutableStateOf(false)
    val nets = mutableStateListOf<WifiNet>()
    private var started = false

    fun neededPermissions() = arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
    fun hasPermissions() = BuildConfig.DEMO || neededPermissions().all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action == WifiManager.SCAN_RESULTS_AVAILABLE_ACTION) { readScan(); scanning = false }
            readCurrent()
        }
    }

    @Suppress("DEPRECATION")
    fun readCurrent() {
        if (BuildConfig.DEMO) { enabled = true; connected = true; ssid = "Living Room"; level = 3; return }
        val w = wm ?: return
        enabled = w.isWifiEnabled
        val info = runCatching { w.connectionInfo }.getOrNull()
        connected = enabled && info != null && info.networkId != -1
        val s = info?.ssid?.trim('"')
        ssid = if (connected && !s.isNullOrBlank() && s != "<unknown ssid>") s else null
        level = if (connected) WifiManager.calculateSignalLevel(info!!.rssi, 4) else 0
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        ethernet = caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
    }

    @Suppress("DEPRECATION")
    private fun readScan() {
        if (BuildConfig.DEMO) {
            nets.clear(); nets.addAll(listOf(WifiNet("Living Room", true, 3), WifiNet("Guest", false, 2), WifiNet("Study 5G", true, 2), WifiNet("Cafe Free WiFi", false, 1)))
            return
        }
        val w = wm ?: return
        if (!hasPermissions()) return
        val best = HashMap<String, WifiNet>()
        for (r in runCatching { w.scanResults }.getOrDefault(emptyList())) {
            val name = r.SSID?.trim() ?: continue
            if (name.isEmpty()) continue
            val n = WifiNet(name, Regex("WEP|PSK|EAP|SAE").containsMatchIn(r.capabilities ?: ""), WifiManager.calculateSignalLevel(r.level, 4))
            if ((best[name]?.level ?: -1) < n.level) best[name] = n
        }
        nets.clear(); nets.addAll(best.values.sortedByDescending { it.level })
    }

    /** One line for the settings home. */
    fun summary(): String = when {
        connected -> ssid ?: "Connected"
        ethernet -> "Ethernet"
        !enabled -> "Off"
        else -> "Not connected"
    }

    fun start() {
        if (BuildConfig.DEMO) { readCurrent(); readScan(); return }
        if (started || wm == null) return
        started = true
        ctx.registerReceiver(receiver, IntentFilter().apply {
            addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION); addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION); addAction(WifiManager.RSSI_CHANGED_ACTION)
        })
        readCurrent(); readScan()
    }

    fun stop() { if (started) { started = false; runCatching { ctx.unregisterReceiver(receiver) }; scanning = false } }

    @Suppress("DEPRECATION")
    fun scan() {
        scanning = true
        val ok = runCatching { wm?.startScan() }.getOrDefault(false) == true
        if (!ok) { readScan(); scanning = false }          // throttled by Android: show what we already know
    }
}
