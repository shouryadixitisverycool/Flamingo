package yos.music.player.ui.widgets.effects

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.RectF as AndroidRectF
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class ShadowType(val blur: Dp, val offsetY: Float, val offsetX: Float, val areaWeight: Float) {
    Large(24.dp, 0.08f, 0f, 0.94f),
    Medium(28.dp, 0.08f, 0f, 0.94f),
    Small(24.dp, 0.11f, 0f, 0.94f)
}

private data class DropShadowCacheKey(
    val shape: Shape,
    val bmpW: Int,
    val bmpH: Int,
    val scaledBlurKey: Int,
    val scaledDensityKey: Int,
    val alphaByte: Int,
    val layoutDirection: LayoutDirection,
)

private object DropShadowBitmapCache {
    // Low-frequency Gaussian shadows downsampled 1/8x are visually identical under bilinear
    // filtering while reducing GPU blur cost from hundreds of milliseconds to <1ms.
    private const val DOWNSAMPLE = 8f
    private const val MAX_BITMAP_DIM = 160f
    private val cache = LruCache<DropShadowCacheKey, ImageBitmap>(32)

    fun getOrCreate(
        shape: Shape,
        shadowW: Float,
        shadowH: Float,
        blurPx: Float,
        alpha: Float,
        density: Density,
        layoutDirection: LayoutDirection,
        outlineProvider: (Size, Density) -> Outline,
    ): Pair<ImageBitmap, Float>? {
        if (shadowW <= 1f || shadowH <= 1f) return null
        val padPx = ceil(blurPx * 2.0f)
        val totalW = shadowW + padPx * 2f
        val totalH = shadowH + padPx * 2f

        // Preserve aspect ratio uniformly even when clamping the largest dimension to MAX_BITMAP_DIM.
        val maxDim = maxOf(totalW, totalH)
        val uniformScale = minOf(1f / DOWNSAMPLE, MAX_BITMAP_DIM / maxDim)
        val bmpW = (totalW * uniformScale).roundToInt().coerceAtLeast(16)
        val bmpH = (totalH * uniformScale).roundToInt().coerceAtLeast(16)
        val scaleX = bmpW / totalW
        val scaleY = bmpH / totalH
        val avgScale = (scaleX + scaleY) * 0.5f
        val alphaByte = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
        val key = DropShadowCacheKey(
            shape = shape,
            bmpW = bmpW,
            bmpH = bmpH,
            scaledBlurKey = (blurPx * avgScale * 10f).roundToInt(),
            scaledDensityKey = (density.density * avgScale * 100f).roundToInt(),
            alphaByte = alphaByte,
            layoutDirection = layoutDirection,
        )

        cache.get(key)?.let { return it to padPx }

        val scaledShadowW = (shadowW * scaleX).coerceAtLeast(1f)
        val scaledShadowH = (shadowH * scaleY).coerceAtLeast(1f)
        val scaledBlur = (blurPx * avgScale).coerceAtLeast(0.5f)
        val scaledPadX = padPx * scaleX
        val scaledPadY = padPx * scaleY
        val scaledDensity = Density(
            density = (density.density * avgScale).coerceAtLeast(0.01f),
            fontScale = density.fontScale,
        )

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bitmap)
        val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = Color.Black.copy(alpha = alpha.coerceIn(0f, 1f)).toArgb()
            maskFilter = BlurMaskFilter(scaledBlur, BlurMaskFilter.Blur.NORMAL)
        }

        val outline = outlineProvider(Size(scaledShadowW, scaledShadowH), scaledDensity)
        canvas.save()
        canvas.translate(scaledPadX, scaledPadY)
        when (outline) {
            is Outline.Rectangle -> {
                canvas.drawRect(
                    outline.rect.left,
                    outline.rect.top,
                    outline.rect.right,
                    outline.rect.bottom,
                    paint,
                )
            }
            is Outline.Rounded -> {
                val rr = outline.roundRect
                val radii = floatArrayOf(
                    rr.topLeftCornerRadius.x, rr.topLeftCornerRadius.y,
                    rr.topRightCornerRadius.x, rr.topRightCornerRadius.y,
                    rr.bottomRightCornerRadius.x, rr.bottomRightCornerRadius.y,
                    rr.bottomLeftCornerRadius.x, rr.bottomLeftCornerRadius.y,
                )
                val path = AndroidPath().apply {
                    addRoundRect(
                        AndroidRectF(rr.left, rr.top, rr.right, rr.bottom),
                        radii,
                        AndroidPath.Direction.CW,
                    )
                }
                canvas.drawPath(path, paint)
            }
            is Outline.Generic -> {
                canvas.drawPath(outline.path.asAndroidPath(), paint)
            }
        }
        canvas.restore()

        val imageBitmap = bitmap.asImageBitmap()
        cache.put(key, imageBitmap)
        return imageBitmap to padPx
    }
}

@Composable
fun Modifier.dropShadow(
    shape: Shape,
    shadowAlpha: Float,
    shadowType: ShadowType,
    overlay: Boolean = false
): Modifier = if (shadowAlpha == 0f) this else this.drawWithCache {
    val height = size.height
    val width = size.width

    val shadowW = width * shadowType.areaWeight
    val shadowH = height * shadowType.areaWeight
    val blurPx = shadowType.blur.toPx()

    val cached = DropShadowBitmapCache.getOrCreate(
        shape = shape,
        shadowW = shadowW,
        shadowH = shadowH,
        blurPx = blurPx,
        alpha = shadowAlpha,
        density = this,
        layoutDirection = layoutDirection,
    ) { scaledSize, scaledDensity ->
        shape.createOutline(scaledSize, layoutDirection, scaledDensity)
    }

    if (cached == null) {
        onDrawBehind {}
    } else {
        val (shadowBitmap, padPx) = cached
        val offsetX = shadowType.offsetX * width + (width - shadowW) / 2f - padPx
        val offsetY = shadowType.offsetY * height + (height - shadowH) / 2f - padPx
        val dstOffset = IntOffset(offsetX.roundToInt(), offsetY.roundToInt())
        val dstSize = IntSize(
            (shadowW + padPx * 2f).roundToInt().coerceAtLeast(1),
            (shadowH + padPx * 2f).roundToInt().coerceAtLeast(1),
        )
        val blendMode = if (overlay) BlendMode.Overlay else BlendMode.SrcOver

        onDrawBehind {
            drawImage(
                image = shadowBitmap,
                dstOffset = dstOffset,
                dstSize = dstSize,
                filterQuality = FilterQuality.Low,
                blendMode = blendMode,
            )
        }
    }
}