package yos.music.player.ui.widgets.basic

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.Window
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import yos.music.player.code.utils.others.BitmapResolver
import java.util.concurrent.Executors

private val menuBlurExecutor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "MenuBlurWorker").apply { isDaemon = true }
}

@Composable
internal fun MenuBlurBackground(
    backgroundColor: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val window = remember(context) { context.findActivity()?.window }

    AndroidView(
        modifier = modifier,
        factory = {
            MenuBlurView(
                context = it,
                backgroundWindow = window,
                fallbackColor = backgroundColor.toArgb(),
            )
        },
    )
}

@Composable
internal fun BlurredMenuContainer(
    backgroundColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier = modifier) {
        MenuBlurBackground(backgroundColor, Modifier.matchParentSize())
        content()
    }
}

private class MenuBlurView(
    context: Context,
    private val backgroundWindow: Window?,
    private val fallbackColor: Int,
) : View(context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val backgroundLocation = IntArray(2)
    private val viewLocation = IntArray(2)
    private val drawDestRect = Rect()
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val overlayColor = AndroidColor.argb(
        0x70,
        AndroidColor.red(fallbackColor),
        AndroidColor.green(fallbackColor),
        AndroidColor.blue(fallbackColor),
    )
    private var snapshot: Bitmap? = null
    private var snapshotAlpha: Int = 255
    private var fadeAnimator: ValueAnimator? = null
    private val captureRunnable = Runnable { captureBackground() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Wait for the popup entrance spring to settle before triggering PixelCopy
        // so the GPU framebuffer readback never stalls the open animation.
        postDelayed(captureRunnable, 120L)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(captureRunnable)
        fadeAnimator?.cancel()
        fadeAnimator = null
        snapshot?.recycle()
        snapshot = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val bitmap = snapshot
        if (bitmap == null || width == 0 || height == 0) {
            canvas.drawColor(fallbackColor)
            return
        }

        if (snapshotAlpha < 255) {
            canvas.drawColor(fallbackColor)
        }
        drawDestRect.set(0, 0, width, height)
        bitmapPaint.alpha = snapshotAlpha
        canvas.drawBitmap(
            bitmap,
            null,
            drawDestRect,
            bitmapPaint,
        )
        val blendedOverlayAlpha = (0x70 * snapshotAlpha) / 255
        canvas.drawColor(
            AndroidColor.argb(
                blendedOverlayAlpha,
                AndroidColor.red(overlayColor),
                AndroidColor.green(overlayColor),
                AndroidColor.blue(overlayColor),
            )
        )
    }

    private fun captureBackground() {
        val window = backgroundWindow ?: return
        val source = window.decorView
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || width == 0 || height == 0) return

        source.getLocationOnScreen(backgroundLocation)
        getLocationOnScreen(viewLocation)
        val sourceRect = Rect(
            viewLocation[0] - backgroundLocation[0],
            viewLocation[1] - backgroundLocation[1],
            viewLocation[0] - backgroundLocation[0] + width,
            viewLocation[1] - backgroundLocation[1] + height,
        )
        val bitmap = Bitmap.createBitmap(
            (width / 8).coerceAtLeast(1),
            (height / 8).coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        PixelCopy.request(window, sourceRect, bitmap, { result ->
            if (result != PixelCopy.SUCCESS) {
                bitmap.recycle()
                return@request
            }
            menuBlurExecutor.execute {
                val blurred = BitmapResolver.blurBitmap(bitmap, 12)
                bitmap.recycle()
                mainHandler.post {
                    if (isAttachedToWindow) {
                        fadeAnimator?.cancel()
                        snapshot?.recycle()
                        snapshot = blurred
                        snapshotAlpha = 0
                        fadeAnimator = ValueAnimator.ofInt(0, 255).apply {
                            duration = 80L
                            addUpdateListener { anim ->
                                snapshotAlpha = anim.animatedValue as Int
                                invalidate()
                            }
                            start()
                        }
                    } else {
                        blurred.recycle()
                    }
                }
            }
        }, mainHandler)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
