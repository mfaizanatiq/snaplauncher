package app.snaplauncher

import android.view.KeyEvent as AKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private fun iconFor(k: BtKind): ImageVector = when (k) {
    BtKind.Audio -> Lucide.Headphones
    BtKind.Speaker -> Lucide.Speaker
    BtKind.Input -> Lucide.Gamepad2
    BtKind.Keyboard -> Lucide.Keyboard
    BtKind.Phone -> Lucide.Smartphone
    BtKind.Other -> Lucide.Bluetooth
}

/** One row of the modal: a full pill that turns white when focused. */
@Composable
private fun DeviceRow(
    icon: ImageVector, title: String, sub: String?, w: Dp, modifier: Modifier = Modifier, keys: Modifier = Modifier,
    trailing: (@Composable (Boolean) -> Unit)? = null, onClick: () -> Unit,
) {
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) 1.02f else 1f, Snap, label = "devrow")
    Row(modifier.fillMaxWidth().graphicsLayer { scaleX = sc; scaleY = sc }
        .clip(RoundedCornerShape(50))
        .background(if (f) Color.White else Color.Transparent)
        .onFocusChanged { f = it.isFocused }
        .then(keys).okClick(onClick)
        .padding(horizontal = w.u(Ds.S4), vertical = w.u(Ds.S3)),
        verticalAlignment = Alignment.CenterVertically) {
        LIcon(icon, if (f) Color.Black else Color.White, w.u(0.0155f))
        Spacer(Modifier.width(w.u(Ds.S4)))
        Column(Modifier.weight(1f)) {
            BasicText(title, style = TextStyle(color = if (f) Color.Black else Color.White, fontSize = w.ty(Ds.Body), fontWeight = FontWeight.Medium),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) BasicText(sub, style = TextStyle(color = if (f) Color.Black.copy(alpha = 0.6f) else Ds.TextMuted, fontSize = w.ty(Ds.Caption)),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke(f)
    }
}

@Composable
private fun SectionLabel(text: String, w: Dp) =
    BasicText(text.uppercase(), Modifier.padding(start = w.u(Ds.S4), top = w.u(Ds.S4), bottom = w.u(Ds.S1)), style = TextStyle(
        color = Ds.TextFaint, fontSize = w.ty(Ds.Caption), fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp), maxLines = 1)

private fun category(d: BtDev) = when (d.kind) {
    BtKind.Audio -> "Headphones"; BtKind.Speaker -> "Speakers"; BtKind.Input, BtKind.Keyboard -> "Controllers"
    BtKind.Phone -> "Phones"; BtKind.Other -> "Other"
}
private val categoryOrder = listOf("Headphones", "Speakers", "Controllers", "Phones", "Other")

/** A filter chip: solid white when selected, glass otherwise, lifted when focused. */
@Composable
private fun FilterPill(label: String, count: Int, selected: Boolean, w: Dp, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) 1.06f else 1f, Snap, label = "fpill")
    val light = selected || f
    Row(Modifier.graphicsLayer { scaleX = sc; scaleY = sc }.clip(RoundedCornerShape(50))
        .background(if (selected) Color.White else if (f) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.12f))
        .onFocusChanged { f = it.isFocused }.okClick(onClick)
        .padding(horizontal = w.u(Ds.S4), vertical = w.u(Ds.S2)), verticalAlignment = Alignment.CenterVertically) {
        BasicText(label, style = TextStyle(color = if (light) Color.Black else Color.White, fontSize = w.ty(Ds.Footnote), fontWeight = FontWeight.SemiBold), maxLines = 1)
        if (count > 0) {
            Spacer(Modifier.width(w.u(Ds.S2)))
            BasicText("$count", style = TextStyle(color = if (light) Color.Black.copy(alpha = 0.5f) else Ds.TextMuted, fontSize = w.ty(Ds.Footnote), fontWeight = FontWeight.Medium))
        }
    }
}

/**
 * Bluetooth and sound in one glass card under the top-right buttons: volume, where sound plays, pair / unpair /
 * connect devices and scan for new ones.
 */
@Composable
internal fun DevicesModal(w: Dp, h: Dp, bt: BtController, audio: AudioCtl, firstReq: FocusRequester, permTick: Int, askPerm: () -> Unit) {
    DisposableEffect(Unit) { bt.start(); audio.start(); onDispose { bt.stop(); audio.stop() } }
    val hasPerm = remember(permTick) { bt.hasPermissions() }
    var sheet by remember { mutableStateOf<BtDev?>(null) }
    var outputSheet by remember { mutableStateOf(false) }
    val sheetFirst = remember { FocusRequester() }
    val rowReq = remember { HashMap<String, FocusRequester>() }
    fun reqFor(k: String) = rowReq.getOrPut(k) { FocusRequester() }
    var lastKey by remember { mutableStateOf("volume") }
    var filter by remember { mutableStateOf("All") }
    val anyConnected = bt.paired.any { it.connected }
    val filters = buildList { add("All"); if (anyConnected) add("Connected"); addAll(categoryOrder.filter { c -> bt.paired.any { category(it) == c } }) }
    if (filter !in filters) filter = "All"
    val shown = bt.paired.filter { filter == "All" || (filter == "Connected" && it.connected) || category(it) == filter }
        .sortedWith(compareByDescending<BtDev> { it.connected }.thenBy { categoryOrder.indexOf(category(it)) }.thenBy { it.name.lowercase() })
    val sheetOpen = sheet != null || outputSheet
    BackHandler(enabled = sheetOpen) { sheet = null; outputSheet = false }
    LaunchedEffect(sheetOpen) {
        if (sheetOpen) { delay(80); repeat(8) { if (runCatching { sheetFirst.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; delay(50) } }
        else { delay(80); runCatching { reqFor(lastKey).requestFocus() } }
    }

    Box(Modifier.fillMaxSize().background(Ds.Scrim)) {
        val shape = RoundedCornerShape(w.u(Ds.RCard))
        Column(Modifier.align(Alignment.TopEnd).padding(top = h * 0.13f, end = w * 0.05f).width(w * 0.36f)
            .clip(shape).background(Ds.Surface).border(w * 0.0005f, Ds.Hairline, shape).padding(w.u(Ds.S3))) {
            BasicText("SETTINGS  ›  BLUETOOTH & SOUND", Modifier.padding(start = w.u(Ds.S4), top = w.u(Ds.S2), bottom = w.u(Ds.S1)), style = TextStyle(
                color = Color.White.copy(alpha = 0.5f), fontSize = w.ty(Ds.Caption), fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp))
            LazyColumn(Modifier.heightIn(max = h * 0.66f), verticalArrangement = Arrangement.spacedBy(w.u(Ds.S1))) {
                item {
                    SectionLabel("Sound", w)
                }
                item {
                    val out = bt.audioOut()
                    // Volume: Left / Right change it, OK mutes.
                    DeviceRow(
                        if (audio.muted || audio.volume == 0) Lucide.VolumeX else if (audio.volume * 2 < audio.max) Lucide.Volume1 else Lucide.Volume2,
                        "Volume", if (audio.muted) "Muted. Press OK to unmute" else "Left and Right to change, OK to mute", w,
                        modifier = Modifier.focusRequester(firstReq).onFocusChanged { if (it.isFocused) lastKey = "volume" },
                        keys = Modifier.onPreviewKeyEvent { e ->
                            val k = e.nativeKeyEvent.keyCode
                            if (k == AKeyEvent.KEYCODE_DPAD_LEFT || k == AKeyEvent.KEYCODE_DPAD_RIGHT) {
                                if (e.type == KeyEventType.KeyDown) {
                                    val dir = if (k == AKeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                                    val canMove = (dir < 0 && audio.volume > 0) || (dir > 0 && audio.volume < audio.max)
                                    if (canMove && !audio.step(dir) && bt.audioOut() == null)
                                        bt.note = "Over HDMI your TV or soundbar sets the volume. Use its remote, or set up IR control in Settings > Device preferences > Display & sound > Volume control."
                                }
                                true
                            } else false
                        },
                        trailing = { f ->
                            val track = if (f) Color.Black.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.2f)
                            Box(Modifier.width(w.u(0.085f)).height(w.u(0.0045f)).clip(CircleShape).background(track)) {
                                Box(Modifier.fillMaxSize().padding(end = w.u(0.085f) * (1f - (if (audio.muted) 0 else audio.volume).toFloat() / audio.max))
                                    .clip(CircleShape).background(if (f) Color.Black else Color.White))
                            }
                            Spacer(Modifier.width(w.u(Ds.S3)))
                            BasicText("${if (audio.muted) 0 else audio.volume}", style = TextStyle(color = if (f) Color.Black else Color.White,
                                fontSize = w.ty(Ds.Body), fontWeight = FontWeight.SemiBold))
                        },
                        onClick = { audio.toggleMute() })
                    Spacer(Modifier.height(w.u(Ds.S1)))
                    DeviceRow(if (out != null) iconFor(out.kind) else Lucide.Tv, "Sound output", out?.name ?: "TV (HDMI)", w,
                        modifier = Modifier.focusRequester(reqFor("output")).onFocusChanged { if (it.isFocused) lastKey = "output" },
                        onClick = { outputSheet = true })
                }
                item { SectionLabel("Bluetooth", w) }
                item {
                    DeviceRow(if (bt.on) Lucide.BluetoothConnected else Lucide.Bluetooth, "Bluetooth", if (bt.on) "On" else "Off. Press OK to turn on", w,
                        modifier = Modifier.focusRequester(reqFor("toggle")).onFocusChanged { if (it.isFocused) lastKey = "toggle" },
                        onClick = { bt.toggle() })
                }
                if (bt.on) {
                    item { SectionLabel("My devices", w) }
                    if (bt.paired.size > 1) item {
                        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(w.u(Ds.S2)),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = w.u(Ds.S3), vertical = w.u(Ds.S2))) {
                            items(filters, key = { it }) { fl ->
                                val n = when (fl) { "All" -> bt.paired.size; "Connected" -> bt.paired.count { it.connected }; else -> bt.paired.count { category(it) == fl } }
                                FilterPill(fl, n, fl == filter, w) { filter = fl }
                            }
                        }
                    }
                    if (bt.paired.isEmpty()) item {
                        BasicText("Nothing paired yet", Modifier.padding(start = w.u(Ds.S4), bottom = w.u(Ds.S2)),
                            style = TextStyle(color = Ds.TextMuted, fontSize = w.ty(Ds.Footnote)))
                    }
                    items(shown, key = { "p" + it.addr }) { d ->
                        DeviceRow(iconFor(d.kind), d.name, if (d.pairing) "Pairing…" else if (d.connected) "Connected" else "Paired", w,
                            modifier = Modifier.focusRequester(reqFor(d.addr)).onFocusChanged { if (it.isFocused) lastKey = d.addr },
                            trailing = if (d.connected) { f -> LIcon(Lucide.Check, if (f) Color.Black else Color.White, w.u(0.0125f)) } else null,
                            onClick = { sheet = d })
                    }
                    item { SectionLabel("Nearby", w) }
                    item {
                        DeviceRow(if (bt.scanning) Lucide.BluetoothSearching else Lucide.RefreshCw,
                            if (bt.scanning) "Scanning…" else "Scan for new devices",
                            if (!hasPerm) "Allow nearby device access first" else if (bt.scanning) "Put your device in pairing mode. OK to stop" else "Put your device in pairing mode first", w,
                            modifier = Modifier.focusRequester(reqFor("scan")).onFocusChanged { if (it.isFocused) lastKey = "scan" },
                            onClick = { if (hasPerm) bt.scan() else askPerm() })
                    }
                    items(bt.nearby, key = { "n" + it.addr }) { d ->
                        DeviceRow(iconFor(d.kind), d.name, if (d.pairing) "Pairing…" else "Press OK to pair", w,
                            modifier = Modifier.focusRequester(reqFor(d.addr)).onFocusChanged { if (it.isFocused) lastKey = d.addr },
                            onClick = { bt.pair(d) })
                    }
                }
                bt.note?.let { n -> item {
                    BasicText(n, Modifier.padding(horizontal = w.u(Ds.S4), vertical = w.u(Ds.S3)), style = TextStyle(color = Ds.TextMuted, fontSize = w.ty(Ds.Footnote)))
                } }
            }
        }

        sheet?.let { d ->
            Panel(d.name, buildList {
                if (d.connected) add(PanelItem("Disconnect", Lucide.Unlink) { bt.disconnect(d); sheet = null })
                else add(PanelItem("Connect", Lucide.Bluetooth) { bt.connect(d); sheet = null })
                add(PanelItem("Unpair", Lucide.Trash2) { bt.unpair(d); sheet = null })
                add(PanelItem("Cancel", Lucide.X) { sheet = null })
            }, Alignment.Center, w, h, sheetFirst, panelWidth = 0.26f)
        }
        if (outputSheet) {
            val audioDevs = bt.paired.filter { it.kind == BtKind.Audio || it.kind == BtKind.Speaker }
            val cur = bt.audioOut()
            Panel("Play sound on", buildList {
                add(PanelItem("TV (HDMI)" + if (cur == null) "   ✓" else "", Lucide.Tv) { bt.routeAudio(null); outputSheet = false })
                audioDevs.forEach { d ->
                    add(PanelItem(d.name + if (d.addr == cur?.addr) "   ✓" else "", iconFor(d.kind)) { bt.routeAudio(d); outputSheet = false })
                }
                add(PanelItem("Cancel", Lucide.X) { outputSheet = false })
            }, Alignment.Center, w, h, sheetFirst, panelWidth = 0.3f)
        }
    }
}
