package app.snaplauncher

import android.content.Intent
import android.provider.Settings
import android.view.KeyEvent as AKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Settings is one widget under the top-right buttons. It never stacks another panel on top of itself: it moves between
 * pages (Back returns), grows or shrinks to fit each page, and asks for confirmation inside the same widget. Only the
 * on-screen keyboard ever appears over it.
 */
internal sealed class SPage(val depth: Int) {
    object Hub : SPage(0)
    object Output : SPage(1)
    object Wifi : SPage(1)
    object Bluetooth : SPage(1)
    object Launcher : SPage(1)
    data class BtDevice(val addr: String) : SPage(2)
    data class Edit(val field: String) : SPage(2)
}

internal val Danger = Color(0xFFFF453A)

private fun iconFor(k: BtKind): ImageVector = when (k) {
    BtKind.Audio -> Lucide.Headphones
    BtKind.Speaker -> Lucide.Speaker
    BtKind.Input -> Lucide.Gamepad2
    BtKind.Keyboard -> Lucide.Keyboard
    BtKind.Phone -> Lucide.Smartphone
    BtKind.Other -> Lucide.Bluetooth
}

private fun category(d: BtDev) = when (d.kind) {
    BtKind.Audio -> "Headphones"; BtKind.Speaker -> "Speakers"; BtKind.Input, BtKind.Keyboard -> "Controllers"
    BtKind.Phone -> "Phones"; BtKind.Other -> "Other"
}
private val categoryOrder = listOf("Headphones", "Speakers", "Controllers", "Phones", "Other")

// ---------------------------------------------------------------------------------------------------------------
// Components: the whole widget is built from these.
// ---------------------------------------------------------------------------------------------------------------

/** A focusable row: icon, title, one quiet detail on the right, optional chevron. White pill when focused. */
@Composable
internal fun SRow(
    icon: ImageVector?, title: String, w: Dp, modifier: Modifier = Modifier, keys: Modifier = Modifier,
    detail: String? = null, chevron: Boolean = false, destructive: Boolean = false,
    trailing: (@Composable (Boolean) -> Unit)? = null, onClick: () -> Unit,
) {
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) 1.02f else 1f, Snap, label = "srow")
    val ink = if (destructive) (if (f) Color.White else Danger) else (if (f) Color.Black else Color.White)
    val quiet = if (f) (if (destructive) Color.White.copy(alpha = 0.75f) else Color.Black.copy(alpha = 0.55f)) else Ds.TextMuted
    Row(modifier.fillMaxWidth().graphicsLayer { scaleX = sc; scaleY = sc }
        .clip(RoundedCornerShape(50))
        .background(if (f) (if (destructive) Danger else Color.White) else Color.Transparent)
        .onFocusChanged { f = it.isFocused }
        .then(keys).okClick(onClick)
        .padding(horizontal = w.u(Ds.S5), vertical = w.u(Ds.S4)),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { LIcon(icon, ink, w.u(0.0185f)); Spacer(Modifier.width(w.u(Ds.S4))) }
        BasicText(title, Modifier.weight(1f), style = TextStyle(color = ink, fontSize = w.ty(Ds.Body), fontWeight = FontWeight.Medium),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail != null) BasicText(detail, Modifier.padding(start = w.u(Ds.S4)), style = TextStyle(color = quiet, fontSize = w.ty(Ds.Footnote)),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing?.invoke(f)
        if (chevron) { Spacer(Modifier.width(w.u(Ds.S2))); LIcon(Lucide.ChevronRight, quiet, w.u(0.0155f)) }
    }
}

/** A row that only informs (not focusable). */
@Composable
private fun SInfo(icon: ImageVector?, title: String, w: Dp, detail: String? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = w.u(Ds.S5), vertical = w.u(Ds.S4)), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { LIcon(icon, Color.White, w.u(0.0185f)); Spacer(Modifier.width(w.u(Ds.S4))) }
        BasicText(title, Modifier.weight(1f), style = TextStyle(color = Color.White, fontSize = w.ty(Ds.Body), fontWeight = FontWeight.Medium),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail != null) BasicText(detail, Modifier.padding(start = w.u(Ds.S4)), style = TextStyle(color = Ds.TextMuted, fontSize = w.ty(Ds.Footnote)), maxLines = 1)
    }
}

@Composable
private fun SLabel(text: String, w: Dp) =
    BasicText(text, Modifier.padding(start = w.u(Ds.S5), top = w.u(Ds.S5), bottom = w.u(Ds.S1)),
        style = TextStyle(color = Ds.TextFaint, fontSize = w.ty(Ds.Footnote), fontWeight = FontWeight.SemiBold))

@Composable
private fun SNote(text: String, w: Dp) =
    BasicText(text, Modifier.padding(horizontal = w.u(Ds.S5), vertical = w.u(Ds.S3)), style = TextStyle(color = Ds.TextMuted, fontSize = w.ty(Ds.Footnote)))

@Composable
private fun SGap(w: Dp) = Spacer(Modifier.height(w.u(Ds.S3)))

/** An iOS-style switch: green when on, lifts when focused. */
@Composable
private fun SSwitch(on: Boolean, w: Dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) 1.16f else 1f, Snap, label = "sw")
    val pos by animateFloatAsState(if (on) 1f else 0f, Snap, label = "swpos")
    val tw = w.u(0.04f); val th = w.u(0.0235f); val pad = w.u(0.0024f); val knob = th - pad * 2
    Box(modifier.graphicsLayer { scaleX = sc; scaleY = sc }.width(tw).height(th).clip(CircleShape)
        .background(if (on) Color.White else Color.White.copy(alpha = 0.22f))
        .then(if (f && !on) Modifier.border(w.u(0.0016f), Color.White, CircleShape) else Modifier)
        .onFocusChanged { f = it.isFocused }.okClick(onClick)) {
        Box(Modifier.padding(start = pad + (tw - knob - pad * 2) * pos, top = pad).size(knob).clip(CircleShape)
            .background(if (on) Ds.Surface else Color.White))
    }
}

/** A filter chip: solid white when selected, glass otherwise, lifted when focused. */
@Composable
private fun SPill(label: String, count: Int, selected: Boolean, w: Dp, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) 1.06f else 1f, Snap, label = "spill")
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

/** Header (back chevron, title, optional trailing control) over a scrolling list. The page's whole layout. */
@Composable
private fun PageFrame(w: Dp, h: Dp, title: String, back: Boolean, trailing: (@Composable () -> Unit)? = null, content: LazyListScope.() -> Unit) {
    Column(Modifier.width(w.u(0.40f - Ds.S4 * 2))) {
        Row(Modifier.fillMaxWidth().padding(start = w.u(Ds.S5), end = w.u(Ds.S4), top = w.u(Ds.S3), bottom = w.u(Ds.S3)),
            verticalAlignment = Alignment.CenterVertically) {
            if (back) { LIcon(Lucide.ChevronLeft, Ds.TextMuted, w.u(0.02f)); Spacer(Modifier.width(w.u(Ds.S2))) }
            BasicText(title, Modifier.weight(1f), style = TextStyle(color = Color.White, fontSize = w.ty(Ds.Title), fontWeight = FontWeight.Bold),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            trailing?.invoke()
        }
        LazyColumn(Modifier.heightIn(max = h * 0.62f), verticalArrangement = Arrangement.spacedBy(w.u(Ds.S1)), content = content)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// The widget
// ---------------------------------------------------------------------------------------------------------------

@Composable
internal fun SettingsHost(
    w: Dp, h: Dp, stack: List<SPage>, push: (SPage) -> Unit, pop: () -> Unit, popTo: (SPage) -> Unit, close: () -> Unit,
    bt: BtController, audio: AudioCtl, wifi: WifiCtl, permTick: Int, askPerm: (Array<String>) -> Unit,
    system: List<AppEntry>, store: AppEntry?, launch: (Intent?) -> Unit,
    onSaveField: (String, String) -> Unit, onResetShelf: () -> Unit,
) {
    val page = stack.lastOrNull() ?: SPage.Hub
    DisposableEffect(Unit) { bt.start(); audio.start(); wifi.start(); onDispose { bt.stop(); audio.stop(); wifi.stop() } }
    val btPerm = remember(permTick) { bt.hasPermissions() }
    val wifiPerm = remember(permTick) { wifi.hasPermissions() }
    var note by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("All") }
    var alert by remember { mutableStateOf<AlertSpec?>(null) }

    // Focus: one requester per row per page. Coming back to a page puts focus on the row you left.
    val reqs = remember { HashMap<String, FocusRequester>() }
    val last = remember { HashMap<String, String>() }
    fun req(p: SPage, k: String) = reqs.getOrPut("$p/$k") { FocusRequester() }
    fun fm(p: SPage, k: String) = Modifier.focusRequester(req(p, k)).onFocusChanged { if (it.isFocused) last["$p"] = k }
    LaunchedEffect(page) {
        note = null
        if (page is SPage.Edit) return@LaunchedEffect          // the text field takes focus itself
        delay(280)                                              // let the slide finish first
        val first = when (page) {
            SPage.Hub -> "volume"; SPage.Output -> "tv"; SPage.Wifi -> "scan"; SPage.Launcher -> "tmdb_key"
            is SPage.BtDevice -> "conn"
            SPage.Bluetooth -> bt.paired.firstOrNull()?.let { "d:" + it.addr } ?: "scan"
            else -> "x"
        }
        val cands = listOfNotNull(last["$page"], first, "scan")
        repeat(12) { for (k in cands) if (runCatching { req(page, k).requestFocus() }.getOrDefault(false)) return@LaunchedEffect; delay(60) }
    }

    val volumeKeys = Modifier.onPreviewKeyEvent { e ->
        val k = e.nativeKeyEvent.keyCode
        if (k == AKeyEvent.KEYCODE_DPAD_LEFT || k == AKeyEvent.KEYCODE_DPAD_RIGHT) {
            if (e.type == KeyEventType.KeyDown) {
                val dir = if (k == AKeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                val canMove = (dir < 0 && audio.volume > 0) || (dir > 0 && audio.volume < audio.max)
                if (canMove && !audio.step(dir) && bt.audioOut() == null)
                    note = "Over HDMI your TV or soundbar sets the volume. Use its remote, or set up IR control in Settings > Device preferences > Display & sound > Volume control."
            }
            true
        } else false
    }

    @Composable
    fun Content(pg: SPage) {
        when (pg) {
            SPage.Hub -> PageFrame(w, h, "Settings", false) {
                item {
                    val level = (if (audio.muted) 0 else audio.volume).toFloat() / audio.max
                    SRow(if (audio.muted || audio.volume == 0) Lucide.VolumeX else if (audio.volume * 2 < audio.max) Lucide.Volume1 else Lucide.Volume2,
                        "Volume", w, fm(pg, "volume"), volumeKeys,
                        trailing = { f ->
                            val barW = w.u(0.11f)
                            Box(Modifier.width(barW).height(w.u(0.006f)).clip(CircleShape).background(if (f) Color.Black.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.2f))) {
                                Box(Modifier.fillMaxSize().padding(end = barW * (1f - level)).clip(CircleShape).background(if (f) Color.Black else Color.White))
                            }
                        }, onClick = { audio.toggleMute() })
                }
                item {
                    val out = bt.audioOut()
                    SRow(if (out != null) iconFor(out.kind) else Lucide.Tv, "Sound output", w, fm(pg, "output"), detail = out?.name ?: "TV", chevron = true) { push(SPage.Output) }
                }
                item { SGap(w) }
                item { SRow(Lucide.Wifi, "Wi-Fi", w, fm(pg, "wifi"), detail = wifi.summary(), chevron = true) { push(SPage.Wifi) } }
                if (bt.available) item {
                    val n = bt.paired.count { it.connected }
                    SRow(Lucide.Bluetooth, "Bluetooth", w, fm(pg, "bt"), detail = if (!bt.on) "Off" else if (n > 0) "$n connected" else "On", chevron = true) { push(SPage.Bluetooth) }
                }
                item { SRow(Lucide.SlidersHorizontal, "Launcher", w, fm(pg, "launcher"), chevron = true) { push(SPage.Launcher) } }
                item { SGap(w) }
                if (store != null) item { SRow(Lucide.ShoppingBag, "Get Apps", w, fm(pg, "store")) { launch(store.intent); close() } }
                items(system.filter { it.label != "Network" && it.label != "Sound" }, key = { "sys" + it.pkg }) { e ->
                    SRow(settingsIcon(e.label), e.label, w, fm(pg, "sys:" + e.pkg)) { launch(e.intent); close() }
                }
                note?.let { n -> item { SNote(n, w) } }
            }

            SPage.Output -> PageFrame(w, h, "Sound output", true) {
                val cur = bt.audioOut()
                item {
                    SRow(Lucide.Tv, "TV", w, fm(pg, "tv"), trailing = if (cur == null) { f -> LIcon(Lucide.Check, if (f) Color.Black else Color.White, w.u(0.0155f)) } else null) {
                        bt.routeAudio(null); pop()
                    }
                }
                items(bt.paired.filter { it.kind == BtKind.Audio || it.kind == BtKind.Speaker }, key = { "o" + it.addr }) { d ->
                    SRow(iconFor(d.kind), d.name, w, fm(pg, "o:" + d.addr), trailing = if (d.addr == cur?.addr) { f -> LIcon(Lucide.Check, if (f) Color.Black else Color.White, w.u(0.0155f)) } else null) {
                        bt.routeAudio(d); pop()
                    }
                }
                item { SNote("Headphones and speakers must be paired first. Add them in Bluetooth.", w) }
            }

            SPage.Wifi -> PageFrame(w, h, "Wi-Fi", true) {
                item {
                    SInfo(Lucide.Wifi, if (wifi.connected) (wifi.ssid ?: "Connected") else if (wifi.ethernet) "Ethernet" else if (!wifi.enabled) "Wi-Fi is off" else "Not connected", w,
                        detail = if (wifi.connected || wifi.ethernet) "Connected" else null)
                }
                item { SLabel("Nearby", w) }
                item {
                    SRow(if (wifi.scanning) Lucide.Wifi else Lucide.RefreshCw, if (wifi.scanning) "Scanning…" else "Scan for networks", w, fm(pg, "scan"),
                        detail = if (!wifiPerm) "Allow access" else null) { if (wifiPerm) wifi.scan() else askPerm(wifi.neededPermissions()) }
                }
                items(wifi.nets.filter { it.ssid != wifi.ssid }, key = { "n" + it.ssid }) { n ->
                    SRow(Lucide.Wifi, n.ssid, w, fm(pg, "n:" + n.ssid), detail = if (n.secured) "Secured" else "Open") {
                        launch(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); close()
                    }
                }
                item { SNote("Android only lets system Settings join a network, so picking one opens Wi-Fi settings.", w) }
            }

            SPage.Bluetooth -> {
                val anyConnected = bt.paired.any { it.connected }
                val filters = buildList { add("All"); if (anyConnected) add("Connected"); addAll(categoryOrder.filter { c -> bt.paired.any { category(it) == c } }) }
                val sel = if (filter in filters) filter else "All"
                val shown = bt.paired.filter { sel == "All" || (sel == "Connected" && it.connected) || category(it) == sel }
                    .sortedWith(compareByDescending<BtDev> { it.connected }.thenBy { categoryOrder.indexOf(category(it)) }.thenBy { it.name.lowercase() })
                PageFrame(w, h, "Bluetooth", true, trailing = {
                    SSwitch(bt.on, w, fm(pg, "toggle")) {
                        // Switching Bluetooth off also drops the SHIELD remote, so say so first.
                        if (bt.on && bt.paired.any { it.connected }) alert = AlertSpec("Turn off Bluetooth?", "Everything connected over Bluetooth will disconnect, including your remote.", "Turn Off", true) { bt.toggle() }
                        else bt.toggle()
                    }
                }) {
                    if (!bt.on) item { SNote("Bluetooth is off", w) } else {
                        if (bt.paired.size > 1) item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(w.u(Ds.S2)), contentPadding = PaddingValues(horizontal = w.u(Ds.S4), vertical = w.u(Ds.S3))) {
                                items(filters, key = { it }) { fl ->
                                    val n = when (fl) { "All" -> bt.paired.size; "Connected" -> bt.paired.count { it.connected }; else -> bt.paired.count { category(it) == fl } }
                                    SPill(fl, n, fl == sel, w) { filter = fl }
                                }
                            }
                        }
                        items(shown, key = { "p" + it.addr }) { d ->
                            SRow(iconFor(d.kind), d.name, w, fm(pg, "d:" + d.addr), detail = if (d.pairing) "Pairing…" else if (d.connected) "Connected" else null, chevron = true) {
                                push(SPage.BtDevice(d.addr))
                            }
                        }
                        // Scanning lives at the bottom: your devices first, new ones below.
                        item { SLabel("Nearby", w) }
                        item {
                            SRow(if (bt.scanning) Lucide.BluetoothSearching else Lucide.RefreshCw, if (bt.scanning) "Scanning…" else "Scan for devices", w, fm(pg, "scan"),
                                detail = if (!btPerm) "Allow access" else null) { if (btPerm) bt.scan() else askPerm(bt.neededPermissions()) }
                        }
                        items(bt.nearby, key = { "n" + it.addr }) { d ->
                            SRow(iconFor(d.kind), d.name, w, fm(pg, "n:" + d.addr), detail = if (d.pairing) "Pairing…" else "Pair") { bt.pair(d) }
                        }
                        if (bt.scanning && bt.nearby.isEmpty()) item { SNote("Put your device in pairing mode", w) }
                    }
                    bt.note?.let { n -> item { SNote(n, w) } }
                }
            }

            is SPage.BtDevice -> {
                val d = bt.paired.firstOrNull { it.addr == pg.addr }
                if (d == null) { LaunchedEffect(Unit) { pop() }; return }
                PageFrame(w, h, d.name, true) {
                    item {
                        SRow(if (d.connected) Lucide.Unlink else Lucide.Bluetooth, if (d.connected) "Disconnect" else "Connect", w, fm(pg, "conn"),
                            detail = if (d.connected) "Connected" else null) { if (d.connected) bt.disconnect(d) else bt.connect(d) }
                    }
                    item { SRow(Lucide.Trash2, "Unpair", w, fm(pg, "unpair"), destructive = true) {
                        alert = AlertSpec("Unpair ${d.name}?", "You will need to pair it again before you can use it.", "Unpair", true) { bt.unpair(d); popTo(SPage.Bluetooth) }
                    } }
                    bt.note?.let { n -> item { SNote(n, w) } }
                }
            }

            SPage.Launcher -> PageFrame(w, h, "Launcher", true) {
                item {
                    val k = Cfg.tmdbKey
                    SRow(Lucide.Sparkles, "TMDB key", w, fm(pg, "tmdb_key"), detail = if (k.isBlank()) "Not set" else if (k.length <= 8 || BuildConfig.DEMO) "Set" else "••••" + k.takeLast(4), chevron = true) { push(SPage.Edit("tmdb_key")) }
                }
                item {
                    SRow(Lucide.HardDrive, "Plex server", w, fm(pg, "plex_url"), detail = Cfg.plexUrl.removePrefix("http://").ifBlank { "Not set" }, chevron = true) { push(SPage.Edit("plex_url")) }
                }
                item { SRow(Lucide.ArrowLeftRight, "Reset top shelf", w, fm(pg, "reset")) {
                        alert = AlertSpec("Reset top shelf?", "Your top shelf goes back to the default apps and order.", "Reset") { onResetShelf(); note = "Top shelf reset" }
                    } }
                note?.let { n -> item { SNote(n, w) } }
                item { SNote("Artwork and ratings come from TMDB. This product uses the TMDB API but is not endorsed or certified by TMDB.", w) }
            }

            is SPage.Edit -> {
                val isKey = pg.field == "tmdb_key"
                val initial = if (isKey) Cfg.tmdbKey else Cfg.plexUrl
                var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
                val fieldReq = remember { FocusRequester() }
                val kb = LocalSoftwareKeyboardController.current
                LaunchedEffect(Unit) { delay(320); runCatching { fieldReq.requestFocus() }; kb?.show() }
                PageFrame(w, h, if (isKey) "TMDB key" else "Plex server", true) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(horizontal = w.u(Ds.S3)).clip(RoundedCornerShape(w.u(Ds.RField))).background(Color.White.copy(alpha = 0.1f))
                            .padding(horizontal = w.u(Ds.S4), vertical = w.u(Ds.S3))) {
                            BasicTextField(value = text, onValueChange = { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(fieldReq),
                                textStyle = TextStyle(color = Color.White, fontSize = w.ty(Ds.Body), fontWeight = FontWeight.Medium),
                                cursorBrush = SolidColor(Color.White),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { onSaveField(pg.field, text.text); pop() }))
                        }
                    }
                    item { SNote(if (isKey) "Paste your key from themoviedb.org. Leave empty to turn artwork heroes off." else "For example 192.168.1.20:32400. Leave empty to turn Plex off.", w) }
                    item {
                        Row(Modifier.padding(horizontal = w.u(Ds.S3), vertical = w.u(Ds.S2)), horizontalArrangement = Arrangement.spacedBy(w.u(Ds.S3))) {
                            PillButton("Cancel", w, primary = false, onClick = { pop() })
                            PillButton("Save", w, onClick = { onSaveField(pg.field, text.text); pop() })
                        }
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Ds.Scrim)) {
        val shape = RoundedCornerShape(w.u(Ds.RCard))
        Box(Modifier.align(Alignment.TopEnd).padding(top = h * 0.13f, end = w * 0.05f).width(w * 0.40f)
            .clip(shape).background(Ds.Surface).border(w * 0.0005f, Ds.Hairline, shape).padding(w.u(Ds.S4))) {
            AnimatedContent(targetState = page, label = "settings", transitionSpec = {
                val fwd = targetState.depth >= initialState.depth
                (slideInHorizontally(tween(260)) { if (fwd) it / 4 else -it / 4 } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(tween(200)) { if (fwd) -it / 4 else it / 4 } + fadeOut(tween(140))) using
                    SizeTransform(clip = true) { _, _ -> spring<IntSize>(stiffness = Spring.StiffnessMediumLow) }
            }) { pg -> Content(pg) }
        }
        // One alert at a time, over the widget: either a confirmation we asked for or a problem Bluetooth reported.
        val spec = alert ?: bt.problem?.let { AlertSpec("Bluetooth", it, null) }
        var alertWasShown by remember { mutableStateOf(false) }
        LaunchedEffect(spec != null) {
            if (spec != null) { alertWasShown = true; return@LaunchedEffect }
            if (!alertWasShown) return@LaunchedEffect
            alertWasShown = false
            delay(80)                                           // back to the row that opened the alert
            val k = last["$page"] ?: return@LaunchedEffect
            repeat(8) { if (runCatching { req(page, k).requestFocus() }.getOrDefault(false)) return@LaunchedEffect; delay(50) }
        }
        if (spec != null) AlertCard(w, spec) { if (alert != null) alert = null else bt.problem = null }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Alerts
// ---------------------------------------------------------------------------------------------------------------

/** A decision or a problem. [confirm] null means information only (a single OK). */
internal class AlertSpec(val title: String, val message: String, val confirm: String?, val destructive: Boolean = false, val onConfirm: () -> Unit = {})

@Composable
private fun AlertButton(label: String, w: Dp, req: FocusRequester, primary: Boolean, destructive: Boolean = false, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) 1.03f else 1f, Snap, label = "alertbtn")
    val pill = RoundedCornerShape(50)
    val white = f
    Box(Modifier.fillMaxWidth().graphicsLayer { scaleX = sc; scaleY = sc }.clip(pill)
        .background(if (f) (if (destructive) Danger else Color.White) else Color.White.copy(alpha = 0.14f))
        .focusRequester(req).onFocusChanged { f = it.isFocused }.okClick(onClick)
        .padding(vertical = w.u(Ds.S4)), contentAlignment = Alignment.Center) {
        BasicText(label, style = TextStyle(
            color = if (destructive) (if (f) Color.White else Danger) else (if (white) Color.Black else Color.White),
            fontSize = w.ty(Ds.Body), fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

/**
 * The one alert: a small centred card over a dimmed screen. Cancel holds focus, so a stray OK never does the
 * destructive thing; Back cancels. The remote is trapped inside it until you answer.
 */
@Composable
internal fun AlertCard(w: Dp, spec: AlertSpec, onDismiss: () -> Unit) {
    val info = spec.confirm == null
    val first = remember { FocusRequester() }
    val second = remember { FocusRequester() }
    BackHandler(true) { onDismiss() }
    LaunchedEffect(Unit) { delay(120); repeat(10) { if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; delay(50) } }
    val shape = RoundedCornerShape(w.u(Ds.RCard))
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f)).onPreviewKeyEvent { e ->
        val k = e.nativeKeyEvent.keyCode
        val dpad = k == AKeyEvent.KEYCODE_DPAD_UP || k == AKeyEvent.KEYCODE_DPAD_DOWN || k == AKeyEvent.KEYCODE_DPAD_LEFT || k == AKeyEvent.KEYCODE_DPAD_RIGHT
        if (dpad && e.type == KeyEventType.KeyDown && !info) {
            if (k == AKeyEvent.KEYCODE_DPAD_DOWN) runCatching { second.requestFocus() }
            if (k == AKeyEvent.KEYCODE_DPAD_UP) runCatching { first.requestFocus() }
        }
        dpad                                                     // focus never leaves the alert
    }, contentAlignment = Alignment.Center) {
        Column(Modifier.width(w * 0.30f).clip(shape).background(Ds.Surface).border(w * 0.0005f, Ds.Hairline, shape).padding(w.u(Ds.S5)),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(w.u(Ds.S3))) {
            BasicText(spec.title, Modifier.fillMaxWidth(), style = TextStyle(color = Color.White, fontSize = w.ty(Ds.Headline), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center))
            BasicText(spec.message, Modifier.fillMaxWidth().padding(bottom = w.u(Ds.S3)), style = TextStyle(color = Ds.TextMuted, fontSize = w.ty(Ds.Footnote), textAlign = TextAlign.Center))
            AlertButton(if (info) "OK" else "Cancel", w, first, primary = true, onClick = onDismiss)
            if (!info) AlertButton(spec.confirm!!, w, second, primary = false, destructive = spec.destructive) { onDismiss(); spec.onConfirm() }
        }
    }
}
