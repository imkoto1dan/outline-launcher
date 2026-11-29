package com.example.outline

import android.content.Context
import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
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
import androidx.compose.ui.unit.dp

/**
 * Turns an app's icon into a single-colour glyph:
 * 1. monochrome layer (Android 13+ themed icons) if the app ships one
 * 2. otherwise the adaptive icon's foreground, with the background dropped
 * 3. otherwise the plain icon scaled down
 * Everything is tinted with [ink]. The squircle outline is drawn separately.
 */
fun glyphBitmap(ctx: Context, pkg: String, px: Int, ink: Int): ImageBitmap {
    val icon = ctx.packageManager.getApplicationIcon(pkg)
    val glyph = when {
        icon is AdaptiveIconDrawable && Build.VERSION.SDK_INT >= 33 && icon.monochrome != null -> icon.monochrome!!
        icon is AdaptiveIconDrawable -> icon.foreground
        else -> icon
    }
    // Adaptive layers are 108dp with the visible art in the centre 72dp
    val d = if (icon is AdaptiveIconDrawable) (px * 0.9f).toInt() else (px * 0.6f).toInt()
    val off = (px - d) / 2
    glyph.setBounds(off, off, off + d, off + d)
    glyph.colorFilter = PorterDuffColorFilter(ink, PorterDuff.Mode.SRC_IN)
    val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    glyph.draw(Canvas(bmp))
    return bmp.asImageBitmap()
}

@Composable
fun OutlineIcon(pkg: String, ink: Color, size: androidx.compose.ui.unit.Dp = 40.dp) {
    val ctx = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val glyph = remember(pkg, ink) { glyphBitmap(ctx, pkg, px, ink.toArgb()) }
    Box(
        Modifier.size(size).border(1.5.dp, ink, RoundedCornerShape(size * 0.32f)),
        contentAlignment = Alignment.Center
    ) { Image(glyph, contentDescription = null, modifier = Modifier.size(size)) }
}
