package app.snaplauncher

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioManager
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent as AKeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Apps pinned to the first row, in order (tvOS "top row"). Everything else goes in the grid below. */
private val FAVORITES = listOf(
    "com.apple.atve.androidtv.appletv",
    "com.netflix.ninja",
    "com.google.android.youtube.tv",
    "com.amazon.amazonvideo.livingroom",
    "com.plexapp.android",
    "com.spotify.tv.android",
    "org.videolan.vlc",
)
private const val PLEX_PKG = "com.plexapp.android"

/**
 * Family-safe cap: G / PG / TV-Y / TV-G / TV-PG only. PG-13, TV-14, R, TV-MA, NC-17, unrated or unknown never reach
 * the hero. To loosen it, add "PG-13" and "TV-14" here (and change certification.lte below).
 */
private val SAFE_RATINGS = setOf("G", "PG", "TV-Y", "TV-Y7", "TV-Y7-FV", "TV-G", "TV-PG", "U")
private fun isSafeRating(raw: String?): Boolean =
    raw != null && raw.substringAfterLast('/').trim().uppercase() in SAFE_RATINGS
private const val INIT_PROGRAMS = "android.media.tv.action.INITIALIZE_PROGRAMS"
private const val SHELF_SIZE = 5
private const val GRID_COLUMNS = 6
private const val PREFS = "snap"
/** Optional allow-list from config (only.packages). Empty = show every app. Handy for clean screenshots. */
private val ONLY: Set<String> = BuildConfig.ONLY_PACKAGES.split(",").filter { it.isNotEmpty() }.toSet()

/** Return-to-Home safety net: stop a video that an app keeps playing after you leave it (e.g. Binge hides on Back). */
private const val STOP_VIDEO_ON_HOME = true
@Volatile private var lastLaunchedPkg: String? = null
@Volatile private var checkForRunawayVideo = false
/** Apps installed within this window are pinned to the front of the grid with a NEW badge. */
private const val NEW_APP_WINDOW_MS = 48L * 60 * 60 * 1000

@Immutable
class AppEntry(
    val pkg: String,
    val label: String,
    val intent: Intent,
    val art: ImageBitmap?,
    val isBanner: Boolean,
    val accent: Color,
    val installedAt: Long = 0L,
    val isNew: Boolean = false,
)

/** One top-shelf slide. [intent] is the deep link into the owning app, if it gave us one. */
@Immutable
class HeroItem(
    val tag: String, val title: String, val subtitle: String,
    val art: ImageBitmap, val landscape: Boolean, val accent: Color, val intent: Intent?,
)

private class Apps(val byPkg: Map<String, AppEntry>, val settings: List<AppEntry>)

private fun savedShelf(ctx: Context): List<String>? =
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("shelf", null)?.split(",")?.filter { it.isNotEmpty() }

private fun saveShelf(ctx: Context, order: List<String>) =
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("shelf", order.joinToString(",")).apply()

private val Bg = Color(0xFF08080B)
internal val Snap = spring<Float>(dampingRatio = 0.78f, stiffness = 1100f)

@OptIn(ExperimentalFoundationApi::class)
private val CenterSpec = object : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> = spring(dampingRatio = 1f, stiffness = 700f)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        (offset + size / 2f) - containerSize / 2f
}

class MainActivity : ComponentActivity() {
    private var homeSignal by mutableIntStateOf(0)
    private var reloadSignal by mutableIntStateOf(0)
    private var permSignal by mutableIntStateOf(0)
    private val permLauncher = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { permSignal++ }
    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { reloadSignal++ }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Cfg.load(this)
        registerReceiver(pkgReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED); addDataScheme("package")
        })
        setContent { Home(homeSignal, reloadSignal, permSignal) { permLauncher.launch(it) } }
    }

    override fun onResume() {
        super.onResume()
        if (STOP_VIDEO_ON_HOME && checkForRunawayVideo) {
            checkForRunawayVideo = false
            // Give the app a moment to stop itself properly, then check again.
            Handler(Looper.getMainLooper()).postDelayed({ stopRunawayVideo() }, 900)
        }
    }

    private fun stopRunawayVideo() {
        val pkg = lastLaunchedPkg ?: return
        val am = getSystemService(AudioManager::class.java) ?: return
        // Only film/TV audio counts; music and podcasts (CONTENT_TYPE_MUSIC/SPEECH) are left alone.
        val videoStillPlaying = am.activePlaybackConfigurations.any {
            it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA &&
                it.audioAttributes.contentType == AudioAttributes.CONTENT_TYPE_MOVIE
        }
        if (videoStillPlaying) getSystemService(ActivityManager::class.java)?.killBackgroundProcesses(pkg)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) homeSignal++
    }

    override fun onDestroy() { unregisterReceiver(pkgReceiver); super.onDestroy() }
}

// ---------------------------------------------------------------- data

private fun Drawable.toBmp(w: Int, h: Int): Bitmap {
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(b); setBounds(0, 0, w, h); draw(c); return b
}

private fun avgColor(b: Bitmap): Color {
    val p = Bitmap.createScaledBitmap(b, 1, 1, true).getPixel(0, 0)
    return Color(p).copy(alpha = 1f)
}

private fun decode(bytes: ByteArray, lowMem: Boolean = false): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
    var sample = 1
    while (o.outWidth / (sample * 2) >= 1280) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
        inSampleSize = sample
        if (lowMem) inPreferredConfig = Bitmap.Config.RGB_565  // backdrops sit under gradients; halves memory
    })
}

private suspend fun loadApps(ctx: Context): Apps = coroutineScope {
    val pm = ctx.packageManager
    fun query(cat: String) = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0)
    val infos = (query(Intent.CATEGORY_LEANBACK_LAUNCHER) + query(Intent.CATEGORY_LAUNCHER))
        .distinctBy { it.activityInfo.packageName }
        .filter { it.activityInfo.packageName != ctx.packageName }
        .filter { ONLY.isEmpty() || it.activityInfo.packageName in ONLY }   // optional allow-list (config.properties: only.packages)

    val entries = infos.map { ri ->
        async(Dispatchers.Default) {
            runCatching {
                val pkg = ri.activityInfo.packageName
                val launch = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
                    ?: return@runCatching null
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                val banner = ri.activityInfo.loadBanner(pm) ?: ri.activityInfo.applicationInfo.loadBanner(pm)
                val bmp = banner?.toBmp(400, 225) ?: ri.loadIcon(pm).toBmp(200, 200)
                val installedAt = runCatching { pm.getPackageInfo(pkg, 0).firstInstallTime }.getOrDefault(0L)
                pkg to AppEntry(pkg, ri.loadLabel(pm).toString(), launch, bmp.asImageBitmap(), banner != null, avgColor(bmp),
                    installedAt, isNew = System.currentTimeMillis() - installedAt < NEW_APP_WINDOW_MS)
            }.getOrNull()
        }
    }.awaitAll().filterNotNull().toMap()

    // Quick-settings panel: only shortcuts that actually resolve on this device.
    val shortcuts = listOf(
        Triple("All Settings", Settings.ACTION_SETTINGS, 0xFF5E6B7A),
        Triple("Network", Settings.ACTION_WIFI_SETTINGS, 0xFF2D6CDF),
        Triple("Display", Settings.ACTION_DISPLAY_SETTINGS, 0xFF8E44AD),
        Triple("Sound", Settings.ACTION_SOUND_SETTINGS, 0xFFE67E22),
        Triple("Bluetooth", Settings.ACTION_BLUETOOTH_SETTINGS, 0xFF1ABC9C),
        Triple("Apps", Settings.ACTION_APPLICATION_SETTINGS, 0xFF27AE60),
        Triple("Storage", Settings.ACTION_INTERNAL_STORAGE_SETTINGS, 0xFFC0392B),
        Triple("Screensaver", Settings.ACTION_DREAM_SETTINGS, 0xFF16A085),
    ).mapNotNull { (label, action, color) ->
        val i = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (pm.resolveActivity(i, 0) == null) null else AppEntry("settings:$label", label, i, null, false, Color(color))
    }
    Apps(entries, shortcuts)
}

private fun httpGet(url: String, json: Boolean = true): ByteArray? = runCatching {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 3000; c.readTimeout = 8000
    if (json) c.setRequestProperty("Accept", "application/json")
    c.inputStream.use { it.readBytes() }
}.getOrNull()

/**
 * Ask every app that supports Android TV "top shelf" content to publish it. The stock launcher used to send
 * this; without it Netflix, Prime, Apple TV etc. never create their channels.
 */
private fun requestProgramInit(ctx: Context) {
    val pm = ctx.packageManager
    pm.queryBroadcastReceivers(Intent(INIT_PROGRAMS), 0).forEach { ri ->
        runCatching {
            ctx.sendBroadcast(Intent(INIT_PROGRAMS).setComponent(ComponentName(ri.activityInfo.packageName, ri.activityInfo.name)))
        }
    }
}

/** Keys the launcher uses at runtime: set from Launcher Settings (saved on the device), else the build-time values. */
/**
 * Design tokens. Every size is a fraction of the screen width (w), so the launcher looks identical at 1080p and 4K.
 * Type scale (about px at 1920 wide): Caption 23, Footnote 26, Body 30, Headline 36, Title 45, Display 77.
 * Corners: cards/modals RCard, control tiles RControl, text fields RField; buttons and rows are full pills.
 * Spacing ladder: S1 5, S2 10, S3 14, S4 19, S5 29, S6 38.
 */
internal object Ds {
    const val Caption = 0.0120f; const val Footnote = 0.0135f; const val Body = 0.0158f
    const val Headline = 0.0185f; const val Title = 0.0235f; const val Display = 0.040f
    const val RCard = 0.016f; const val RControl = 0.014f; const val RField = 0.008f
    const val S1 = 0.0025f; const val S2 = 0.005f; const val S3 = 0.0075f; const val S4 = 0.010f; const val S5 = 0.015f; const val S6 = 0.020f
    val Surface = Color(0xFF1C1C1E)
    val Hairline = Color.White.copy(alpha = 0.12f)
    val Scrim = Color.Black.copy(alpha = 0.45f)
    val TextMuted = Color.White.copy(alpha = 0.6f)
    val TextFaint = Color.White.copy(alpha = 0.45f)
}
internal fun Dp.ty(f: Float) = (value * f).sp      // type size from the scale
internal fun Dp.u(f: Float): Dp = this * f           // length from the scale

private object Cfg {
    @Volatile var tmdbKey: String = BuildConfig.TMDB_KEY
    @Volatile var plexUrl: String = BuildConfig.PLEX_URL
    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        tmdbKey = p.getString("tmdb_key", null) ?: BuildConfig.TMDB_KEY
        plexUrl = p.getString("plex_url", null) ?: BuildConfig.PLEX_URL
    }
    fun save(ctx: Context, field: String, value: String) {
        val v = if (field == "plex_url") value.trim().trimEnd('/').let { if (it.isNotEmpty() && !it.startsWith("http")) "http://$it" else it } else value.trim()
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(field, v).apply()
        if (field == "tmdb_key") tmdbKey = v else plexUrl = v
    }
}

private val ratingCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

private fun tmdbGet(path: String): JSONObject? = runCatching {
    val key = Cfg.tmdbKey
    val sep = if ('?' in path) "&" else "?"
    val url = "https://api.themoviedb.org/3$path" + if (key.length > 40) "" else "${sep}api_key=$key"
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 4000; c.readTimeout = 8000
    if (key.length > 40) c.setRequestProperty("Authorization", "Bearer $key")
    JSONObject(String(c.inputStream.use { it.readBytes() }))
}.getOrNull()

private fun tmdbCertSafe(kind: String, id: Int): Boolean {
    if (kind == "movie") {
        val arr = tmdbGet("/movie/$id/release_dates")?.optJSONArray("results") ?: return false
        val us = (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull { it.optString("iso_3166_1") == "US" } ?: return false
        val rd = us.optJSONArray("release_dates") ?: return false
        val certs = (0 until rd.length()).map { rd.getJSONObject(it).optString("certification") }.filter { it.isNotEmpty() }
        return certs.isNotEmpty() && certs.all { isSafeRating(it) }
    }
    val arr = tmdbGet("/tv/$id/content_ratings")?.optJSONArray("results") ?: return false
    val us = (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull { it.optString("iso_3166_1") == "US" } ?: return false
    return isSafeRating(us.optString("rating"))
}

/**
 * Apps like Netflix publish no rating, so a title only reaches the hero if TMDB proves it is family-safe:
 * the top three matches for the title must all carry a PG-13 / TV-14 (or lower) US rating. No TMDB key, no
 * match, or any doubt means it is hidden.
 */
private fun verifiedSafe(title: String): Boolean = ratingCache.getOrPut(title.lowercase()) {
    if (Cfg.tmdbKey.isBlank() || title.isBlank()) return@getOrPut false
    val arr = tmdbGet("/search/multi?query=${URLEncoder.encode(title, "UTF-8")}&include_adult=false")
        ?.optJSONArray("results") ?: return@getOrPut false
    val top = (0 until arr.length()).map { arr.getJSONObject(it) }
        .filter { it.optString("media_type") == "movie" || it.optString("media_type") == "tv" }.take(3)
    top.isNotEmpty() && top.none { it.optBoolean("adult", false) } &&
        top.all { tmdbCertSafe(it.optString("media_type"), it.optInt("id")) }
}

private fun isSafeProgramRating(raw: String?): Boolean {
    val u = raw?.uppercase() ?: return false
    return listOf("US_TV_Y7", "US_TV_Y", "US_TV_G", "US_TV_PG", "US_MV_G", "US_MV_PG").any { it in u } &&
        "MA" !in u.substringAfterLast('/')
}

/** Reads each app's Watch Next + preview rows from the Android TV provider. */
private fun loadTvPrograms(ctx: Context, appLabels: Map<String, String>): Map<String, List<HeroItem>> {
    val out = LinkedHashMap<String, MutableList<HeroItem>>()
    val cols = arrayOf("package_name", "title", "short_description", "poster_art_uri", "thumbnail_uri", "intent_uri", "content_rating")
    fun read(uri: String, tag: String?) = runCatching {
        ctx.contentResolver.query(Uri.parse(uri), cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val pkg = c.getString(0) ?: continue
                val list = out.getOrPut(pkg) { mutableListOf() }
                if (list.size >= 8) continue
                val pTitle = c.getString(1) ?: ""
                if (!isSafeProgramRating(c.getString(6)) && !verifiedSafe(pTitle)) continue   // unrated + unverified = hidden
                val art = c.getString(3) ?: c.getString(4) ?: continue
                val bytes = runCatching {
                    val u = Uri.parse(art)
                    if (u.scheme == "http" || u.scheme == "https") httpGet(art, json = false)
                    else ctx.contentResolver.openInputStream(u)?.use { it.readBytes() }
                }.getOrNull() ?: continue
                val bmp = decode(bytes) ?: continue
                val intent = runCatching {
                    Intent.parseUri(c.getString(5), Intent.URI_INTENT_SCHEME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .also { if (it.component == null) it.setPackage(pkg) }
                }.getOrNull()
                list.add(HeroItem(
                    tag = tag ?: (appLabels[pkg] ?: pkg).uppercase(), title = c.getString(1) ?: "",
                    subtitle = c.getString(2) ?: "", art = bmp.asImageBitmap(),
                    landscape = bmp.width.toFloat() / bmp.height > 1.4f, accent = avgColor(bmp), intent = intent,
                ))
            }
        }
    }
    read("content://android.media.tv/watch_next_program", "CONTINUE WATCHING")
    read("content://android.media.tv/preview_program", null)
    return out
}

/** Plex: Continue Watching first, then recent additions; one slide per backdrop. */
private fun loadPlex(onItem: (HeroItem) -> Unit) {
    val base = Cfg.plexUrl
    if (base.isBlank()) return                       // no server configured: Plex gets the plain branded hero
    val machine = runCatching {
        JSONObject(String(httpGet("$base/")!!)).getJSONObject("MediaContainer").getString("machineIdentifier")
    }.getOrNull() ?: return

    fun list(path: String) = runCatching {
        val md = JSONObject(String(httpGet("$base$path")!!)).getJSONObject("MediaContainer").optJSONArray("Metadata")
        (0 until (md?.length() ?: 0)).map { md!!.getJSONObject(it) }
    }.getOrDefault(emptyList())

    // Ask the server for family-rated titles directly, so the hero fills up even when what was added or watched lately is mature.
    val family = runCatching {
        val dirs = JSONObject(String(httpGet("$base/library/sections")!!)).getJSONObject("MediaContainer").optJSONArray("Directory")
        (0 until (dirs?.length() ?: 0)).map { dirs!!.getJSONObject(it) }.filter { it.optString("type") in setOf("movie", "show") }
    }.getOrDefault(emptyList()).flatMap { d ->
        list("/library/sections/${d.optString("key")}/all?contentRating=" + SAFE_RATINGS.joinToString(",") +
            "&sort=addedAt:desc&X-Plex-Container-Start=0&X-Plex-Container-Size=8").map { "FAMILY PICKS" to it }
    }
    val all = list("/library/onDeck?X-Plex-Container-Start=0&X-Plex-Container-Size=8").map { "CONTINUE WATCHING" to it } +
        list("/library/recentlyAdded?X-Plex-Container-Start=0&X-Plex-Container-Size=12").map { "RECENTLY ADDED" to it } + family
    val seen = HashSet<String>()
    var count = 0
    for ((tag, m) in all) {
        if (count >= 8) break
        if (!isSafeRating(m.optString("contentRating").ifEmpty { null })) continue
        val art = m.optString("grandparentArt").ifEmpty { m.optString("art") }
        if (art.isEmpty() || !seen.add(art)) continue
        val type = m.optString("type")
        val title = when (type) { "episode" -> m.optString("grandparentTitle"); "season" -> m.optString("parentTitle"); else -> m.optString("title") }
        val subtitle = when (type) {
            "episode" -> "S${m.optInt("parentIndex")} · E${m.optInt("index")}  ${m.optString("title")}"
            "season" -> m.optString("title"); else -> m.optString("year")
        }
        val bytes = httpGet("$base/photo/:/transcode?width=1280&height=720&minSize=1&upscale=1&url=" +
            URLEncoder.encode(art, "UTF-8"), json = false) ?: continue
        val bmp = decode(bytes, lowMem = true) ?: continue
        val link = Intent(Intent.ACTION_VIEW, Uri.parse(
            "plex://server://$machine/com.plexapp.plugins.library/library/metadata/${m.optString("ratingKey")}"))
            .setPackage(PLEX_PKG).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        onItem(HeroItem(tag, title, subtitle, bmp.asImageBitmap(), true, avgColor(bmp), link)); count++
    }
}

/** Plays the glide at its true length even when the system animator scale is lowered. */
private val RealTime = object : MotionDurationScale { override val scaleFactor = 1f }
private val GlideEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)   // long, soft ease-out

/** Moves item [index] so its top sits [topOffsetPx] below the top edge, as one continuous eased motion. */
private suspend fun LazyListState.glideTo(index: Int, topOffsetPx: Int) {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    if (item == null) { animateScrollToItem(index, -topOffsetPx); return }
    val delta = (item.offset - topOffsetPx).toFloat()
    if (delta != 0f) withContext(RealTime) { animateScrollBy(delta, tween(650, easing = GlideEasing)) }
}

/** Streaming-service app -> TMDB watch-provider id. */
private val TMDB_PROVIDERS = mapOf(
    "com.netflix.ninja" to 8,
    "com.amazon.amazonvideo.livingroom" to 9,
    "com.apple.atve.androidtv.appletv" to 350,
    "com.disney.disneyplus" to 337,
    "com.wbd.stream" to 1899,
    "com.hulu.livingroomplus" to 15,
    "com.cbs.ott" to 531,
)

/** Currently trending titles on one streaming service, via TMDB (https://www.themoviedb.org). */
private fun loadTmdb(provider: Int, serviceName: String, onItem: (HeroItem) -> Unit) {
    val key = Cfg.tmdbKey
    if (key.isBlank()) return
    val region = Locale.getDefault().country.ifEmpty { "US" }
    fun get(url: String): ByteArray? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 4000; c.readTimeout = 8000
        if (key.length > 40) c.setRequestProperty("Authorization", "Bearer $key")  // v4 read-access token
        c.inputStream.use { it.readBytes() }
    }.getOrNull()
    val auth = if (key.length > 40) "" else "&api_key=$key"
    fun discover(kind: String): List<JSONObject> = runCatching {
        val body = get("https://api.themoviedb.org/3/discover/$kind?with_watch_providers=$provider" +
            "&watch_region=$region&sort_by=popularity.desc&include_adult=false&language=en-US$auth" +
            if (kind == "movie") "&certification_country=US&certification.lte=PG&without_genres=27,53" else "")!!
        val arr = JSONObject(String(body)).getJSONArray("results")
        (0 until arr.length()).map { arr.getJSONObject(it) }.filter { it.optString("backdrop_path").isNotEmpty() }.take(5)
    }.getOrDefault(emptyList())

    // Interleave movies and shows so the carousel isn't all one kind.
    fun tvIsSafe(id: Int): Boolean = runCatching {
        val body = get("https://api.themoviedb.org/3/tv/$id/content_ratings?${if (auth.isEmpty()) "" else auth.removePrefix("&")}")!!
        val arr = JSONObject(String(body)).getJSONArray("results")
        (0 until arr.length()).map { arr.getJSONObject(it) }
            .firstOrNull { it.optString("iso_3166_1") == "US" }?.optString("rating").let { isSafeRating(it) }
    }.getOrDefault(false)
    // TMDB's own "up to PG" filter also admits unrated (NR) films, so every title must carry an explicit safe US rating.
    val movies = discover("movie").filter { !it.optBoolean("adult", false) && tmdbCertSafe("movie", it.optInt("id")) }
    val shows = discover("tv").filter { tvIsSafe(it.optInt("id")) }
    val mixed = (0 until maxOf(movies.size, shows.size)).flatMap { listOfNotNull(movies.getOrNull(it), shows.getOrNull(it)) }
    for (m in mixed.take(8)) {
        val title = m.optString("title").ifEmpty { m.optString("name") }
        val date = m.optString("release_date").ifEmpty { m.optString("first_air_date") }
        val rating = m.optDouble("vote_average", 0.0)
        val subtitle = listOfNotNull(date.take(4).ifEmpty { null }, if (rating > 0) "★ %.1f".format(rating) else null).joinToString("  ·  ")
        val bytes = get("https://image.tmdb.org/t/p/w1280${m.optString("backdrop_path")}") ?: continue
        val bmp = decode(bytes, lowMem = true) ?: continue
        onItem(HeroItem("TRENDING ON ${serviceName.uppercase()}", title, subtitle, bmp.asImageBitmap(), true, avgColor(bmp), null))
    }
}

private fun launch(ctx: Context, vararg intents: Intent?) {
    for (i in intents) if (i != null && runCatching { ctx.startActivity(i) }.isSuccess) {
        // Remember what we opened so Home can tell if it left a video running behind.
        lastLaunchedPkg = i.component?.packageName ?: i.`package`
        checkForRunawayVideo = lastLaunchedPkg != null
        return
    }
}

// ---------------------------------------------------------------- UI

internal class PanelItem(val label: String, val icon: ImageVector, val detail: String? = null, val onPick: () -> Unit)

@Composable
internal fun LIcon(icon: ImageVector, tint: Color, size: Dp, modifier: Modifier = Modifier) =
    Image(rememberVectorPainter(icon), null, modifier.size(size), colorFilter = ColorFilter.tint(tint))

private fun settingsIcon(label: String): ImageVector = when (label) {
    "Network" -> Lucide.Wifi; "Display" -> Lucide.Monitor; "Sound" -> Lucide.Volume2
    "Bluetooth" -> Lucide.Bluetooth; "Apps" -> Lucide.LayoutGrid; "Storage" -> Lucide.HardDrive
    "Screensaver" -> Lucide.Sparkles; else -> Lucide.Settings
}

/** The page is scrolled explicitly per row (see Home), so the automatic focus-driven scroll is switched off. */
@OptIn(ExperimentalFoundationApi::class)
private val NoScrollSpec = object : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> = spring(dampingRatio = 1f, stiffness = 600f)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Home(homeSignal: Int, reloadSignal: Int, permSignal: Int, askPerm: (Array<String>) -> Unit) {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<Apps?>(null) }
    LaunchedEffect(reloadSignal) { apps = loadApps(ctx) }

    // Top shelf order is yours: saved on this device, defaults to FAVORITES.
    var shelf by remember { mutableStateOf((savedShelf(ctx) ?: FAVORITES).take(SHELF_SIZE)) }
    val byPkg = apps?.byPkg ?: emptyMap()
    val favs = remember(shelf, byPkg) { shelf.mapNotNull { byPkg[it] } }
    // New installs (Play Store, sideload) land at the front of the grid, newest first; everything else is A-Z.
    val rest = remember(shelf, byPkg) {
        byPkg.values.filter { it.pkg !in shelf }
            .sortedWith(compareByDescending<AppEntry> { it.isNew }.thenByDescending { if (it.isNew) it.installedAt else 0L }
                .thenBy { it.label.lowercase() })
    }
    val restRows = remember(rest) { rest.chunked(GRID_COLUMNS) }
    fun setShelf(n: List<String>) { shelf = n; saveShelf(ctx, n) }

    // The saved shelf is never pruned automatically: while an app updates Android briefly reports it as removed, and
    // dropping it then would lose your layout. Missing apps simply aren't drawn (favs) and return to their slot.
    fun installedShelf() = shelf.filter { it in byPkg }

    // Per-app top-shelf content, refreshed every time you come back Home.
    val heroes = remember { mutableStateMapOf<String, List<HeroItem>>() }
    var cfgVersion by remember { mutableIntStateOf(0) }       // bumped when a key/URL is changed in Launcher Settings
    LaunchedEffect(homeSignal, apps, cfgVersion) {
        val a = apps ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            if (homeSignal == 0 && cfgVersion == 0) { requestProgramInit(ctx); delay(2500) }
            val labels = a.byPkg.mapValues { it.value.label }
            // Plex and the TV-provider feeds are independent, so neither waits on the other (TMDB checks can be slow).
            coroutineScope {
                launch {
                    loadTvPrograms(ctx, labels).forEach { (pkg, items) -> if (items.isNotEmpty()) heroes[pkg] = items }
                }
                launch {
                    if (Cfg.plexUrl.isBlank()) return@launch
                    if (homeSignal > 0 && heroes.containsKey(PLEX_PKG)) return@launch  // already have it; avoid flicker
                    val acc = ArrayList<HeroItem>()
                    for (attempt in 0 until 3) {
                        loadPlex { acc.add(it); heroes[PLEX_PKG] = acc.toList() }
                        if (acc.isNotEmpty()) break
                        delay(4000L * (attempt + 1))
                    }
                }
            }
        }
    }

    LaunchedEffect(apps, cfgVersion) {
        val a = apps ?: return@LaunchedEffect
        if (Cfg.tmdbKey.isBlank()) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            for ((pkg, provider) in TMDB_PROVIDERS) {
                val entry = a.byPkg[pkg] ?: continue
                if (heroes.containsKey(pkg)) continue        // the app's own feed (if readable) wins
                val acc = ArrayList<HeroItem>()
                loadTmdb(provider, entry.label.removeSuffix(" TV").ifEmpty { entry.label }) { acc.add(it); heroes[pkg] = acc.toList() }
            }
        }
    }

    var showPanel by remember { mutableStateOf(false) }
    var menuApp by remember { mutableStateOf<AppEntry?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showDevices by remember { mutableStateOf(false) }
    val bt = remember { BtController(ctx) }
    val audio = remember { AudioCtl(ctx) }
    var editField by remember { mutableStateOf<String?>(null) }    // "tmdb_key" or "plex_url" while its text box is open
    var menuAnchor by remember { mutableStateOf<Rect?>(null) }
    var restoreOverride by remember { mutableStateOf<String?>(null) }   // which tile gets focus when a menu closes
    // One focus handle per app, so focus can return to the exact tile you were editing.
    val tileReq = remember { HashMap<String, FocusRequester>() }
    val reqFor: (String) -> FocusRequester = remember { { p -> tileReq.getOrPut(p) { FocusRequester() } } }
    // Home is the root: Back must never leave it or flip to another launcher.
    // Move mode: the picked tile is lifted and follows Left/Right; OK drops it, Back puts everything back.
    var movingPkg by remember { mutableStateOf<String?>(null) }
    var moveOrigin by remember { mutableStateOf<List<String>>(emptyList()) }
    fun stepMove(d: Int) {
        val p = movingPkg ?: return
        val i = shelf.indexOf(p); val j = i + d
        if (i < 0 || j !in shelf.indices) return
        shelf = shelf.toMutableList().also { it.removeAt(i); it.add(j, p) }    // not saved until dropped
    }
    fun endMove(save: Boolean) {
        if (save) saveShelf(ctx, shelf) else shelf = moveOrigin
        movingPkg = null
    }
    BackHandler(enabled = true) {
        if (movingPkg != null) endMove(false) else if (editField != null) editField = null
        else if (showSettings) showSettings = false else if (showDevices) { showDevices = false; showPanel = true } else if (menuApp != null) menuApp = null else showPanel = false
    }
    LaunchedEffect(shelf) { movingPkg?.let { runCatching { reqFor(it).requestFocus() } } }

    var focused by remember { mutableStateOf<AppEntry?>(null) }
    // Top-right buttons only become focusable once a tile has focus, so startup can never land on them.
    val settled = focused != null
    // Apps with no hero of their own (no key, no feed) get a bundled gradient wallpaper instead of a blank banner, one per app.
    val defaultArt = remember { mutableStateListOf<ImageBitmap>() }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            listOf(R.drawable.hero_dusk, R.drawable.hero_ocean, R.drawable.hero_ember, R.drawable.hero_aurora).forEach { id ->
                runCatching { BitmapFactory.decodeResource(ctx.resources, id).asImageBitmap() }.getOrNull()?.let { defaultArt.add(it) }
            }
        }
    }
    var heroGrace by remember { mutableStateOf(false) }       // give real heroes a moment to load before showing the default
    LaunchedEffect(apps) { if (apps != null) { delay(3500); heroGrace = true } }
    // Built once per app (not per recomposition): a new object every frame would restart the hero crossfade and flicker.
    val fallback = remember(focused?.pkg, defaultArt.size) {
        focused?.takeIf { defaultArt.isNotEmpty() }?.let { f ->
            listOf(HeroItem("", f.label, "", defaultArt[(f.pkg.hashCode() and 0x7fffffff) % defaultArt.size], true, f.accent, null))
        }.orEmpty()
    }
    val items = focused?.let { f ->
        heroes[f.pkg] ?: run {
            val expects = (f.pkg in TMDB_PROVIDERS && Cfg.tmdbKey.isNotBlank()) || (f.pkg == PLEX_PKG && Cfg.plexUrl.isNotBlank())
            if (fallback.isEmpty() || (expects && !heroGrace)) null else fallback
        }
    }.orEmpty()
    var heroIndex by remember { mutableIntStateOf(0) }
    var heroFocused by remember { mutableStateOf(false) }
    LaunchedEffect(focused?.pkg) { heroIndex = 0 }
    val idx = if (items.isEmpty()) 0 else heroIndex.coerceIn(0, items.lastIndex)
    val hero = items.getOrNull(idx)
    LaunchedEffect(items.size, idx, heroFocused, focused?.pkg) {
        if (items.size > 1 && !heroFocused) { delay(8000); heroIndex = (idx + 1) % items.size }
    }

    val washState = animateColorAsState(hero?.accent ?: focused?.accent ?: Color(0xFF1B2A4A), tween(300), label = "wash")
    val colState = rememberLazyListState()
    val panelFirst = remember { FocusRequester() }

    LaunchedEffect(homeSignal, apps) {
        if (apps == null) return@LaunchedEffect
        showPanel = false; menuApp = null; showSettings = false; editField = null; showDevices = false
        colState.scrollToItem(0)
        // The system hands focus to the first focusable (the bell) as the window appears; keep claiming the
        // first tile for ~2s so we always end up there.
        delay(250)
        val target = (favs.firstOrNull() ?: rest.firstOrNull())?.pkg ?: return@LaunchedEffect
        repeat(12) { runCatching { reqFor(target).requestFocus() }; delay(150) }
    }
    val overlayOpen = showPanel || menuApp != null || showSettings || showDevices
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var lastRow by remember { mutableIntStateOf(0) }
    LaunchedEffect(homeSignal) { lastRow = 0 }
    val topMarginHolder = remember { intArrayOf(0) }   // set once the screen size is known
    // Moving between Control Center and the Bluetooth card keeps an overlay open throughout, so claim focus explicitly.
    LaunchedEffect(showPanel, showDevices) {
        if (showPanel || showDevices) { delay(120); repeat(10) { if (runCatching { panelFirst.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; delay(50) } }
    }
    // Opening Launcher Settings from the Control Center (or returning from a text box) needs focus on the list again.
    LaunchedEffect(showSettings, editField) {
        if (showSettings && editField == null) { delay(80); repeat(10) { if (runCatching { panelFirst.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; delay(50) } }
    }
    LaunchedEffect(overlayOpen) {
        if (overlayOpen) { repeat(20) { if (runCatching { panelFirst.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; delay(50) } }
        else if (apps != null) {
            // Back to the tile you were on (or the neighbour chosen by the action), never blindly the first one.
            val pkg = restoreOverride ?: focused?.pkg
            restoreOverride = null
            if (pkg != null) {
                // Off-screen rows aren't composed, so bring the target's row into view first, otherwise there is
                // nothing to focus and focus falls to whichever tile happens to be on screen.
                val row = if (pkg in shelf) 0 else restRows.indexOfFirst { r -> r.any { it.pkg == pkg } } + 1
                if (row == 0) colState.scrollToItem(0) else if (row > 0) colState.scrollToItem(row + 1, -topMarginHolder[0])
                lastRow = row.coerceAtLeast(0)
                repeat(7) { runCatching { reqFor(pkg).requestFocus() }; delay(80) }
            }
        }
    }


    BoxWithConstraints(Modifier.fillMaxSize().background(Bg).onPreviewKeyEvent { e ->
        if (movingPkg == null) return@onPreviewKeyEvent false
        // While moving, this handler owns the remote: nothing reaches the tiles.
        val k = e.nativeKeyEvent.keyCode
        if (e.type == KeyEventType.KeyDown) when (k) {
            AKeyEvent.KEYCODE_DPAD_LEFT -> stepMove(-1)
            AKeyEvent.KEYCODE_DPAD_RIGHT -> stepMove(1)
            AKeyEvent.KEYCODE_DPAD_CENTER, AKeyEvent.KEYCODE_ENTER, AKeyEvent.KEYCODE_NUMPAD_ENTER ->
                if (e.nativeKeyEvent.repeatCount == 0) endMove(true)
        }
        k != AKeyEvent.KEYCODE_BACK     // Back still reaches BackHandler, which cancels
    }) {
        val w = maxWidth; val h = maxHeight
        val topMarginPx = with(density) { (h * 0.12f).roundToPx() }
        topMarginHolder[0] = topMarginPx
        val fa = focused

        // Row 0 = the top shelf (page rests at the top, hero visible). Any lower row scrolls the whole page up so
        // the hero leaves the screen and that row sits just under the top bar; going back up restores it.
        val onFocus: (AppEntry?, Int) -> Unit = remember(topMarginPx) { { app, row ->
            focused = app
            if (row != lastRow) {
                lastRow = row
                scope.launch { colState.glideTo(if (row == 0) 0 else row + 1, if (row == 0) 0 else topMarginPx) }
            }
        } }
        val backToTiles: () -> Unit = {
            val pkg = focused?.pkg ?: (favs.firstOrNull() ?: rest.firstOrNull())?.pkg
            if (pkg != null) scope.launch {
                val row = if (pkg in shelf) 0 else restRows.indexOfFirst { r -> r.any { it.pkg == pkg } } + 1
                if (row == 0) colState.scrollToItem(0) else if (row > 0) colState.scrollToItem(row + 1, -topMarginPx)
                lastRow = row.coerceAtLeast(0)
                repeat(5) { if (runCatching { reqFor(pkg).requestFocus() }.getOrDefault(false)) return@launch; delay(60) }
            }
        }
        val onMenu: (AppEntry, Rect) -> Unit = remember { { a, r -> menuAnchor = r; menuApp = a; restoreOverride = a.pkg } }  // remembered now: the system may move focus before the menu closes
        val tileW = w * 0.14f          // bottom grid: 6 per row
        val shelfW = w * 0.1695f       // top shelf: 5 larger blocks

        CompositionLocalProvider(LocalBringIntoViewSpec provides NoScrollSpec) {
            LazyColumn(state = colState, modifier = Modifier.fillMaxSize(), userScrollEnabled = false,
                verticalArrangement = Arrangement.spacedBy(h * 0.01f), contentPadding = PaddingValues(bottom = h * 0.6f)) {
                // ---- Hero (scrolls away with the page)
                item {
                    Box(Modifier.fillMaxWidth().height(h * 0.62f)) {
                        Box(Modifier.fillMaxSize().drawBehind {
                            val wash = washState.value
                            drawRect(Brush.verticalGradient(0f to wash.copy(alpha = 0.55f), 0.8f to wash.copy(alpha = 0.12f), 1f to Color.Transparent))
                        })
                        Crossfade(hero, animationSpec = tween(450), label = "backdrop") { it ->
                            if (it != null) Box(Modifier.fillMaxSize()) {
                                if (it.landscape) Image(it.art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                else Image(it.art, null, Modifier.align(Alignment.CenterEnd).padding(end = w * 0.08f)
                                    .fillMaxHeight(0.7f).padding(top = h * 0.06f), contentScale = ContentScale.Fit)
                                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                                    0f to Bg.copy(alpha = 0.88f), 0.5f to Bg.copy(alpha = 0.25f), 1f to Color.Transparent)))
                                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                                    0.55f to Color.Transparent, 1f to Bg)))
                            }
                        }
                        // One bottom-anchored stack so the button never moves when the title wraps:
                        // eyebrow (service) > title > meta > action.
                        Column(Modifier.align(Alignment.BottomStart).padding(start = w * 0.05f, bottom = h * 0.055f).width(w * 0.46f)) {
                            Crossfade(Triple(fa?.pkg, hero?.title, hero?.subtitle), animationSpec = tween(220), label = "heroText") { _ ->
                                Column {
                                    val eyebrow = hero?.tag ?: ""
                                    if (eyebrow.isNotEmpty()) {
                                        BasicText(eyebrow, style = TextStyle(color = Color.White.copy(alpha = 0.62f),
                                            fontSize = w.ty(Ds.Footnote), fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp), maxLines = 1)
                                        Spacer(Modifier.height(h * 0.014f))
                                    }
                                    BasicText(hero?.title ?: fa?.label ?: "", style = TextStyle(color = Color.White,
                                        fontSize = w.ty(Ds.Display), lineHeight = (w.value * 0.045f).sp, fontWeight = FontWeight.Bold),
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val meta = hero?.subtitle ?: ""
                                    if (meta.isNotEmpty()) {
                                        Spacer(Modifier.height(h * 0.012f))
                                        BasicText(meta, style = TextStyle(color = Color.White.copy(alpha = 0.78f),
                                            fontSize = w.ty(Ds.Headline), fontWeight = FontWeight.Medium),
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            if (fa != null && !fa.pkg.startsWith("settings:")) {
                                Spacer(Modifier.height(h * 0.034f))
                                HeroButton(
                                    Modifier,
                                    w, label = if (hero?.intent != null) "Play" else "Open ${fa.label}", count = items.size, index = idx,
                                    onFocus = { f ->
                                        heroFocused = f
                                        if (f) { lastRow = 0; scope.launch { colState.glideTo(0, 0) } }
                                    },
                                    onStep = { d -> if (items.size > 1) heroIndex = (idx + d + items.size) % items.size },
                                    onOpen = { launch(ctx, hero?.intent, fa.intent) },
                                )
                            }
                        }
                    }
                }
                if (apps != null) {
                    // ---- Top shelf: 5 large, customisable blocks
                    item { Shelf(favs, shelfW, w, h, reqFor, onFocus, onMenu, ctx, movingPkg) }
                    // ---- Everything else: 6 per row
                    restRows.forEachIndexed { k, chunk ->
                        item { GridRow(chunk, tileW, w, h, k + 1, reqFor, onFocus, onMenu, ctx) }
                    }
                }
            }
        }

        // Pinned top bar: fades a scrim in once the page has scrolled so it stays readable over the rows.
        val pastHero by remember { derivedStateOf { colState.firstVisibleItemIndex > 0 } }
        val scrolled by animateFloatAsState(if (pastHero) 1f else 0f, tween(200), label = "topscrim")
        // Over the hero: a tall, very soft shade (eased, no visible edge) just enough to keep the buttons legible.
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(h * 0.34f).graphicsLayer { alpha = 1f - scrolled }
            .background(Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.34f), 0.2f to Color.Black.copy(alpha = 0.27f), 0.4f to Color.Black.copy(alpha = 0.17f),
                0.6f to Color.Black.copy(alpha = 0.08f), 0.8f to Color.Black.copy(alpha = 0.025f), 1f to Color.Transparent)))
        // Over the grid: fades rows out gently beneath the buttons instead of cutting them off.
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(h * 0.24f).graphicsLayer { alpha = scrolled }
            .background(Brush.verticalGradient(
                0f to Bg, 0.25f to Bg.copy(alpha = 0.88f), 0.5f to Bg.copy(alpha = 0.55f),
                0.75f to Bg.copy(alpha = 0.2f), 1f to Color.Transparent)))
        Row(Modifier.align(Alignment.TopEnd).padding(top = h * 0.04f, end = w * 0.05f),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(w * 0.012f)) {
            Clock(w)
            GlyphButton(Lucide.Search, w, settled, onDown = backToTiles) {
                launch(ctx, Intent("android.search.action.GLOBAL_SEARCH").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            GlyphButton(Lucide.Mic, w, settled, onDown = backToTiles) {
                launch(ctx, Intent(Intent.ACTION_ASSIST).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            GlyphButton(Lucide.Bell, w, settled, onDown = backToTiles) {
                launch(ctx, Intent("com.android.tv.action.OPEN_NOTIFICATIONS_PANEL").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            GlyphButton(Lucide.Settings, w, settled, onDown = backToTiles) { showDevices = false; showPanel = !showPanel }
        }

        if (movingPkg != null) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = h * 0.06f)
            .clip(RoundedCornerShape(50)).background(Ds.Surface.copy(alpha = 0.92f))
            .border(w * 0.0005f, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
            .padding(horizontal = w * 0.02f, vertical = w * 0.008f)) {
            BasicText("←  →  Move        OK  Drop        Back  Cancel", style = TextStyle(color = Color.White,
                fontSize = w.ty(Ds.Body), fontWeight = FontWeight.Medium))
        }

        val a = apps
        if (showPanel && a != null) GridPanel("Control Center", buildList {
            add(PanelItem("Launcher", Lucide.SlidersHorizontal) { showPanel = false; showSettings = true })
            if (bt.available) add(PanelItem("Bluetooth", Lucide.Bluetooth) { showPanel = false; showDevices = true })
            a.byPkg["com.android.vending"]?.let { p ->
                add(PanelItem("Get Apps", Lucide.ShoppingBag) { showPanel = false; launch(ctx, p.intent) })
            }
            a.settings.forEach { e -> add(PanelItem(e.label, settingsIcon(e.label)) {
                showPanel = false; launch(ctx, e.intent)
            }) }
        }, w, h, panelFirst)

        if (showDevices) DevicesModal(w, h, bt, audio, panelFirst, permSignal) { askPerm(bt.neededPermissions()) }

        if (showSettings && editField == null) {
            fun mask(v: String) = if (v.isBlank()) "Not set" else if (v.length <= 8) "Set" else "••••" + v.takeLast(4)
            Panel("Launcher", listOf(
                PanelItem("TMDB key", Lucide.Sparkles, mask(Cfg.tmdbKey)) { editField = "tmdb_key" },
                PanelItem("Plex server", Lucide.HardDrive, Cfg.plexUrl.removePrefix("http://").ifBlank { "Not set" }) { editField = "plex_url" },
                PanelItem("Reset Top Shelf", Lucide.ArrowLeftRight) { setShelf(FAVORITES.take(SHELF_SIZE)); showSettings = false },
                PanelItem("Close", Lucide.X) { showSettings = false },
            ), Alignment.Center, w, h, panelFirst, panelWidth = 0.38f)
        }
        editField?.let { field ->
            TextEntry(
                title = if (field == "tmdb_key") "TMDB API key" else "Plex server address",
                hint = if (field == "tmdb_key") "Paste your key from themoviedb.org. Leave empty to turn artwork heroes off."
                       else "For example 192.168.1.20:32400. Leave empty to turn Plex off.",
                initial = if (field == "tmdb_key") Cfg.tmdbKey else Cfg.plexUrl, w = w, h = h,
                onCancel = { editField = null },
                onDone = { v ->
                    Cfg.save(ctx, field, v); editField = null
                    ratingCache.clear(); heroes.clear(); cfgVersion++
                },
            )
        }

        menuApp?.let { m ->
            val onShelf = m.pkg in shelf
            val i = shelf.indexOf(m.pkg)
            val list = buildList {
                if (!onShelf) add(PanelItem("Add to Top Shelf", Lucide.Pin) {
                    val vis = installedShelf(); setShelf(if (vis.size >= SHELF_SIZE) vis.dropLast(1) + m.pkg else vis + m.pkg); menuApp = null
                })
                if (onShelf && favs.size > 1) add(PanelItem("Move", Lucide.ArrowLeftRight) {
                    moveOrigin = shelf; shelf = installedShelf(); movingPkg = m.pkg; menuApp = null
                })
                if (onShelf) add(PanelItem("Remove from Top Shelf", Lucide.CircleMinus) {
                    restoreOverride = shelf.getOrNull(i + 1) ?: shelf.getOrNull(i - 1)
                    setShelf(shelf - m.pkg); menuApp = null
                })
                add(PanelItem("App Info", Lucide.Info) {
                    menuApp = null
                    launch(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${m.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                })
                val isSystem = runCatching {
                    (ctx.packageManager.getApplicationInfo(m.pkg, 0).flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                }.getOrDefault(true)
                if (!isSystem) add(PanelItem("Uninstall", Lucide.Trash2) {
                    menuApp = null
                    launch(ctx, Intent(Intent.ACTION_DELETE, Uri.parse("package:${m.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                })
                add(PanelItem("Cancel", Lucide.X) { menuApp = null })
            }
            Panel(m.label, list, Alignment.TopStart, w, h, panelFirst, anchor = menuAnchor)
        }
    }
}

/**
 * Makes OK / Enter on a remote act immediately on key-down (and swallows the matching key-up). The default clickable
 * waits for key-up, but on the Shield the focus is dropped between the two, so the click never fired. Touch and
 * mouse still work through clickable.
 */
internal fun Modifier.okClick(onClick: () -> Unit): Modifier = this
    .onPreviewKeyEvent { e ->
        val k = e.nativeKeyEvent.keyCode
        val ok = k == AKeyEvent.KEYCODE_DPAD_CENTER || k == AKeyEvent.KEYCODE_ENTER || k == AKeyEvent.KEYCODE_NUMPAD_ENTER
        if (ok && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) onClick()
        ok
    }
    .focusable()
    .clickable(onClick = onClick)

@Composable
private fun GlyphButton(icon: ImageVector, w: Dp, enabled: Boolean, onDown: () -> Unit = {}, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) 1.12f else 1f, Snap, label = "gb")
    Box(Modifier.size(w * 0.034f).graphicsLayer { scaleX = s; scaleY = s }.clip(CircleShape)
        .background(if (f) Color.White else Color.White.copy(alpha = 0.14f))
        .border(w * 0.0006f, Color.White.copy(alpha = if (f) 0f else 0.16f), CircleShape)
        .onFocusChanged { f = it.isFocused }
        .onPreviewKeyEvent { e ->
            // Down always returns to the shelf/grid; the default focus search can't find a way out of the top bar.
            if (e.nativeKeyEvent.keyCode == AKeyEvent.KEYCODE_DPAD_DOWN) { if (e.type == KeyEventType.KeyDown) onDown(); true } else false
        }
        .then(if (enabled) Modifier.okClick(onClick) else Modifier),
        contentAlignment = Alignment.Center) {
        LIcon(icon, if (f) Color.Black else Color.White, w * 0.0165f)
    }
}

/** tvOS Control Center style: a glass card holding a grid of rounded square tiles, icon over label. */
@Composable
private fun GridPanel(title: String, items: List<PanelItem>, w: Dp, h: Dp, firstReq: FocusRequester) {
    Box(Modifier.fillMaxSize().background(Ds.Scrim)) {
        val shape = RoundedCornerShape(w.u(Ds.RCard))
        val tile = w * 0.105f
        val gap = w * 0.008f
        Column(Modifier.align(Alignment.TopEnd).padding(top = h * 0.13f, end = w * 0.05f)
            .clip(shape).background(Ds.Surface).border(w * 0.0005f, Ds.Hairline, shape)
            .padding(horizontal = w * 0.012f, vertical = w * 0.011f),
            verticalArrangement = Arrangement.spacedBy(gap)) {
            items.chunked(3).forEachIndexed { r, rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    rowItems.forEachIndexed { c, e ->
                        var f by remember { mutableStateOf(false) }
                        val sc by animateFloatAsState(if (f) 1.06f else 1f, Snap, label = "gp")
                        val tint = if (f) Color.Black else Color.White
                        Column(Modifier.size(tile).graphicsLayer { scaleX = sc; scaleY = sc }
                            .clip(RoundedCornerShape(w.u(Ds.RControl)))
                            .background(if (f) Color(0xF5FFFFFF) else Color.White.copy(alpha = 0.09f))
                            .then(if (r == 0 && c == 0) Modifier.focusRequester(firstReq) else Modifier)
                            .onFocusChanged { f = it.isFocused }.okClick(e.onPick),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            LIcon(e.icon, tint, w * 0.028f)
                            Spacer(Modifier.height(w * 0.007f))
                            BasicText(e.label, style = TextStyle(color = tint, fontSize = w.ty(Ds.Footnote),
                                fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center), maxLines = 2)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Panel(title: String, items: List<PanelItem>, align: Alignment, w: Dp, h: Dp, firstReq: FocusRequester, anchor: Rect? = null, panelWidth: Float = 0.29f) {
    Box(Modifier.fillMaxSize().background(Ds.Scrim)) {
        val shape = RoundedCornerShape(w.u(Ds.RCard))
        // With an anchor the menu sits beside the tile it belongs to (right side, flipping left near the edge) and is
        // clamped on screen; without one it is a fixed top corner.
        val place = if (anchor == null) {
            if (align == Alignment.Center) Modifier.align(Alignment.Center)
            else Modifier.align(align).padding(top = h * 0.12f, start = w * 0.05f, end = w * 0.05f)
        }
        else Modifier.layout { m, c ->
            val p = m.measure(c.copy(minWidth = 0, minHeight = 0))
            val gap = (w * 0.012f).roundToPx(); val edge = (w * 0.02f).roundToPx()
            var x = anchor.right.toInt() + gap
            if (x + p.width > c.maxWidth - edge) x = anchor.left.toInt() - gap - p.width
            x = x.coerceIn(edge, (c.maxWidth - p.width - edge).coerceAtLeast(edge))
            val y = anchor.top.toInt().coerceIn(edge, (c.maxHeight - p.height - edge).coerceAtLeast(edge))
            layout(c.maxWidth, c.maxHeight) { p.place(x, y) }
        }
        Column(place.width(w * panelWidth)
            .clip(shape).background(Ds.Surface).border(w * 0.0005f, Ds.Hairline, shape)
            .padding(w * 0.007f),
            verticalArrangement = Arrangement.spacedBy(w * 0.0025f)) {
            BasicText(title.uppercase(), Modifier.padding(start = w * 0.009f, top = w * 0.006f, bottom = w * 0.004f), style = TextStyle(
                color = Color.White.copy(alpha = 0.5f), fontSize = w.ty(Ds.Caption), fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.5.sp), maxLines = 1)
            items.forEachIndexed { i, e ->
                var f by remember { mutableStateOf(false) }
                val s by animateFloatAsState(if (f) 1.025f else 1f, Snap, label = "pr")
                Row(Modifier.fillMaxWidth().graphicsLayer { scaleX = s; scaleY = s }
                    .clip(RoundedCornerShape(50))
                    .background(if (f) Color.White else Color.Transparent)
                    .then(if (i == 0) Modifier.focusRequester(firstReq) else Modifier)
                    .onFocusChanged { f = it.isFocused }.okClick(e.onPick)
                    .padding(horizontal = w.u(Ds.S5), vertical = w.u(Ds.S4)),
                    verticalAlignment = Alignment.CenterVertically) {
                    LIcon(e.icon, if (f) Color.Black else Color.White, w * 0.0175f)
                    Spacer(Modifier.width(w * 0.011f))
                    BasicText(e.label, Modifier.weight(1f, fill = e.detail != null), style = TextStyle(color = if (f) Color.Black else Color.White,
                        fontSize = w.ty(Ds.Body), fontWeight = FontWeight.Medium), maxLines = 1)
                    if (e.detail != null) BasicText(e.detail, Modifier.padding(start = w.u(Ds.S4)), style = TextStyle(
                        color = if (f) Color.Black.copy(alpha = 0.55f) else Ds.TextMuted, fontSize = w.ty(Ds.Footnote)), maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** A single text box in a glass card. Enter / the keyboard's Done saves; Back (handled by the caller) cancels. */
@Composable
private fun TextEntry(title: String, hint: String, initial: String, w: Dp, h: Dp, onCancel: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(initial, androidx.compose.ui.text.TextRange(initial.length))) }
    val req = remember { FocusRequester() }
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { delay(150); runCatching { req.requestFocus() }; kb?.show() }
    Box(Modifier.fillMaxSize().background(Ds.Scrim), contentAlignment = Alignment.TopCenter) {
        val shape = RoundedCornerShape(w.u(Ds.RCard))
        Column(Modifier.padding(top = h * 0.14f).width(w * 0.5f).clip(shape).background(Ds.Surface).border(w * 0.0005f, Ds.Hairline, shape)
            .padding(w * 0.02f), verticalArrangement = Arrangement.spacedBy(w * 0.01f)) {
            BasicText(title.uppercase(), style = TextStyle(color = Color.White.copy(alpha = 0.5f), fontSize = w.ty(Ds.Caption),
                fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(w.u(Ds.RField))).background(Color.White.copy(alpha = 0.1f))
                .padding(horizontal = w * 0.012f, vertical = w * 0.009f)) {
                androidx.compose.foundation.text.BasicTextField(
                    value = text, onValueChange = { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(req),
                    textStyle = TextStyle(color = Color.White, fontSize = w.ty(Ds.Headline), fontWeight = FontWeight.Medium),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone(text.text) }),
                )
            }
            BasicText(hint, style = TextStyle(color = Color.White.copy(alpha = 0.6f), fontSize = w.ty(Ds.Footnote)))
            Row(Modifier.padding(top = w.u(Ds.S2)), horizontalArrangement = Arrangement.spacedBy(w.u(Ds.S3))) {
                PillButton("Cancel", w, primary = false, onClick = onCancel)
                PillButton("Save", w, onClick = { onDone(text.text) })
            }
        }
    }
}

/** The one button style: a full pill. Primary is solid white with dark text; secondary is glass and turns white on focus. */
@Composable
internal fun PillButton(
    label: String, w: Dp, modifier: Modifier = Modifier, primary: Boolean = true, icon: ImageVector? = null,
    onFocus: (Boolean) -> Unit = {}, keys: Modifier = Modifier, onClick: () -> Unit,
) {
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) 1.08f else 1f, Snap, label = "pill")
    val light = primary || f
    val pill = RoundedCornerShape(50)
    Box(modifier.graphicsLayer {
            scaleX = sc; scaleY = sc
        }
        .clip(pill)
        .background(if (light) Color.White else Color.White.copy(alpha = 0.18f))
        .onFocusChanged { f = it.isFocused; onFocus(it.isFocused) }
        .then(keys)
        .okClick(onClick)
        .padding(horizontal = w.u(Ds.S5 + Ds.S1), vertical = w.u(Ds.S3 * 0.9f)),
        contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { LIcon(icon, if (light) Color.Black else Color.White, w.u(Ds.Body)); Spacer(Modifier.width(w.u(Ds.S2))) }
            BasicText(label, style = TextStyle(color = if (light) Color.Black else Color.White,
                fontSize = w.ty(Ds.Body), fontWeight = FontWeight.SemiBold), maxLines = 1)
        }
    }
}

@Composable
private fun HeroButton(
    modifier: Modifier, w: Dp, label: String, count: Int, index: Int,
    onFocus: (Boolean) -> Unit, onStep: (Int) -> Unit, onOpen: () -> Unit,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        PillButton(label, w, icon = Lucide.Play, onFocus = onFocus, onClick = onOpen, keys = Modifier.onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.nativeKeyEvent.keyCode) {
                AKeyEvent.KEYCODE_DPAD_RIGHT -> if (count > 1) { onStep(1); true } else false
                AKeyEvent.KEYCODE_DPAD_LEFT -> if (count > 1) { onStep(-1); true } else false
                else -> false
            }
        })
        if (count > 1) {
            Spacer(Modifier.width(w.u(Ds.S6)))
            Row(horizontalArrangement = Arrangement.spacedBy(w.u(Ds.S2))) {
                repeat(count) { i ->
                    Box(Modifier.size(w.u(0.0055f)).clip(CircleShape)
                        .background(Color.White.copy(alpha = if (i == index) 0.95f else 0.3f)))
                }
            }
        }
    }
}

@Composable
private fun Clock(w: Dp) {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(10_000) } }
    val fmt = remember { SimpleDateFormat("h:mm", Locale.getDefault()) }
    BasicText(fmt.format(now), style = TextStyle(color = Color.White.copy(alpha = 0.85f),
        fontSize = w.ty(Ds.Title), fontWeight = FontWeight.Medium))
}

@Composable
private fun Shelf(
    apps: List<AppEntry>, tileW: Dp, w: Dp, h: Dp,
    reqFor: (String) -> FocusRequester, onFocus: (AppEntry?, Int) -> Unit, onMenu: (AppEntry, Rect) -> Unit, ctx: Context,
    movingPkg: String? = null,
) {
    // Fixed slots (no horizontal scrolling): large blocks, always in view. key() keeps each tile's state with its app
    // when the order changes.
    Row(Modifier.padding(horizontal = w * 0.05f, vertical = h * 0.03f), horizontalArrangement = Arrangement.spacedBy(tileW * 0.09f)) {
        apps.forEach { app ->
            key(app.pkg) { Tile(app, tileW, reqFor(app.pkg), { a -> onFocus(a, 0) }, { r -> onMenu(app, r) }, moving = app.pkg == movingPkg) { launch(ctx, app.intent) } }
        }
    }
}

/** Lower rows: same columns as the shelf, so everything lines up. */
@Composable
private fun GridRow(
    apps: List<AppEntry>, tileW: Dp, w: Dp, h: Dp, row: Int,
    reqFor: (String) -> FocusRequester, onFocus: (AppEntry?, Int) -> Unit, onMenu: (AppEntry, Rect) -> Unit, ctx: Context,
) {
    Row(Modifier.padding(horizontal = w * 0.05f, vertical = h * 0.03f), horizontalArrangement = Arrangement.spacedBy(tileW * 0.09f)) {
        apps.forEach { app ->
            key(app.pkg) { Tile(app, tileW, reqFor(app.pkg), { a -> onFocus(a, row) }, { r -> onMenu(app, r) }) { launch(ctx, app.intent) } }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(app: AppEntry, tileW: Dp, req: FocusRequester, onFocus: (AppEntry?) -> Unit, onLongClick: (Rect) -> Unit, moving: Boolean = false, onClick: () -> Unit) {
    val view = LocalView.current
    var hasFocus by remember { mutableStateOf(false) }
    var longFired by remember { mutableStateOf(false) }
    val downSeen = remember { booleanArrayOf(false) }      // a key-up only counts if this tile saw the matching key-down
    val bounds = remember { arrayOf(Rect.Zero) }            // where this tile is on screen, for the anchored menu
    val scale by animateFloatAsState(if (moving) 1.24f else if (hasFocus) 1.14f else 1f, Snap, label = "scale")
    val lift by animateFloatAsState(if (hasFocus) 1f else 0f, spring(stiffness = Spring.StiffnessMedium), label = "lift")
    val shape = RoundedCornerShape(tileW * 0.07f)
    val tileH = tileW * 9f / 16f

    Column(Modifier.width(tileW).zIndex(if (hasFocus) 1f else 0f), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.height(tileH).fillMaxWidth()
                .graphicsLayer {
                    scaleX = scale; scaleY = scale
                    translationY = -lift * tileH.toPx() * 0.04f
                    shadowElevation = lift * 48f
                    this.shape = shape; clip = false
                    ambientShadowColor = app.accent; spotShadowColor = app.accent
                }
                .clip(shape)
                .background(if (app.art == null) app.accent else app.accent.copy(alpha = 0.35f).compositeOverBlack())
                .then(if (moving) Modifier.border(tileW * 0.014f, Color.White, shape) else Modifier)
                .onGloballyPositioned { bounds[0] = it.boundsInRoot() }
                .focusRequester(req)
                .onFocusChanged { hasFocus = it.isFocused; if (it.isFocused) { onFocus(app); view.playSoundEffect(android.view.SoundEffectConstants.NAVIGATION_RIGHT) } }
                .onPreviewKeyEvent { e ->
                    // OK on the remote: swallow the key-down so the default clickable can't drop focus on this OS,
                    // launch on key-up, and treat a held key (repeats) or Menu as "customise this tile".
                    val k = e.nativeKeyEvent
                    val isOk = k.keyCode == AKeyEvent.KEYCODE_DPAD_CENTER || k.keyCode == AKeyEvent.KEYCODE_ENTER ||
                        k.keyCode == AKeyEvent.KEYCODE_NUMPAD_ENTER
                    when {
                        k.keyCode == AKeyEvent.KEYCODE_MENU && e.type == KeyEventType.KeyDown -> { onLongClick(bounds[0]); true }
                        isOk && e.type == KeyEventType.KeyDown -> {
                            downSeen[0] = true
                            if ((k.isLongPress || k.repeatCount > 0) && !longFired) { longFired = true; onLongClick(bounds[0]) }
                            true
                        }
                        isOk && e.type == KeyEventType.KeyUp -> {
                            // A stray key-up (e.g. the release of the press that just picked a menu item) must never launch.
                            if (downSeen[0] && !longFired) onClick()
                            downSeen[0] = false; longFired = false
                            true
                        }
                        else -> false
                    }
                }
                .focusable()
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (app.art != null) {
                Image(app.art, null, Modifier.fillMaxSize().then(if (app.isBanner) Modifier else Modifier.padding(tileH * 0.14f)),
                    contentScale = if (app.isBanner) ContentScale.Crop else ContentScale.Fit)
            }
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = lift }
                .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent))))
            if (app.isNew) Box(Modifier.align(Alignment.TopStart).padding(tileH * 0.08f).clip(RoundedCornerShape(50))
                .background(Color(0xFF0A84FF)).padding(horizontal = tileW * 0.05f, vertical = tileW * 0.014f)) {
                BasicText("NEW", style = TextStyle(color = Color.White, fontSize = (tileW.value * 0.062f).sp,
                    fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp))
            }
        }
        Spacer(Modifier.height(tileH * 0.14f))
        BasicText(app.label, Modifier.graphicsLayer { alpha = lift; translationY = (1 - lift) * -8f },
            style = TextStyle(color = Color.White, fontSize = (tileW.value * 0.085f).sp, fontWeight = FontWeight.Medium),
            maxLines = 1)
    }
}

private fun Color.compositeOverBlack(): Color = Color(red * alpha, green * alpha, blue * alpha, 1f)
