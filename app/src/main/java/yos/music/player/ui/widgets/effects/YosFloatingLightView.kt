package yos.music.player.ui.widgets.effects

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.net.Uri
import android.util.LruCache
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Precision
import com.flaviofaria.kenburnsview.KenBurnsView
import com.flaviofaria.kenburnsview.RandomTransitionGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import yos.music.player.code.utils.others.BitmapResolver
import yos.music.player.data.libraries.SettingsLibrary.NowplayingBackgroundEffect
import yos.music.player.ui.pages.NowPlayingPage
import yos.music.player.ui.widgets.basic.YosWrapper

object ResolvedArtworkCache {
    private val cache = LruCache<String, Bitmap>(32)
    private val imageBitmapCache = LruCache<String, ImageBitmap>(32)

    fun get(key: String): Bitmap? = cache.get(key)

    fun getImageBitmap(key: String): ImageBitmap? {
        imageBitmapCache.get(key)?.let { return it }
        val bmp = cache.get(key) ?: return null
        val img = bmp.asImageBitmap()
        imageBitmapCache.put(key, img)
        return img
    }

    fun put(key: String, bitmap: Bitmap) {
        cache.put(key, bitmap)
        imageBitmapCache.put(key, bitmap.asImageBitmap())
    }

    suspend fun resolveAndCache(context: Context, uri: Uri, highQuality: Boolean): Bitmap? {
        val cacheKey = "${uri}_${if (highQuality) "hi" else "lo"}"
        cache.get(cacheKey)?.let { return it }
        return withContext(Dispatchers.Default) {
            cache.get(cacheKey)?.let { return@withContext it }
            val targetPx = if (highQuality) 96 else 32
            val request = ImageRequest.Builder(context)
                .data(uri)
                .size(targetPx)
                .precision(Precision.INEXACT)
                .allowHardware(false)
                .build()
            val sourceBitmap = context.imageLoader.execute(request).drawable?.toBitmap()
                ?: return@withContext null
            val compressed = BitmapResolver.bitmapCompress(
                bitmap = sourceBitmap,
                lowQuality = false,
                targetPx = targetPx,
            )
            val result = imageResolve(compressed)
            compressed.recycle()
            put(cacheKey, result)
            result
        }
    }

    suspend fun prewarm(context: Context, uri: Uri?, highQuality: Boolean = false) {
        if (uri == null) return
        resolveAndCache(context, uri, highQuality)
    }
}

@Stable
private enum class Option {
    Set,
    Pause,
    Resume,
    Init
}

@Composable
fun YosFloatingLight(
    modifier: Modifier,
    album: () -> Uri?,
    isPlaying: () -> Boolean,
    nowPage: () -> String,
    showMiniPlayer: () -> Boolean
) {
    val currentAlbum = album()
    val cacheKey = if (currentAlbum != null) {
        "${currentAlbum}_${if (NowplayingBackgroundEffect) "hi" else "lo"}"
    } else null

    val resolvedBitmapState = remember {
        mutableStateOf(cacheKey?.let { ResolvedArtworkCache.get(it) })
    }
    val resolvedImageBitmapState = remember {
        mutableStateOf(cacheKey?.let { ResolvedArtworkCache.getImageBitmap(it) })
    }

    val displayBitmap = if (currentAlbum == null) {
        null
    } else {
        cacheKey?.let { ResolvedArtworkCache.get(it) } ?: resolvedBitmapState.value
    }
    val displayImageBitmap = if (currentAlbum == null) {
        null
    } else {
        cacheKey?.let { ResolvedArtworkCache.getImageBitmap(it) } ?: resolvedImageBitmapState.value
    }

    val context = LocalContext.current
    YosWrapper {
        LaunchedEffect(currentAlbum, NowplayingBackgroundEffect) {
            if (currentAlbum == null || cacheKey == null) {
                resolvedBitmapState.value = null
                resolvedImageBitmapState.value = null
                return@LaunchedEffect
            }
            ResolvedArtworkCache.get(cacheKey)?.let { cached ->
                resolvedBitmapState.value = cached
                resolvedImageBitmapState.value = ResolvedArtworkCache.getImageBitmap(cacheKey)
                return@LaunchedEffect
            }
            val resolvedBitmap = ResolvedArtworkCache.resolveAndCache(
                context = context,
                uri = currentAlbum,
                highQuality = NowplayingBackgroundEffect
            )
            resolvedBitmapState.value = resolvedBitmap
            resolvedImageBitmapState.value =
                if (resolvedBitmap != null) ResolvedArtworkCache.getImageBitmap(cacheKey) else null
        }
    }

    YosWrapper {
        val lossEffect = remember("YosFloatingLight_lossEffect") {
            derivedStateOf {
                nowPage() != NowPlayingPage.Lyric
            }
        }

        val useBackground = remember("YosFloatingLight_useBackground") {
            derivedStateOf {
                album() == null || resolvedImageBitmapState.value == null
            }
        }

        if (NowplayingBackgroundEffect) {
            val drawable = remember(displayBitmap) {
                displayBitmap?.toDrawable(context.resources)
            }
            val lastOption = remember("YosFloatingLight_lastOption") {
                mutableStateOf(Option.Init.name)
            }
            YosWrapper {
                val lifecycleState =
                    LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
                val active = lifecycleState.value.isAtLeast(Lifecycle.State.RESUMED) && !showMiniPlayer()
                AndroidView(factory = {
                    KenBurnsView(it).apply {
                        setTransitionGenerator(
                            RandomTransitionGenerator(
                                12000,
                                AccelerateDecelerateInterpolator()
                            )
                        )
                    }
                }, modifier = modifier.drawWithCache {
                    onDrawBehind {
                        if (useBackground.value) {
                            drawRect(Color.Black)
                        }
                    }
                }) {
                    if (drawable == null) {
                        if (it.drawable != null) {
                            it.setImageDrawable(null)
                        }
                        lastOption.value = Option.Init.name
                    } else if (it.drawable != drawable) {
                        it.setImageDrawable(drawable)
                        if (!isPlaying() || !active) {
                            it.pause()
                            lastOption.value = Option.Pause.name
                        } else {
                            it.resume()
                            lastOption.value = Option.Resume.name
                        }
                    } else if (!isPlaying() || !active) {
                        val thisOptionType = Option.Pause.name
                        if (lastOption.value == thisOptionType) return@AndroidView
                        it.pause()
                        lastOption.value = thisOptionType
                    } else {
                        val thisOptionType = Option.Resume.name
                        if (lastOption.value == thisOptionType) return@AndroidView
                        it.resume()
                        lastOption.value = thisOptionType
                    }
                }
            }
        } else {
            val imgBitmap = displayImageBitmap
            if (imgBitmap != null) {
                Image(
                    bitmap = imgBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = modifier
                )
            } else {
                Box(modifier = modifier.background(Color.Black))
            }
        }

        YosWrapper {
            val alpha = animateFloatAsState(
                targetValue = if (lossEffect.value) 0.618f else 0f,
                animationSpec = tween(
                    durationMillis = 300,
                    easing = FastOutSlowInEasing
                ),
                label = "floating_light_overlay"
            )
            val showOverlay = remember { derivedStateOf { alpha.value > 0f } }
            val overlayBitmap = displayImageBitmap
            if (overlayBitmap != null && showOverlay.value) {
                Image(
                    bitmap = overlayBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            this.alpha = alpha.value
                        },
                    colorFilter = ColorFilter.tint(Color(0x33000000), BlendMode.Overlay)
                )
            }
        }
    }
}

fun imageResolve(image: Bitmap, moreLight: Boolean = false): Bitmap {
    var resizedBitmap = image.copy(Bitmap.Config.ARGB_8888, true)
    resizedBitmap.applyCanvas {
        val paint = Paint()
        paint.isAntiAlias = true
        paint.isFilterBitmap = true
        paint.isDither = true

        val saturationMatrix = ColorMatrix()
        saturationMatrix.setSaturation(3f)

        paint.colorFilter = ColorMatrixColorFilter(saturationMatrix)
        drawBitmap(resizedBitmap, 0f, 0f, paint)

        if (moreLight) {
            drawColor((0x1AFFFFFF).toInt())
            drawColor((0xFFFFFFFF).toInt(), PorterDuff.Mode.OVERLAY)
            drawColor((0x52FFFFFF).toInt())
            drawColor((0xBFFFFFFF).toInt(), PorterDuff.Mode.OVERLAY)
        } else {
            drawColor((0x33000000).toInt(), PorterDuff.Mode.OVERLAY)
            drawColor((0x40000000).toInt())
        }
    }
    resizedBitmap = BitmapResolver.blurBitmap(resizedBitmap, 25)
    return resizedBitmap
}
