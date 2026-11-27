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
import androidx.compose.foundation.layout.size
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

/** One row of the card: a full pill that turns white when focused. Title on the left, one quiet detail on the right. */
@Composable
private fun DeviceRow(
    icon: ImageVector, title: String, w: Dp, modifier: Modifier = Modifier, keys: Modifier = Modifier,
    detail: String? = null, trailing: (@Composable (Boolean) -> Unit)? = null, onClick: () -> Unit,
) {
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) 1.02f else 1f, Snap, label = "devrow")
    Row(modifier.fillMaxWidth().graphicsLayer { scaleX = sc; scaleY = sc }
        .clip(RoundedCornerShape(50))
        .background(if (f) Color.White else Color.Transparent)
        .onFocusChanged { f = it.isFocused }
        .then(keys).okClick(onClick)
        .padding(horizontal = w.u(Ds.S5), vertical = w.u(Ds.S4)),
        verticalAlignment = Alignment.CenterVertically) {
        LIcon(icon, if (f) Color.Black else Color.White, w.u(0.0185f))
        Spacer(Modifier.width(w.u(Ds.S4)))
        BasicText(title, Modifier.weight(1f), style = TextStyle(color = if (f) Color.Black else Color.White, fontSize = w.ty(Ds.Body), fontWeight = FontWeight.Medium),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail != null) BasicText(detail, Modifier.padding(start = w.u(Ds.S4)), style = TextStyle(
            color = if (f) Color.Black.copy(alpha = 0.55f) else Ds.TextMuted, fontSize = w.ty(Ds.Footnote)), maxLines = 1)
        trailing?.invoke(f)
    }
}

/** An iOS-style switch. Green when on; the whole control lifts when focused. */
@Composable
private fun BtSwitch(on: Boolean, w: Dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) 1.1f else 1f, Snap, label = "sw")
    val pos by animateFloatAsState(if (on) 1f else 0f, Snap, label = "swpos")
    val tw = w.u(0.04f); val th = w.u(0.0235f); val pad = w.u(0.0024f); val knob = th - pad * 2
    Box(modifier.graphicsLayer { scaleX = sc; scaleY = sc }.width(tw).height(th).clip(CircleShape)
        .background(if (on) Color(0xFF30D158) else Color.White.copy(alpha = 0.22f))
        .then(if (f) Modifier.border(w.u(0.0016f), Color.White, CircleShape) else Modifier)
        .onFocusChanged { f = it.isFocused }.okClick(onClick)) {
        Box(Modifier.padding(start = pad + (tw - knob - pad * 2) * pos, top = pad).size(knob).clip(CircleShape).background(Color.White))
    }
}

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
    var confirm by remember { mutableStateOf<BtDev?>(null) }        // unpair is destructive, so it asks first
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
    val sheetOpen = sheet != null || outputSheet || confirm != null
    BackHandler(enabled = sheetOpen) { sheet = null; outputSheet = false; confirm = null }
    LaunchedEffect(sheetOpen) {
        if (sheetOpen) { delay(80); repeat(8) { if (runCatching { sheetFirst.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; delay(50) } }
        else { delay(80); runCatching { reqFor(lastKey).requestFocus() } }
    }

    Box(Modifier.fillMaxSize().background(Ds.Scrim)) {
        val shape = RoundedCornerShape(w.u(Ds.RCard))
        Column(Modifier.align(Alignment.TopEnd).padding(top = h * 0.13f, end = w * 0.05f).width(w * 0.40f)
            .clip(shape).background(Ds.Surface).border(w * 0.0005f, Ds.Hairline, shape).padding(w.u(Ds.S4))) {
            Row(Modifier.fillMaxWidth().padding(start = w.u(Ds.S5), end = w.u(Ds.S4), top = w.u(Ds.S3), bottom = w.u(Ds.S3)),
                verticalAlignment = Alignment.CenterVertically) {
                BasicText("Bluetooth", Modifier.weight(1f), style = TextStyle(color = Color.White, fontSize = w.ty(Ds.Title), fontWeight = FontWeight.Bold))
                BtSwitch(bt.on, w, Modifier.focusRequester(reqFor("toggle")).onFocusChanged { if (it.isFocused) lastKey = "toggle" }) { bt.toggle() }
            }
            LazyColumn(Modifier.heightIn(max = h * 0.64f), verticalArrangement = Arrangement.spacedBy(w.u(Ds.S1))) {
                item {
                    // Volume: Left / Right change it, OK mutes.
                    DeviceRow(
                        if (audio.muted || audio.volume == 0) Lucide.VolumeX else if (audio.volume * 2 < audio.max) Lucide.Volume1 else Lucide.Volume2,
                        "Volume", w,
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
                            val level = (if (audio.muted) 0 else audio.volume).toFloat() / audio.max
                            val barW = w.u(0.11f)
                            Box(Modifier.width(barW).height(w.u(0.006f)).clip(CircleShape).background(if (f) Color.Black.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.2f))) {
                                Box(Modifier.fillMaxSize().padding(end = barW * (1f - level)).clip(CircleShape).background(if (f) Color.Black else Color.White))
                            }
                        },
                        onClick = { audio.toggleMute() })
                }
                item {
                    val out = bt.audioOut()
                    DeviceRow(if (out != null) iconFor(out.kind) else Lucide.Tv, "Output", w,
                        modifier = Modifier.focusRequester(reqFor("output")).onFocusChanged { if (it.isFocused) lastKey = "output" },
                        detail = out?.name ?: "TV", onClick = { outputSheet = true })
                }
                if (!bt.on) item {
                    BasicText("Bluetooth is off", Modifier.padding(horizontal = w.u(Ds.S5), vertical = w.u(Ds.S4)),
                        style = TextStyle(color = Ds.TextMuted, fontSize = w.ty(Ds.Body)))
                } else {
                    if (bt.paired.size > 1) item {
                        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(w.u(Ds.S2)),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = w.u(Ds.S4), vertical = w.u(Ds.S3))) {
                            items(filters, key = { it }) { fl ->
                                val n = when (fl) { "All" -> bt.paired.size; "Connected" -> bt.paired.count { it.connected }; else -> bt.paired.count { category(it) == fl } }
                                FilterPill(fl, n, fl == filter, w) { filter = fl }
                            }
                        }
                    }
                    if (bt.paired.isEmpty()) item {
                        BasicText("Nothing paired yet", Modifier.padding(horizontal = w.u(Ds.S5), vertical = w.u(Ds.S3)),
                            style = TextStyle(color = Ds.TextMuted, fontSize = w.ty(Ds.Body)))
                    }
                    items(shown, key = { "p" + it.addr }) { d ->
                        DeviceRow(iconFor(d.kind), d.name, w,
                            modifier = Modifier.focusRequester(reqFor(d.addr)).onFocusChanged { if (it.isFocused) lastKey = d.addr },
                            detail = if (d.pairing) "Pairing…" else if (d.connected) "Connected" else null,
                            onClick = { sheet = d })
                    }
                    item {
                        DeviceRow(if (bt.scanning) Lucide.BluetoothSearching else Lucide.RefreshCw,
                            if (bt.scanning) "Scanning…" else "Scan for devices", w,
                            modifier = Modifier.focusRequester(reqFor("scan")).onFocusChanged { if (it.isFocused) lastKey = "scan" },
                            detail = if (!hasPerm) "Allow access" else null,
                            onClick = { if (hasPerm) bt.scan() else askPerm() })
                    }
                    items(bt.nearby, key = { "n" + it.addr }) { d ->
                        DeviceRow(iconFor(d.kind), d.name, w,
                            modifier = Modifier.focusRequester(reqFor(d.addr)).onFocusChanged { if (it.isFocused) lastKey = d.addr },
                            detail = if (d.pairing) "Pairing…" else "Pair", onClick = { bt.pair(d) })
                    }
                }
                bt.note?.let { n -> item {
                    BasicText(n, Modifier.padding(horizontal = w.u(Ds.S5), vertical = w.u(Ds.S3)), style = TextStyle(color = Ds.TextMuted, fontSize = w.ty(Ds.Footnote)))
                } }
            }
        }

        sheet?.let { d ->
            Panel(d.name, buildList {
                if (d.connected) add(PanelItem("Disconnect", Lucide.Unlink) { bt.disconnect(d); sheet = null })
                else add(PanelItem("Connect", Lucide.Bluetooth) { bt.connect(d); sheet = null })
                add(PanelItem("Unpair", Lucide.Trash2) { confirm = d; sheet = null })
                add(PanelItem("Cancel", Lucide.X) { sheet = null })
            }, Alignment.Center, w, h, sheetFirst, panelWidth = 0.26f)
        }
        confirm?.let { d ->
            // Cancel comes first so it holds focus: a stray OK can never remove a device.
            Panel("Unpair ${d.name}?", listOf(
                PanelItem("Cancel", Lucide.X) { confirm = null },
                PanelItem("Unpair", Lucide.Trash2, "You will need to pair it again") { bt.unpair(d); confirm = null },
            ), Alignment.Center, w, h, sheetFirst, panelWidth = 0.36f)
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
