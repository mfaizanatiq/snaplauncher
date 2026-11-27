package app.snaplauncher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What a device is, for the icon. */
enum class BtKind { Audio, Speaker, Input, Keyboard, Phone, Other }

class BtDev(
    val addr: String, val name: String, val kind: BtKind,
    val connected: Boolean, val pairing: Boolean, val raw: BluetoothDevice?,
)

private fun kindOf(d: BluetoothDevice, name: String): BtKind {
    val n = name.lowercase()
    val major = d.bluetoothClass?.majorDeviceClass
    return when {
        Regex("echo|speaker|soundbar|homepod|boom|sonos").containsMatchIn(n) -> BtKind.Speaker
        Regex("keyboard|mouse").containsMatchIn(n) -> BtKind.Keyboard
        major == BluetoothClass.Device.Major.AUDIO_VIDEO || Regex("airpods|buds|headphone|headset|wh-|wf-|beats").containsMatchIn(n) -> BtKind.Audio
        major == BluetoothClass.Device.Major.PERIPHERAL || Regex("controller|remote|gamepad|joy-con").containsMatchIn(n) -> BtKind.Input
        major == BluetoothClass.Device.Major.PHONE || Regex("iphone|pixel|galaxy|phone").containsMatchIn(n) -> BtKind.Phone
        else -> BtKind.Other
    }
}

/**
 * Pairing, unpairing, scanning and connecting, with state the UI can read. Everything the public API can do is
 * used directly; unpair and per-profile connect/disconnect only exist as hidden methods, so those go through
 * reflection and fail soft (the note explains what to do instead).
 */
@SuppressLint("MissingPermission")
class BtController(private val ctx: Context) {
    private val adapter: BluetoothAdapter? = ctx.getSystemService(BluetoothManager::class.java)?.adapter
    val available get() = adapter != null || BuildConfig.DEMO
    var on by mutableStateOf(adapter?.isEnabled == true || BuildConfig.DEMO)
    var scanning by mutableStateOf(false)
    var note by mutableStateOf<String?>(null)
    /** Something went wrong and the user should be told (shown as an alert). */
    var problem by mutableStateOf<String?>(null)
    private var pairingAddr: String? = null
    val paired = mutableStateListOf<BtDev>()
    val nearby = mutableStateListOf<BtDev>()
    private var started = false
    private val proxies = HashMap<Int, BluetoothProfile>()

    /** Permissions needed to scan and to see/modify devices on this Android version. */
    fun neededPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.BLUETOOTH_SCAN)
        else arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasPermissions() = BuildConfig.DEMO || neededPermissions().all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            when (i?.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                    if (d.bondState == BluetoothDevice.BOND_BONDED || nearby.any { it.addr == d.address }) return
                    val name = d.name ?: i.getStringExtra(BluetoothDevice.EXTRA_NAME)
                    if (name.isNullOrBlank()) return                    // nameless beacons are just noise
                    nearby.add(wrap(d, name))
                }
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> scanning = true
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> scanning = false
                BluetoothAdapter.ACTION_STATE_CHANGED -> { on = adapter?.isEnabled == true; refresh() }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                    val st = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                    if (d != null && st == BluetoothDevice.BOND_BONDED) { pairingAddr = null; nearby.removeAll { it.addr == d.address }; note = "Paired with ${d.name ?: d.address}" }
                    if (d != null && st == BluetoothDevice.BOND_NONE && d.address == pairingAddr) {
                        pairingAddr = null
                        problem = "Could not pair with ${d.name ?: d.address}. Check that it is in pairing mode, then try again."
                    }
                    refresh()
                }
                else -> refresh()                                   // ACL / profile connection changes
            }
        }
    }

    private fun wrap(d: BluetoothDevice, name: String = d.name ?: d.address) =
        BtDev(d.address, name, kindOf(d, name), connected(d), d.bondState == BluetoothDevice.BOND_BONDING, d)

    private fun connected(d: BluetoothDevice) = runCatching {
        BluetoothDevice::class.java.getMethod("isConnected").invoke(d) as Boolean
    }.getOrDefault(false)

    private fun demoPaired() = listOf(
        BtDev("d1", "Living Room Remote", BtKind.Input, true, false, null),
        BtDev("d2", "Studio Headphones", BtKind.Audio, false, false, null),
        BtDev("d3", "Wireless Controller", BtKind.Input, false, false, null),
        BtDev("d4", "Kitchen Speaker", BtKind.Speaker, false, false, null),
        BtDev("d5", "Travel Earbuds", BtKind.Audio, false, false, null),
    )

    fun refresh() {
        if (BuildConfig.DEMO) { on = true; paired.clear(); paired.addAll(demoPaired()); return }
        on = adapter?.isEnabled == true
        val list = if (on) runCatching { adapter!!.bondedDevices.map { wrap(it) } }.getOrDefault(emptyList()) else emptyList()
        paired.clear(); paired.addAll(list.sortedWith(compareByDescending<BtDev> { it.connected }.thenBy { it.name.lowercase() }))
        // Keep the nearby list honest as things get paired.
        nearby.replaceAll { n -> n.raw?.let { wrap(it, n.name) } ?: n }
    }

    fun start() {
        if (BuildConfig.DEMO) { refresh(); return }
        if (started || adapter == null) return
        started = true
        ctx.registerReceiver(receiver, IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND); addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED); addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED); addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED")
            addAction("android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED")
            addAction("android.bluetooth.input.profile.action.CONNECTION_STATE_CHANGED")
        })
        // Profile proxies are how a device is connected or disconnected without unpairing it.
        for (p in intArrayOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET, 4 /* HID_HOST, hidden constant */)) {
            runCatching {
                adapter?.getProfileProxy(ctx, object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) { proxies[profile] = proxy; refresh() }
                    override fun onServiceDisconnected(profile: Int) { proxies.remove(profile) }
                }, p)
            }
        }
        refresh()
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { if (adapter?.isDiscovering == true) adapter.cancelDiscovery() }
        runCatching { ctx.unregisterReceiver(receiver) }
        proxies.forEach { (p, proxy) -> runCatching { adapter?.closeProfileProxy(p, proxy) } }
        proxies.clear(); scanning = false
    }

    fun toggle() {
        val a = adapter ?: return
        note = null
        runCatching { if (a.isEnabled) a.disable() else a.enable() }.onFailure { note = "Turn Bluetooth on or off in Settings" }
    }

    fun scan() {
        if (BuildConfig.DEMO) {
            nearby.clear()
            nearby.add(BtDev("n1", "Living Room Soundbar", BtKind.Speaker, false, false, null))
            nearby.add(BtDev("n2", "Game Pad", BtKind.Input, false, false, null))
            return
        }
        val a = adapter ?: return
        note = null
        if (!on) { note = "Turn Bluetooth on first"; return }
        if (a.isDiscovering) { a.cancelDiscovery(); scanning = false; return }
        nearby.clear()
        if (!a.startDiscovery()) note = "Could not start scanning"
    }

    fun pair(d: BtDev) {
        note = "Pairing with ${d.name}. Confirm on screen if asked."
        runCatching { adapter?.cancelDiscovery() }
        pairingAddr = d.addr
        if (d.raw?.createBond() == false) { pairingAddr = null; problem = "Could not start pairing with ${d.name}." }
    }

    fun unpair(d: BtDev) {
        val ok = d.raw?.let { raw -> runCatching { BluetoothDevice::class.java.getMethod("removeBond").invoke(raw) as Boolean }.getOrDefault(false) } ?: false
        if (ok) note = "Removed ${d.name}" else problem = "Android would not remove ${d.name}. Remove it in All Settings > Remotes & accessories."

        refresh()
    }

    private fun call(method: String, d: BluetoothDevice): Boolean {
        var any = false
        for (proxy in proxies.values) {
            val r = runCatching { proxy.javaClass.getMethod(method, BluetoothDevice::class.java).invoke(proxy, d) as? Boolean }.getOrNull()
            if (r == true) any = true
        }
        return any
    }

    fun connect(d: BtDev) {
        if (d.raw?.let { call("connect", it) } == true) note = "Connecting to ${d.name}" else problem = "Could not connect to ${d.name}. Make sure it is on and nearby."

    }

    fun disconnect(d: BtDev) {
        if (d.raw?.let { call("disconnect", it) } == true) note = "Disconnected ${d.name}" else problem = "Could not disconnect ${d.name}."

    }

    /** Headphones or speakers currently connected: where sound goes instead of the TV. */
    fun audioOut() = paired.firstOrNull { it.connected && (it.kind == BtKind.Audio || it.kind == BtKind.Speaker) }

    /** Send sound to [d] (or back to the TV when null) by connecting it and disconnecting the other audio devices. */
    fun routeAudio(d: BtDev?) {
        paired.filter { it.connected && (it.kind == BtKind.Audio || it.kind == BtKind.Speaker) && it.addr != d?.addr }
            .forEach { x -> x.raw?.let { call("disconnect", it) } }
        if (d != null && !d.connected) connect(d) else note = if (d == null) "Sound is back on the TV" else "Sound is on ${d.name}"
    }
}

/** Media volume for the TV or whatever audio device is active. */
class AudioCtl(private val ctx: Context) {
    private val am = ctx.getSystemService(AudioManager::class.java)
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    var volume by mutableIntStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC))
    var muted by mutableStateOf(am.isStreamMute(AudioManager.STREAM_MUSIC))
    private var started = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = read()
    }

    fun read() {
        volume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        muted = am.isStreamMute(AudioManager.STREAM_MUSIC)
    }

    fun start() {
        if (started) return; started = true
        ctx.registerReceiver(receiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION").apply { addAction("android.media.STREAM_MUTE_CHANGED_ACTION") })
        read()
    }

    fun stop() { if (started) { started = false; runCatching { ctx.unregisterReceiver(receiver) } } }

    fun set(v: Int) {
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, v.coerceIn(0, max), 0) }
        read()
    }

    /** True if the volume actually moved (over HDMI Android often refuses and the TV or soundbar owns the level). */
    fun step(d: Int): Boolean { val before = volume; set(volume + d); return volume != before }

    fun toggleMute() {
        runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0) }
        read()
    }
}
