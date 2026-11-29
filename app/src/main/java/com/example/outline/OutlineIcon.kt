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
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import kotlin.math.abs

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

/** Cuts off anything outside the safe zone (fixes parts sticking out of the squircle). */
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
    var n = 0
    for (y in z.top until z.bottom) for (x in z.left until z.right)
        if (android.graphics.Color.alpha(b.getPixel(x, y)) > 40) n++
    return n.toFloat() / (z.width() * z.height())
}

private fun silhouette(layer: Drawable, px: Int, size: Int, ink: Int): Bitmap {
    val l = fresh(layer)
    l.colorFilter = PorterDuffColorFilter(ink, PorterDuff.Mode.SRC_IN)
    return clipToZone(render(l, px, size), px)
}

/** For icons whose layers are solid: draw the full icon and keep only what differs from its background colour. */
private fun colorDiff(icon: Drawable, px: Int, ink: Int): Bitmap {
    val z = zone(px)
    val src = render(fresh(icon), px, z.width())
    val cx = (z.left + z.right) / 2
    val cy = (z.top + z.bottom) / 2
    val pts = listOf(cx to z.top + 4, cx to z.bottom - 5, z.left + 4 to cy, z.right - 5 to cy)
    var r = 0; var g = 0; var b = 0
    for ((x, y) in pts) {
        val p = src.getPixel(x, y)
        r += android.graphics.Color.red(p); g += android.graphics.Color.green(p); b += android.graphics.Color.blue(p)
    }
    r /= 4; g /= 4; b /= 4
    val ir = android.graphics.Color.red(ink)
    val ig = android.graphics.Color.green(ink)
    val ib = android.graphics.Color.blue(ink)
    val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    for (y in z.top until z.bottom) for (x in z.left until z.right) {
        val p = src.getPixel(x, y)
        if (android.graphics.Color.alpha(p) < 40) continue
        val d = abs(android.graphics.Color.red(p) - r) + abs(android.graphics.Color.green(p) - g) + abs(android.graphics.Color.blue(p) - b)
        val a = ((d - 40) * 2).coerceIn(0, 255)
        out.setPixel(x, y, android.graphics.Color.argb(a, ir, ig, ib))
    }
    return out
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

private fun build(ctx: Context, pkg: String, px: Int, ink: Int): Bitmap? {
    val icon = ctx.packageManager.getApplicationIcon(pkg)
    val adaptive = icon as? AdaptiveIconDrawable
    val size = if (adaptive != null) (px * 0.9f).toInt() else (px * 0.6f).toInt()
    val layers = mutableListOf<Drawable>()
    if (adaptive != null) {
        if (Build.VERSION.SDK_INT >= 33) adaptive.monochrome?.let { layers += it }
        adaptive.foreground?.let { layers += it }
    } else layers += icon
    for (l in layers) {
        val b = silhouette(l, px, size, ink)
        if (coverage(b, px) in 0.03f..0.8f) return b
    }
    val b = colorDiff(icon, px, ink)
    return if (coverage(b, px) in 0.03f..0.8f) b else null
}

fun glyphBitmap(ctx: Context, pkg: String, label: String, px: Int, ink: Int): ImageBitmap {
    val bmp = try { build(ctx, pkg, px, ink) } catch (e: Throwable) { null } ?: letter(px, label, ink)
    return bmp.asImageBitmap()
}

@Composable
fun OutlineIcon(pkg: String, ink: Color, size: Dp = 40.dp, label: String = "") {
    val ctx = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val glyph = remember(pkg, ink, px) { glyphBitmap(ctx, pkg, label, px, ink.toArgb()) }
    Box(
        Modifier.size(size).border(1.5.dp, ink, RoundedCornerShape(size * 0.32f)),
        contentAlignment = Alignment.Center
    ) { Image(glyph, contentDescription = null, modifier = Modifier.size(size)) }
}
