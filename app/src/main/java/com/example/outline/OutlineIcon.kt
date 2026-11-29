package com.example.outline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** Icon styles (can be picked per app with a long-press): 0 auto, 1 solid shape, 2 detail, 3 outline, 4 letter */
object IconCache {
    private val cache = LruCache<String, ImageBitmap>(500)
    fun key(pkg: String, px: Int, ink: Int, style: Int) = "$pkg|$px|$ink|$style"
    fun get(key: String): ImageBitmap? = cache.get(key)
    fun load(ctx: Context, pkg: String, label: String, px: Int, ink: Int, style: Int): ImageBitmap {
        val k = key(pkg, px, ink, style)
        return cache.get(k) ?: glyphBitmap(ctx, pkg, label, px, ink, style).also { cache.put(k, it) }
    }
}

/** The "safe" middle area of the squircle where the glyph is allowed to appear. */
private fun zone(px: Int): Rect {
    val i = (px * 0.2f).toInt()
    return Rect(i, i, px - i, px - i)
}

private fun fresh(d: Drawable): Drawable = d.constantState?.newDrawable()?.mutate() ?: d.mutate()

private fun render(d: Drawable, px: Int, size: Int): Bitmap {
    val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val off = (px - size) / 2
    d.setBounds(off, off, off + size, off + size)
    d.draw(Canvas(bmp))
    return bmp
}

private fun clipToZone(src: Bitmap, px: Int): Bitmap {
    val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    val r = px * 0.1f
    c.clipPath(Path().apply { addRoundRect(RectF(zone(px)), r, r, Path.Direction.CW) })
    c.drawBitmap(src, 0f, 0f, null)
    return out
}

private fun coverage(b: Bitmap, px: Int): Float {
    val z = zone(px)
    val w = z.width()
    val h = z.height()
    val a = IntArray(w * h)
    b.getPixels(a, 0, w, z.left, z.top, w, h)
    return a.count { (it ushr 24) > 40 }.toFloat() / a.size
}

private fun silhouette(layer: Drawable, px: Int, size: Int, ink: Int): Bitmap {
    val l = fresh(layer)
    l.colorFilter = PorterDuffColorFilter(ink, PorterDuff.Mode.SRC_IN)
    return clipToZone(render(l, px, size), px)
}

/** Draws the full icon and keeps only what differs from its background colour. */
private fun colorDiff(icon: Drawable, px: Int, ink: Int): Bitmap {
    val z = zone(px)
    val w = z.width()
    val h = z.height()
    val src = render(fresh(icon), px, w)
    val pix = IntArray(w * h)
    src.getPixels(pix, 0, w, z.left, z.top, w, h)
    val counts = HashMap<Int, Int>()
    val ring = 5
    for (y in 0 until h) for (x in 0 until w) {
        if (x >= ring && x < w - ring && y >= ring && y < h - ring) continue
        val p = pix[y * w + x]
        if ((p ushr 24) < 200) continue
        val k = ((((p shr 16) and 255) shr 3) shl 10) or ((((p shr 8) and 255) shr 3) shl 5) or ((p and 255) shr 3)
        counts[k] = (counts[k] ?: 0) + 1
    }
    val out = IntArray(w * h)
    val best = counts.maxByOrNull { it.value }?.key
    if (best != null) {
        val br = (((best shr 10) and 31) shl 3) + 4
        val bgc = (((best shr 5) and 31) shl 3) + 4
        val bb = ((best and 31) shl 3) + 4
        for (i in pix.indices) {
            val p = pix[i]
            if ((p ushr 24) < 40) continue
            val d = abs(((p shr 16) and 255) - br) + abs(((p shr 8) and 255) - bgc) + abs((p and 255) - bb)
            val a = ((d - 48) * 3).coerceIn(0, 255)
            out[i] = (a shl 24) or (ink and 0xFFFFFF)
        }
    }
    val res = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    res.setPixels(out, 0, w, z.left, z.top, w, h)
    return res
}

/** Traces the edges of the full icon. Good for detailed or photo-style icons. */
private fun edgeTrace(icon: Drawable, px: Int, ink: Int): Bitmap {
    val z = zone(px)
    val w = z.width()
    val h = z.height()
    val src = render(fresh(icon), px, w)
    val pix = IntArray(w * h)
    src.getPixels(pix, 0, w, z.left, z.top, w, h)
    val lum = IntArray(w * h) {
        val p = pix[it]
        ((((p shr 16) and 255) * 3) + (((p shr 8) and 255) * 6) + (p and 255)) / 10
    }
    val out = IntArray(w * h)
    for (y in 1 until h - 1) for (x in 1 until w - 1) {
        val i = y * w + x
        if ((pix[i - 1] ushr 24) < 200 || (pix[i + 1] ushr 24) < 200 ||
            (pix[i - w] ushr 24) < 200 || (pix[i + w] ushr 24) < 200) continue
        val m = abs(lum[i + 1] - lum[i - 1]) + abs(lum[i + w] - lum[i - w])
        val a = ((m - 24) * 5).coerceIn(0, 255)
        out[i] = (a shl 24) or (ink and 0xFFFFFF)
    }
    val res = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    res.setPixels(out, 0, w, z.left, z.top, w, h)
    return res
}

private fun letter(px: Int, label: String, ink: Int): Bitmap {
    val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink; textSize = px * 0.45f; textAlign = Paint.Align.CENTER
    }
    val ch = label.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
    Canvas(bmp).drawText(ch, px / 2f, px / 2f - (p.ascent() + p.descent()) / 2f, p)
    return bmp
}

private fun layersOf(icon: Drawable): Pair<List<Drawable>, Int> = Pair(
    (icon as? AdaptiveIconDrawable)?.let { ad ->
        buildList {
            if (Build.VERSION.SDK_INT >= 33) ad.monochrome?.let { add(it) }
            ad.foreground?.let { add(it) }
        }
    } ?: listOf(icon),
    0
)

private fun build(ctx: Context, pkg: String, px: Int, ink: Int): Bitmap? {
    val icon = ctx.packageManager.getApplicationIcon(pkg)
    val adaptive = icon is AdaptiveIconDrawable
    val size = if (adaptive) (px * 0.9f).toInt() else (px * 0.6f).toInt()
    val layers = layersOf(icon).first
    layers.forEachIndexed { idx, l ->
        val b = silhouette(l, px, size, ink)
        val max = if (adaptive && idx == 0 && Build.VERSION.SDK_INT >= 33 && (icon as AdaptiveIconDrawable).monochrome != null) 0.75f else 0.6f
        if (coverage(b, px) in 0.03f..max) return b
    }
    val d = colorDiff(icon, px, ink)
    if (coverage(d, px) in 0.03f..0.6f) return d
    val e = edgeTrace(icon, px, ink)
    return if (coverage(e, px) in 0.02f..0.7f) e else null
}

fun glyphBitmap(ctx: Context, pkg: String, label: String, px: Int, ink: Int, style: Int): ImageBitmap {
    val bmp: Bitmap? = try {
        val icon = ctx.packageManager.getApplicationIcon(pkg)
        when (style) {
            1 -> {
                val ad = icon as? AdaptiveIconDrawable
                val layer: Drawable = if (ad != null) {
                    (if (Build.VERSION.SDK_INT >= 33) ad.monochrome else null) ?: ad.foreground
                } else icon
                silhouette(layer, px, if (ad != null) (px * 0.9f).toInt() else (px * 0.6f).toInt(), ink)
            }
            2 -> colorDiff(icon, px, ink)
            3 -> edgeTrace(icon, px, ink)
            4 -> null
            else -> build(ctx, pkg, px, ink)
        }
    } catch (e: Throwable) { null }
    return (bmp ?: letter(px, label, ink)).asImageBitmap()
}

@Composable
fun OutlineIcon(pkg: String, ink: Color, size: Dp = 40.dp, label: String = "", style: Int = 0) {
    val ctx = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val argb = ink.toArgb()
    val key = IconCache.key(pkg, px, argb, style)
    var glyph by remember(key) { mutableStateOf(IconCache.get(key)) }
    LaunchedEffect(key) {
        if (glyph == null) glyph = withContext(Dispatchers.Default) { IconCache.load(ctx, pkg, label, px, argb, style) }
    }
    Box(
        Modifier.size(size).border(1.5.dp, ink, RoundedCornerShape(size * 0.32f)),
        contentAlignment = Alignment.Center
    ) { glyph?.let { Image(it, contentDescription = null, modifier = Modifier.size(size)) } }
}
