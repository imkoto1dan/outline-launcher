package com.example.outline

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.os.Bundle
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val Black = Color(0xFF0B0B0C)
private val Paper = Color(0xFFF5F5F2)
private val Ink = Color(0xFFEDEDED)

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
}

@Composable
fun Home() {
    Row(Modifier.fillMaxSize()) {
        AppList(Modifier.weight(1f).fillMaxHeight().background(Black))
        Widgets(Modifier.weight(1f).fillMaxHeight().background(Paper))
    }
}

@Composable
fun AppList(modifier: Modifier) {
    val ctx = LocalContext.current
    val apps = remember { loadApps(ctx) }
    LazyColumn(
        modifier = modifier.statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 12.dp, top = 48.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(apps, key = { it.pkg }) { app ->
            Row(
                Modifier.fillMaxWidth().height(52.dp).clickable {
                    ctx.packageManager.getLaunchIntentForPackage(app.pkg)?.let(ctx::startActivity)
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlineIcon(app.pkg, Ink, 38.dp)
                Text(app.label, color = Ink, fontSize = 17.sp, maxLines = 1)
            }
        }
    }
}

@Composable
fun Widgets(modifier: Modifier) {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalDateTime.now(); delay(1000) } }

    Column(
        modifier.statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 48.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        Column { // 12-hour clock
            Text(now.format(DateTimeFormatter.ofPattern("h:mm")), color = Black, fontSize = 52.sp, fontWeight = FontWeight.Light)
            Text(now.format(DateTimeFormatter.ofPattern("EEEE, MMM d")), color = Black.copy(alpha = .7f), fontSize = 14.sp)
        }
        MonthGrid(now)
        NotesCard()
        MediaCard()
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
