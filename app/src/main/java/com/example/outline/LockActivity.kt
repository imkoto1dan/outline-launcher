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
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val CardBg = Color(0xFF161616)
private val CardBorder = Color(0xFF5A5A5A)
private val Light = Color(0xFFF2F2F2)
private val Dim = Color(0xFFC8C8C8)

class LockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        enableEdgeToEdge()
        setContent { LockScreen(onUnlock = ::unlock) }
    }

    private fun unlock(onFail: () -> Unit) {
        val km = getSystemService(KeyguardManager::class.java)
        if (!km.isKeyguardLocked) { finish(); return }
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { finish() }
            override fun onDismissCancelled() { onFail() }
            override fun onDismissError() { onFail() }
        })
    }
}

/** Drag up: the view follows the finger, springs back on release, and fires [onTrigger] if pulled far enough. */
private fun Modifier.lift(
    y: Animatable<Float, AnimationVector1D>, scope: CoroutineScope,
    limit: Float, threshold: Float, onTrigger: () -> Unit
): Modifier = pointerInput(Unit) {
    detectVerticalDragGestures(
        onDragStart = { scope.launch { y.stop() } },
        onDragEnd = {
            if (y.value < -threshold) onTrigger()
            scope.launch { y.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)) }
        },
        onDragCancel = { scope.launch { y.animateTo(0f) } },
        onVerticalDrag = { change, dy ->
            change.consume()
            scope.launch { y.snapTo((y.value + dy).coerceIn(-limit, 0f)) }
        }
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

private fun appLabel(ctx: Context, pkg: String): String = try {
    ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
} catch (e: Exception) { pkg }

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
fun LockClock(half: Float) {
    var time by remember { mutableStateOf("") }
    var date by remember { mutableStateOf("") }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Only ticks while the screen is showing, and only once a minute
    LaunchedEffect(lifecycle) {
        val tf = DateTimeFormatter.ofPattern("h:mm")
        val df = DateTimeFormatter.ofPattern("EEEE, MMMM d")
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val n = LocalDateTime.now()
                time = n.format(tf); date = n.format(df)
                delay(60_000L - System.currentTimeMillis() % 60_000L + 20L)
            }
        }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        SplitText(time, 104.sp, FontWeight.Light, half)
        SplitText(date, 14.sp, FontWeight.Normal, half)
    }
}

@Composable
fun LockScreen(onUnlock: (() -> Unit) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val cfg = LocalConfiguration.current
    val half = with(density) { cfg.screenWidthDp.dp.toPx() } / 2f
    val screenH = with(density) { cfg.screenHeightDp.dp.toPx() }
    val limit = with(density) { 70.dp.toPx() }
    val threshold = with(density) { 40.dp.toPx() }

    // Whole screen slides up with the finger
    val lockY = remember { Animatable(0f) }
    // Staggered entrance
    val a1 = remember { Animatable(0f) }
    val a2 = remember { Animatable(0f) }
    val a3 = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { a1.animateTo(1f, tween(450)) }
        launch { delay(120); a2.animateTo(1f, tween(450)) }
        launch { delay(240); a3.animateTo(1f, tween(450)) }
        MediaState.listener?.reload()
    }
    // Little bobbing hint on "Swipe up to unlock"
    val inf = rememberInfiniteTransition(label = "hint")
    val bob by inf.animateFloat(0f, -10f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob")

    var torch by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val cb = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { torch = enabled }
        }
        cm.registerTorchCallback(cb, null)
        onDispose { cm.unregisterTorchCallback(cb) }
    }
    val torchY = remember { Animatable(0f) }
    val camY = remember { Animatable(0f) }

    val notifs by MediaState.notifs
    val mediaTitle by MediaState.title
    val playing by MediaState.playing
    val tc = MediaState.controller?.transportControls
    val mediaEnabled = remember { NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName) }
    var muteTarget by remember { mutableStateOf<Notif?>(null) }

    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { scope.launch { lockY.stop() } },
                    onDragEnd = {
                        scope.launch {
                            if (lockY.value < -screenH * 0.15f) {
                                lockY.animateTo(-screenH, tween(200))
                                onUnlock { scope.launch { lockY.animateTo(0f, spring()) } }
                            } else lockY.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
                        }
                    },
                    onDragCancel = { scope.launch { lockY.animateTo(0f, spring()) } },
                    onVerticalDrag = { change, dy ->
                        change.consume()
                        scope.launch { lockY.snapTo((lockY.value + dy).coerceIn(-screenH, 0f)) }
                    }
                )
            }
            .graphicsLayer {
                translationY = lockY.value
                alpha = (1f + lockY.value / screenH).coerceIn(0f, 1f)
            }
            .background(Brush.horizontalGradient(0f to Color.Black, 0.47f to Color.Black, 0.53f to Color.White, 1f to Color.White))
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 20.dp)) {
            Spacer(Modifier.height(40.dp))
            Box(Modifier.graphicsLayer { alpha = a1.value; translationY = (1f - a1.value) * -60f }) { LockClock(half) }
            Spacer(Modifier.height(32.dp))
            Column(
                Modifier.graphicsLayer { alpha = a2.value; translationY = (1f - a2.value) * 60f },
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                notifs.forEach { n ->
                    key(n.key) {
                        SwipeNotif(n, scope,
                            onDismiss = { MediaState.listener?.dismiss(it.key) },
                            onMute = { muteTarget = it })
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.fillMaxWidth().graphicsLayer { alpha = a3.value; translationY = bob },
                contentAlignment = Alignment.Center
            ) { SplitText("Swipe up to unlock", 12.sp, FontWeight.Normal, half) }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                    .graphicsLayer { alpha = a3.value; translationY = (1f - a3.value) * 80f },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ShortcutButton(Icons.Outlined.FlashlightOn, "Flashlight", torch, torchY, scope, limit, threshold) { setTorch(ctx, !torch) }
                LockMedia(mediaTitle, mediaEnabled, playing, tc)
                ShortcutButton(Icons.Outlined.CameraAlt, "Camera", false, camY, scope, limit, threshold) { openCamera(ctx) }
            }
        }

        muteTarget?.let { n ->
            Box(
                Modifier.fillMaxSize().background(Color(0xAA000000)).clickable { muteTarget = null },
                contentAlignment = Alignment.Center
            ) {
                val shape = RoundedCornerShape(22.dp)
                Column(
                    Modifier.width(260.dp).background(CardBg, shape).border(1.dp, CardBorder, shape).clickable { }.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Mute ${appLabel(ctx, n.pkg)} for…", color = Light, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    listOf("15 minutes" to 15 * 60_000L, "1 hour" to 3_600_000L, "8 hours" to 8 * 3_600_000L, "24 hours" to 24 * 3_600_000L)
                        .forEach { (name, ms) ->
                            Text(
                                name, color = Light, fontSize = 14.sp,
                                modifier = Modifier.fillMaxWidth().border(1.dp, CardBorder, RoundedCornerShape(14.dp))
                                    .clickable { MediaState.listener?.mute(n.key, n.pkg, ms); muteTarget = null }
                                    .padding(12.dp)
                            )
                        }
                    Text("Cancel", color = Dim, fontSize = 13.sp, modifier = Modifier.clickable { muteTarget = null }.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
fun ShortcutButton(
    icon: ImageVector, desc: String, active: Boolean,
    y: Animatable<Float, AnimationVector1D>, scope: CoroutineScope,
    limit: Float, threshold: Float, onTrigger: () -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    val bg by animateColorAsState(if (active) Light else CardBg, tween(250), label = "bg")
    val tint by animateColorAsState(if (active) CardBg else Light, tween(250), label = "tint")
    Box(
        Modifier.lift(y, scope, limit, threshold, onTrigger)
            .graphicsLayer {
                translationY = y.value
                val s = 1f + (-y.value / limit) * 0.15f
                scaleX = s; scaleY = s
            }
            .size(56.dp).clip(shape).background(bg).border(1.5.dp, Color(0xFF8A8A8A), shape),
        contentAlignment = Alignment.Center
    ) { Icon(icon, desc, tint = tint, modifier = Modifier.size(28.dp)) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LockMedia(title: String?, enabled: Boolean, playing: Boolean, tc: MediaController.TransportControls?) {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(20.dp)
    val live = enabled && title != null
    val line = when {
        !enabled -> "Tap to enable media access"
        title == null -> "Nothing playing"
        else -> title
    }
    Column(
        Modifier.width(190.dp).background(CardBg, shape).border(1.dp, CardBorder, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text("Music", color = Dim, fontSize = 11.sp)
        Text(
            line, color = Light, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
            modifier = Modifier.basicMarquee().then(
                if (!enabled) Modifier.clickable {
                    ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } else Modifier
            )
        )
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().graphicsLayer { alpha = if (live) 1f else 0.35f },
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.SkipPrevious, "Previous", tint = Light, modifier = Modifier.size(34.dp).clickable(enabled = live) { tc?.skipToPrevious() }.padding(7.dp))
            Box(Modifier.size(38.dp).border(1.5.dp, Light, RoundedCornerShape(13.dp)).clickable(enabled = live) { if (playing) tc?.pause() else tc?.play() }, contentAlignment = Alignment.Center) {
                Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (playing) "Pause" else "Play", tint = Light)
            }
            Icon(Icons.Outlined.SkipNext, "Next", tint = Light, modifier = Modifier.size(34.dp).clickable(enabled = live) { tc?.skipToNext() }.padding(7.dp))
        }
    }
}

@Composable
fun RevealPill(text: String, icon: ImageVector) {
    Row(
        Modifier.background(CardBg, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, null, tint = Light, modifier = Modifier.size(16.dp))
        Text(text, color = Light, fontSize = 12.sp)
    }
}

/** Swipe left = dismiss, swipe right = mute (asks for how long). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SwipeNotif(n: Notif, scope: CoroutineScope, onDismiss: (Notif) -> Unit, onMute: (Notif) -> Unit) {
    val ctx = LocalContext.current
    val label = remember(n.pkg) { appLabel(ctx, n.pkg) }
    val x = remember { Animatable(0f) }
    var w by remember { mutableFloatStateOf(1f) }
    val shape = RoundedCornerShape(20.dp)

    Box(Modifier.fillMaxWidth().onSizeChanged { w = it.width.toFloat() }) {
        Box(Modifier.matchParentSize().padding(horizontal = 14.dp)) {
            if (x.value > 8f) Box(Modifier.align(Alignment.CenterStart)) { RevealPill("Mute", Icons.Outlined.NotificationsOff) }
            if (x.value < -8f) Box(Modifier.align(Alignment.CenterEnd)) { RevealPill("Dismiss", Icons.Outlined.Close) }
        }
        Row(
            Modifier
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { scope.launch { x.stop() } },
                        onDragEnd = {
                            scope.launch {
                                when {
                                    x.value < -w * 0.4f -> { x.animateTo(-w, tween(180)); onDismiss(n) }
                                    x.value > w * 0.4f -> { x.animateTo(0f, spring()); onMute(n) }
                                    else -> x.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
                                }
                            }
                        },
                        onDragCancel = { scope.launch { x.animateTo(0f, spring()) } },
                        onHorizontalDrag = { change, dx ->
                            change.consume()
                            scope.launch { x.snapTo(x.value + dx) }
                        }
                    )
                }
                .offset { IntOffset(x.value.roundToInt(), 0) }
                .fillMaxWidth().background(CardBg, shape).border(1.dp, CardBorder, shape)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlineIcon(n.pkg, Light, 32.dp, label)
            Column(Modifier.weight(1f)) {
                Text(label, color = Light, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(
                    listOf(n.title, n.text).filter { it.isNotBlank() }.joinToString(" — "),
                    color = Dim, fontSize = 13.sp, maxLines = 1, softWrap = false,
                    modifier = Modifier.basicMarquee()
                )
            }
        }
    }
}
