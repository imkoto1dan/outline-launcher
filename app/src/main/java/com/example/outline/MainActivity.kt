package com.example.outline

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val Black = Color(0xFF0B0B0C)
private val Paper = Color(0xFFF5F5F2)
private val Ink = Color(0xFFEDEDED)

/** Bumped every time the launcher comes back to the front, so permission checks refresh. */
private val tick = mutableIntStateOf(0)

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
    }
}

@Composable
fun Home() {
    val ctx = LocalContext.current
    val apps = remember { loadApps(ctx) }
    var query by remember { mutableStateOf("") }
    val shown = remember(apps, query) {
        if (query.isBlank()) apps else apps.filter { it.label.contains(query.trim(), ignoreCase = true) }
    }
    fun launch(pkg: String) { ctx.packageManager.getLaunchIntentForPackage(pkg)?.let(ctx::startActivity) }

    Row(Modifier.fillMaxSize()) {
        AppList(shown, Modifier.weight(1f).fillMaxHeight().background(Black), ::launch)
        Widgets(
            Modifier.weight(1f).fillMaxHeight().background(Paper),
            query, { query = it },
            { shown.firstOrNull()?.let { launch(it.pkg); query = "" } }
        )
    }
}

@Composable
fun AppList(apps: List<AppItem>, modifier: Modifier, onLaunch: (String) -> Unit) {
    LazyColumn(
        modifier = modifier.statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 12.dp, top = 48.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(apps, key = { it.pkg }) { app ->
            Row(
                Modifier.fillMaxWidth().height(52.dp).clickable { onLaunch(app.pkg) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlineIcon(app.pkg, Ink, 38.dp, app.label)
                Text(app.label, color = Ink, fontSize = 17.sp, maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Widgets(modifier: Modifier, query: String, onQuery: (String) -> Unit, onGo: () -> Unit) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalDateTime.now(); delay(1000) } }

    Column(
        modifier.statusBarsPadding().navigationBarsPadding().imePadding()
            .padding(start = 20.dp, end = 20.dp, top = 48.dp, bottom = 16.dp)
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(28.dp)
        ) {
            // Long-press the clock to preview the lock screen
            Column(Modifier.combinedClickable(onClick = {}, onLongClick = {
                ctx.startActivity(Intent(ctx, LockActivity::class.java))
            })) {
                Text(now.format(DateTimeFormatter.ofPattern("h:mm")), color = Black, fontSize = 52.sp, fontWeight = FontWeight.Light)
                Text(now.format(DateTimeFormatter.ofPattern("EEEE, MMM d")), color = Black.copy(alpha = .7f), fontSize = 14.sp)
            }
            MonthGrid(now)
            NotesCard()
            MediaCard()
            SetupLink()
        }
        Spacer(Modifier.height(12.dp))
        SearchPill(query, onQuery, onGo)
    }
}

@Composable
fun SearchPill(query: String, onQuery: (String) -> Unit, onGo: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(44.dp).border(1.5.dp, Black, RoundedCornerShape(22.dp)).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(Icons.Outlined.Search, null, tint = Black, modifier = Modifier.size(18.dp))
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
    tick.intValue
    if (!Settings.canDrawOverlays(ctx)) {
        Text(
            "Enable lock screen", color = Black, fontSize = 13.sp,
            modifier = Modifier.clickable {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
            }
        )
    }
}

@Composable
fun MonthGrid(now: LocalDateTime) {
    val ym = YearMonth.from(now)
    val lead = ym.atDay(1).dayOfWeek.value % 7 // Sunday-first
    val cells = List(lead) { 0 } + (1..ym.lengthOfMonth()).toList()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(now.format(DateTimeFormatter.ofPattern("MMMM")), color = Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Row { "SMTWTFS".forEach { Text("$it", Modifier.weight(1f), color = Black.copy(alpha = .6f), fontSize = 11.sp, textAlign = TextAlign.Center) } }
        cells.chunked(7).forEach { week ->
            Row {
                for (i in 0 until 7) {
                    val day = week.getOrNull(i) ?: 0
                    val today = day == now.dayOfMonth
                    Box(
                        Modifier.weight(1f).height(22.dp).clip(CircleShape).background(if (today) Black else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) { if (day > 0) Text("$day", color = if (today) Paper else Black, fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
fun NotesCard() {
    val prefs = LocalContext.current.getSharedPreferences("outline", Context.MODE_PRIVATE)
    var note by remember { mutableStateOf(prefs.getString("note", "") ?: "") }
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
                onValueChange = { note = it; prefs.edit().putString("note", it).apply() },
                textStyle = TextStyle(color = Black, fontSize = 13.sp),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaCard() {
    val ctx = LocalContext.current
    tick.intValue
    val enabled = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
    val title by MediaState.title
    val playing by MediaState.playing

    if (!enabled) {
        Text(
            "Enable media controls", color = Black, fontSize = 13.sp,
            modifier = Modifier.clickable { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        )
        return
    }
    val t = title ?: return
    val tc = MediaState.controller?.transportControls
    Column(
        Modifier.fillMaxWidth().border(1.5.dp, Black, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text("Music", color = Black.copy(alpha = .7f), fontSize = 11.sp)
        Text(t, color = Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, modifier = Modifier.basicMarquee())
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.SkipPrevious, "Previous", tint = Black, modifier = Modifier.size(36.dp).clickable { tc?.skipToPrevious() }.padding(7.dp))
            Box(Modifier.size(40.dp).border(1.5.dp, Black, RoundedCornerShape(14.dp)).clickable { if (playing) tc?.pause() else tc?.play() }, contentAlignment = Alignment.Center) {
                Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (playing) "Pause" else "Play", tint = Black)
            }
            Icon(Icons.Outlined.SkipNext, "Next", tint = Black, modifier = Modifier.size(36.dp).clickable { tc?.skipToNext() }.padding(7.dp))
        }
    }
}
