package com.example.outline

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.IntentFilter
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val Black = Color(0xFF0B0B0C)
private val Paper = Color(0xFFF5F5F2)
private val Ink = Color(0xFFEDEDED)

/** Bumped every time the launcher comes back to the front, so permission checks refresh. */
private val tick = mutableIntStateOf(0)

private const val DIVIDER = "__divider__"

data class AppItem(val label: String, val pkg: String)

fun loadApps(ctx: Context): List<AppItem> {
    val pm = ctx.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .map { AppItem(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        .filter { it.pkg != ctx.packageName }
        .distinctBy { it.pkg }
        .sortedBy { it.label.lowercase() }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Home() }
    }

    override fun onResume() {
        super.onResume()
        tick.intValue++
        if (Settings.canDrawOverlays(this)) {
            ContextCompat.startForegroundService(this, Intent(this, LockService::class.java))
        }
        // After an update the system sometimes forgets to reconnect the listener
        if (NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)) {
            try {
                NotificationListenerService.requestRebind(ComponentName(this, MediaListener::class.java))
            } catch (e: Exception) { }
        }
    }
}

@Composable
fun Home() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("outline", Context.MODE_PRIVATE) }
    var apps by remember { mutableStateOf<List<AppItem>>(emptyList()) }

    // Only rebuild the app list when an app is installed, removed or changed
    var pkgTick by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { pkgTick++ }
        }
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED); addDataScheme("package")
        }
        ContextCompat.registerReceiver(ctx, r, f, ContextCompat.RECEIVER_EXPORTED)
        onDispose { ctx.unregisterReceiver(r) }
    }
    LaunchedEffect(pkgTick) { apps = withContext(Dispatchers.Default) { loadApps(ctx) } }

    val styles = remember {
        mutableStateMapOf<String, Int>().apply {
            prefs.all.forEach { (k, v) -> if (k.startsWith("style:") && v is Int) put(k.removePrefix("style:"), v) }
        }
    }

    // Draw all icons in the background once, so scrolling is smooth
    val px = with(LocalDensity.current) { 38.dp.roundToPx() }
    LaunchedEffect(apps) {
        val work = apps.map { Triple(it.pkg, it.label, styles[it.pkg] ?: 0) }
        withContext(Dispatchers.Default) {
            work.forEach { (pkg, label, style) -> IconCache.load(ctx, pkg, label, px, Ink.toArgb(), style) }
        }
    }

    // Pinned apps, hidden apps and settings
    var favs by remember { mutableStateOf(prefs.getStringSet("fav", emptySet()).orEmpty().toSet()) }
    var hidden by remember { mutableStateOf(prefs.getStringSet("hidden", emptySet()).orEmpty().toSet()) }
    var swap by remember { mutableStateOf(prefs.getBoolean("swap", false)) }
    var showBattery by remember { mutableStateOf(prefs.getBoolean("battery", true)) }
    var showHidden by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    fun saveSet(key: String, s: Set<String>) { prefs.edit().putStringSet(key, HashSet(s)).apply() }

    var query by remember { mutableStateOf("") }
    val shown = remember(apps, query, favs, hidden, showHidden) {
        if (query.isNotBlank()) {
            // Searching also finds hidden apps
            apps.filter { it.label.contains(query.trim(), ignoreCase = true) }
        } else {
            val visible = apps.filter { showHidden || it.pkg !in hidden }
            val pinned = visible.filter { it.pkg in favs }
            val rest = visible.filter { it.pkg !in favs }
            if (pinned.isNotEmpty() && rest.isNotEmpty()) pinned + AppItem("", DIVIDER) + rest else pinned + rest
        }
    }
    fun launch(pkg: String) { ctx.packageManager.getLaunchIntentForPackage(pkg)?.let(ctx::startActivity) }

    val listPane: @Composable RowScope.() -> Unit = {
        AppList(
            shown, styles, favs, hidden,
            Modifier.weight(1f).fillMaxHeight().background(Black), ::launch,
            { pkg, style -> prefs.edit().putInt("style:$pkg", style).apply(); styles[pkg] = style },
            { pkg -> favs = if (pkg in favs) favs - pkg else favs + pkg; saveSet("fav", favs) },
            { pkg -> hidden = if (pkg in hidden) hidden - pkg else hidden + pkg; saveSet("hidden", hidden) }
        )
    }
    val widgetPane: @Composable RowScope.() -> Unit = {
        Widgets(
            Modifier.weight(1f).fillMaxHeight().background(Paper),
            query, { query = it },
            { shown.firstOrNull { it.pkg != DIVIDER }?.let { launch(it.pkg); query = "" } },
            showBattery, { settingsOpen = true }
        )
    }
    Row(Modifier.fillMaxSize()) {
        if (swap) { widgetPane(); listPane() } else { listPane(); widgetPane() }
    }

    if (settingsOpen) {
        Dialog(onDismissRequest = { settingsOpen = false }) {
            Column(
                Modifier.background(Paper, RoundedCornerShape(22.dp)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Settings", color = Black, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                SettingRow("Swap sides", swap) { swap = it; prefs.edit().putBoolean("swap", it).apply() }
                SettingRow("Battery widget", showBattery) { showBattery = it; prefs.edit().putBoolean("battery", it).apply() }
                SettingRow("Show hidden apps (${hidden.size})", showHidden) { showHidden = it }
            }
        }
    }
}

@Composable
fun SettingRow(text: String, on: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().border(1.5.dp, Black, RoundedCornerShape(14.dp)).clickable { onToggle(!on) }.padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text, color = Black, fontSize = 15.sp)
        Text(if (on) "On" else "Off", color = Black, fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
fun MenuItem(text: String, bold: Boolean = false, onClick: () -> Unit) {
    Text(
        text, color = Black, fontSize = 15.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier.fillMaxWidth().border(1.5.dp, Black, RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(12.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppList(
    apps: List<AppItem>, styles: Map<String, Int>, favs: Set<String>, hidden: Set<String>, modifier: Modifier,
    onLaunch: (String) -> Unit, onStyle: (String, Int) -> Unit,
    onToggleFav: (String) -> Unit, onToggleHidden: (String) -> Unit
) {
    val ctx = LocalContext.current
    val listState = rememberLazyListState()
    var menuApp by remember { mutableStateOf<AppItem?>(null) }

    Box(modifier.statusBarsPadding().navigationBarsPadding()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 26.dp, end = 12.dp, top = 48.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(apps, key = { it.pkg }) { app ->
                if (app.pkg == DIVIDER) {
                    Box(Modifier.fillMaxWidth().height(1.5.dp).background(Ink.copy(alpha = 0.25f)))
                } else {
                    Row(
                        Modifier.fillMaxWidth().height(52.dp)
                            .combinedClickable(onClick = { onLaunch(app.pkg) }, onLongClick = { menuApp = app }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        OutlineIcon(app.pkg, Ink, 38.dp, app.label, styles[app.pkg] ?: 0)
                        Text(app.label, color = Ink, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        FastScroller(listState, apps, Modifier.align(Alignment.CenterStart).padding(top = 48.dp, bottom = 24.dp))
    }

    menuApp?.let { app ->
        Dialog(onDismissRequest = { menuApp = null }) {
            Column(
                Modifier.background(Paper, RoundedCornerShape(22.dp)).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(app.label, color = Black, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                MenuItem(if (app.pkg in favs) "Unpin from top" else "Pin to top") { onToggleFav(app.pkg); menuApp = null }
                MenuItem(if (app.pkg in hidden) "Unhide" else "Hide") { onToggleHidden(app.pkg); menuApp = null }
                MenuItem("App info") {
                    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.pkg}")))
                    menuApp = null
                }
                MenuItem("Uninstall") {
                    ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.pkg}")))
                    menuApp = null
                }
                Text("Icon style", color = Black.copy(alpha = .7f), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                val current = styles[app.pkg] ?: 0
                listOf("Auto", "Solid shape", "Detail", "Outline", "Letter").forEachIndexed { i, name ->
                    MenuItem(name, bold = i == current) { onStyle(app.pkg, i); menuApp = null }
                }
            }
        }
    }
}

/** Thin scroll bar on the left edge. Drag it to jump through the list. */
@Composable
fun FastScroller(state: LazyListState, apps: List<AppItem>, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var dragging by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier.width(26.dp).fillMaxHeight()) {
        val trackPx = with(density) { maxHeight.toPx() }
        val total = apps.size
        val visible = state.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
        if (total > visible) {
            val thumbH = (trackPx * visible / total).coerceAtLeast(with(density) { 56.dp.toPx() }).coerceAtMost(trackPx)
            val frac = (state.firstVisibleItemIndex.toFloat() / (total - visible).coerceAtLeast(1)).coerceIn(0f, 1f)
            val top = frac * (trackPx - thumbH)
            val alpha by animateFloatAsState(if (dragging || state.isScrollInProgress) 0.95f else 0.3f, label = "sb")
            val w by animateDpAsState(if (dragging) 6.dp else 3.dp, label = "sbw")

            Box(
                Modifier.fillMaxSize().pointerInput(total) {
                    detectVerticalDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val f = (change.position.y / size.height).coerceIn(0f, 1f)
                            scope.launch { state.scrollToItem((f * (total - 1)).toInt()) }
                        }
                    )
                }
            )
            Box(
                Modifier.offset { IntOffset(6.dp.roundToPx(), top.roundToInt()) }
                    .width(w).height(with(density) { thumbH.toDp() })
                    .clip(RoundedCornerShape(3.dp)).background(Ink.copy(alpha = alpha))
            )
            if (dragging) {
                val letter = apps.getOrNull(state.firstVisibleItemIndex)?.label?.firstOrNull()?.uppercaseChar()?.toString() ?: ""
                Box(
                    Modifier.offset { IntOffset(34.dp.roundToPx(), (top + thumbH / 2 - 22.dp.toPx()).roundToInt()) }
                        .size(44.dp).background(Black, RoundedCornerShape(14.dp))
                        .border(1.5.dp, Ink, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) { Text(letter, color = Ink, fontSize = 20.sp) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Widgets(
    modifier: Modifier, query: String, onQuery: (String) -> Unit, onGo: () -> Unit,
    showBattery: Boolean, onSettings: () -> Unit
) {
    val ctx = LocalContext.current
    val today = remember(tick.intValue) { LocalDate.now() }

    Column(
        modifier.statusBarsPadding().navigationBarsPadding().imePadding()
            .padding(start = 20.dp, end = 20.dp, top = 48.dp, bottom = 16.dp)
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(28.dp)
        ) {
            Clock { ctx.startActivity(Intent(ctx, LockActivity::class.java)) }
            MonthGrid(today)
            NotesCard()
            MediaCard()
            if (showBattery) BatteryCard()
            SetupLink()
        }
        Spacer(Modifier.height(12.dp))
        SearchPill(query, onQuery, onGo, onSettings)
    }
}

/** Level and charging state. Only listens while the launcher is on screen. */
@Composable
fun BatteryCard() {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var level by remember { mutableIntStateOf(-1) }
    var charging by remember { mutableStateOf(false) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            fun update(i: Intent?) {
                if (i == null) return
                val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (l >= 0 && sc > 0) level = l * 100 / sc
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            }
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) { update(i) }
            }
            try {
                update(ContextCompat.registerReceiver(ctx, r, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_EXPORTED))
                awaitCancellation()
            } finally {
                ctx.unregisterReceiver(r)
            }
        }
    }
    if (level >= 0) {
        Column(
            Modifier.fillMaxWidth().border(1.5.dp, Black, RoundedCornerShape(18.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Text("Battery", color = Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                if (charging) Text("Charging", color = Black.copy(alpha = .7f), fontSize = 11.sp)
            }
            Text("$level%", color = Black, fontSize = 26.sp, fontWeight = FontWeight.Light)
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Black.copy(alpha = .15f))) {
                Box(Modifier.fillMaxWidth(level / 100f).fillMaxHeight().background(Black))
            }
        }
    }
}

/** Long-press the clock to preview the lock screen. Only this part redraws each second. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Clock(onLongPress: () -> Unit) {
    var time by remember { mutableStateOf("") }
    var date by remember { mutableStateOf("") }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Only ticks while the screen is showing, and only once a minute
    LaunchedEffect(lifecycle) {
        val tf = DateTimeFormatter.ofPattern("h:mm")
        val df = DateTimeFormatter.ofPattern("EEEE, MMM d")
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val n = LocalDateTime.now()
                time = n.format(tf); date = n.format(df)
                delay(60_000L - System.currentTimeMillis() % 60_000L + 20L)
            }
        }
    }
    Column(Modifier.combinedClickable(onClick = {}, onLongClick = onLongPress)) {
        Text(time, color = Black, fontSize = 52.sp, fontWeight = FontWeight.Light)
        Text(date, color = Black.copy(alpha = .7f), fontSize = 14.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchPill(query: String, onQuery: (String) -> Unit, onGo: () -> Unit, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(44.dp).border(1.5.dp, Black, RoundedCornerShape(22.dp)).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Long-press the search icon to open settings
        Icon(Icons.Outlined.Search, "Search", tint = Black, modifier = Modifier.combinedClickable(onClick = {}, onLongClick = onSettings).size(30.dp).padding(6.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Search", color = Black.copy(alpha = .7f), fontSize = 15.sp)
            BasicTextField(
                value = query, onValueChange = onQuery, singleLine = true,
                textStyle = TextStyle(color = Black, fontSize = 15.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onGo() }),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun SetupLink() {
    val ctx = LocalContext.current
    val canOverlay = remember(tick.intValue) { Settings.canDrawOverlays(ctx) }
    if (!canOverlay) {
        Text(
            "Enable lock screen", color = Black, fontSize = 13.sp,
            modifier = Modifier.clickable {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
            }
        )
    }
}

@Composable
fun MonthGrid(today: LocalDate) {
    val ym = YearMonth.from(today)
    val lead = ym.atDay(1).dayOfWeek.value % 7 // Sunday-first
    val cells = List(lead) { 0 } + (1..ym.lengthOfMonth()).toList()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(today.format(DateTimeFormatter.ofPattern("MMMM")), color = Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Row { "SMTWTFS".forEach { Text("$it", Modifier.weight(1f), color = Black.copy(alpha = .6f), fontSize = 11.sp, textAlign = TextAlign.Center) } }
        cells.chunked(7).forEach { week ->
            Row {
                for (i in 0 until 7) {
                    val day = week.getOrNull(i) ?: 0
                    val isToday = day == today.dayOfMonth
                    Box(
                        Modifier.weight(1f).height(22.dp).clip(CircleShape).background(if (isToday) Black else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) { if (day > 0) Text("$day", color = if (isToday) Paper else Black, fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
fun NotesCard() {
    val prefs = LocalContext.current.getSharedPreferences("outline", Context.MODE_PRIVATE)
    var note by remember { mutableStateOf(prefs.getString("note", "") ?: "") }
    // Save half a second after typing stops instead of on every key
    LaunchedEffect(note) { delay(500); prefs.edit().putString("note", note).apply() }
    Column(
        Modifier.fillMaxWidth().heightIn(min = 110.dp)
            .border(1.5.dp, Black, RoundedCornerShape(18.dp)).padding(14.dp)
    ) {
        Text("Notes", color = Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Box {
            if (note.isEmpty()) Text("Tap to write a note", color = Black.copy(alpha = .7f), fontSize = 13.sp)
            BasicTextField(
                value = note,
                onValueChange = { note = it },
                textStyle = TextStyle(color = Black, fontSize = 13.sp),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Always visible: shows what is playing, or tells you what is missing. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaCard() {
    val ctx = LocalContext.current
    val enabled = remember(tick.intValue) {
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
    }
    val title by MediaState.title
    val playing by MediaState.playing
    val tc = MediaState.controller?.transportControls
    val live = enabled && title != null
    val line = when {
        !enabled -> "Tap to enable media access"
        title == null -> "Nothing playing"
        else -> title.orEmpty()
    }
    Column(
        Modifier.fillMaxWidth().border(1.5.dp, Black, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text("Music", color = Black.copy(alpha = .7f), fontSize = 11.sp)
        Text(
            line, color = Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
            modifier = Modifier.basicMarquee().then(
                if (!enabled) Modifier.clickable { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } else Modifier
            )
        )
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().alpha(if (live) 1f else 0.35f),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.SkipPrevious, "Previous", tint = Black, modifier = Modifier.size(36.dp).clickable(enabled = live) { tc?.skipToPrevious() }.padding(7.dp))
            Box(Modifier.size(40.dp).border(1.5.dp, Black, RoundedCornerShape(14.dp)).clickable(enabled = live) { if (playing) tc?.pause() else tc?.play() }, contentAlignment = Alignment.Center) {
                Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (playing) "Pause" else "Play", tint = Black)
            }
            Icon(Icons.Outlined.SkipNext, "Next", tint = Black, modifier = Modifier.size(36.dp).clickable(enabled = live) { tc?.skipToNext() }.padding(7.dp))
        }
    }
}
