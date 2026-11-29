package com.example.outline

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.session.MediaController
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val CardBg = Color(0xFF161616)
private val CardBorder = Color(0xFF5A5A5A)
private val Light = Color(0xFFF2F2F2)

class LockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        enableEdgeToEdge()
        setContent { LockScreen(onUnlock = ::unlock) }
    }

    private fun unlock() {
        val km = getSystemService(KeyguardManager::class.java)
        if (!km.isKeyguardLocked) { finish(); return }
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { finish() }
        })
    }
}

private fun Modifier.swipeUp(onSwipe: () -> Unit): Modifier = pointerInput(Unit) {
    var total = 0f
    detectVerticalDragGestures(
        onDragStart = { total = 0f },
        onDragEnd = { if (total < -100f) onSwipe() },
        onDragCancel = {},
        onVerticalDrag = { _, dy -> total += dy }
    )
}

private fun setTorch(ctx: Context, on: Boolean) {
    try {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return
        cm.setTorchMode(id, on)
    } catch (e: Exception) { }
}

private fun openCamera(ctx: Context) {
    try {
        ctx.startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        try {
            ctx.startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e2: Exception) { }
    }
}

/** Each character is white on the black half and black on the white half. */
@Composable
fun SplitText(text: String, size: TextUnit, weight: FontWeight, half: Float) {
    Row {
        text.forEachIndexed { i, ch ->
            var cx by remember(i) { mutableFloatStateOf(0f) }
            Text(
                ch.toString(), fontSize = size, fontWeight = weight,
                color = if (cx < half) Color.White else Color.Black,
                modifier = Modifier.onGloballyPositioned { val r = it.boundsInRoot(); cx = (r.left + r.right) / 2f }
            )
        }
    }
}

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalDateTime.now(); delay(1000) } }
    val half = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.toPx() } / 2f

    var torch by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val cb = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { torch = enabled }
        }
        cm.registerTorchCallback(cb, null)
        onDispose { cm.unregisterTorchCallback(cb) }
    }

    val notifs by MediaState.notifs
    val mediaTitle by MediaState.title
    val playing by MediaState.playing
    val tc = MediaState.controller?.transportControls

    Box(
        Modifier.fillMaxSize()
            .background(Brush.horizontalGradient(0f to Color.Black, 0.47f to Color.Black, 0.53f to Color.White, 1f to Color.White))
            .swipeUp(onUnlock)
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 20.dp)) {
            Spacer(Modifier.height(40.dp))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                SplitText(now.format(DateTimeFormatter.ofPattern("h:mm")), 104.sp, FontWeight.Light, half)
                SplitText(now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), 14.sp, FontWeight.Normal, half)
            }
            Spacer(Modifier.height(32.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { notifs.forEach { NotifCard(it) } }
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                SplitText("Swipe up to unlock", 12.sp, FontWeight.Normal, half)
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ShortcutButton(Icons.Outlined.FlashlightOn, "Flashlight", torch) { setTorch(ctx, !torch) }
                mediaTitle?.let { LockMedia(it, playing, tc) }
                ShortcutButton(Icons.Outlined.CameraAlt, "Camera", false) { openCamera(ctx) }
            }
        }
    }
}

@Composable
fun ShortcutButton(icon: ImageVector, desc: String, active: Boolean, onSwipe: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier.size(56.dp).clip(shape).background(if (active) Light else CardBg)
            .border(1.5.dp, Color(0xFF8A8A8A), shape).swipeUp(onSwipe),
        contentAlignment = Alignment.Center
    ) { Icon(icon, desc, tint = if (active) CardBg else Light, modifier = Modifier.size(28.dp)) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LockMedia(title: String, playing: Boolean, tc: MediaController.TransportControls?) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.width(190.dp).background(CardBg, shape).border(1.dp, CardBorder, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text("Music", color = Color(0xFFC8C8C8), fontSize = 11.sp)
        Text(title, color = Light, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, modifier = Modifier.basicMarquee())
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.SkipPrevious, "Previous", tint = Light, modifier = Modifier.size(34.dp).clickable { tc?.skipToPrevious() }.padding(7.dp))
            Box(Modifier.size(38.dp).border(1.5.dp, Light, RoundedCornerShape(13.dp)).clickable { if (playing) tc?.pause() else tc?.play() }, contentAlignment = Alignment.Center) {
                Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (playing) "Pause" else "Play", tint = Light)
            }
            Icon(Icons.Outlined.SkipNext, "Next", tint = Light, modifier = Modifier.size(34.dp).clickable { tc?.skipToNext() }.padding(7.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NotifCard(n: Notif) {
    val ctx = LocalContext.current
    val label = remember(n.pkg) {
        try { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(n.pkg, 0)).toString() }
        catch (e: Exception) { n.pkg }
    }
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().background(CardBg, shape).border(1.dp, CardBorder, shape).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlineIcon(n.pkg, Light, 32.dp, label)
        Column(Modifier.weight(1f)) {
            Text(label, color = Light, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(
                listOf(n.title, n.text).filter { it.isNotBlank() }.joinToString(" — "),
                color = Color(0xFFC8C8C8), fontSize = 13.sp, maxLines = 1, softWrap = false,
                modifier = Modifier.basicMarquee()
            )
        }
    }
}
