package dev.jbos.tv.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.bitmapConfig
import coil3.request.transformations
import coil3.size.Precision
import coil3.toBitmap
import coil3.transform.Transformation
import dev.jbos.tv.ui.theme.JbosMotion
import dev.jbos.tv.ui.theme.JbosPalette
import kotlinx.coroutines.delay

/*
 * The "glass" look without real-time blur. RenderEffect needs API 31 and Fire OS 7/8 is API
 * 28/30, and blurring a full-screen layer every frame would be too slow on a Stick anyway. So:
 *
 *  1. The artwork is decoded at 240px wide (1/8 of 1080p): BitmapFactory subsamples while
 *     decoding, so the full-size image is never in memory.
 *  2. BlurTransformation blurs that small bitmap once, on Coil's background decoder.
 *  3. Coil caches the result in memory under url + transformation key, and the original bytes on
 *     disk, so coming back to an item is instant.
 *  4. It is drawn scaled up to full screen: bilinear upscaling of a blurred image is itself smooth.
 *  5. Glass panels are just a translucent fill and a 1px stroke drawn over this bitmap.
 */

/** Width the backdrop is decoded and blurred at: 1/8 of 1920. */
private const val BACKDROP_WIDTH = 240
private const val BACKDROP_HEIGHT = 135

/** Blurs a (small) bitmap once. Runs on Coil's background dispatcher, never on the main thread. */
class BlurTransformation(private val radius: Int = 12) : Transformation() {
    override val cacheKey: String = "jbos-blur-$radius"

    override suspend fun transform(input: Bitmap, size: coil3.size.Size): Bitmap {
        val scale = BACKDROP_WIDTH.toFloat() / input.width
        val w = BACKDROP_WIDTH.coerceAtMost(input.width)
        val h = (input.height * scale).toInt().coerceIn(1, input.height)
        val small = if (input.width == w) input else Bitmap.createScaledBitmap(input, w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        Blur.blur(pixels, w, h, radius)
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}

/**
 * Three passes of a running-sum box blur in each direction: a close approximation of a Gaussian
 * (same family as StackBlur) at O(pixels) cost whatever the radius. 240x135 takes ~2 ms.
 */
object Blur {
    fun blur(pixels: IntArray, w: Int, h: Int, radius: Int) {
        if (radius < 1 || w < 2 || h < 2) return
        val box = (radius / 2).coerceAtLeast(1)
        val tmp = IntArray(pixels.size)
        repeat(3) {
            boxPass(pixels, tmp, w, h, box, horizontal = true)
            boxPass(tmp, pixels, w, h, box, horizontal = false)
        }
    }

    private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val div = 2 * r + 1
        for (line in 0 until lines) {
            fun at(i: Int): Int {
                val c = i.coerceIn(0, len - 1)
                return if (horizontal) src[line * w + c] else src[c * w + line]
            }
            var a = 0; var red = 0; var g = 0; var b = 0
            for (i in -r..r) {
                val p = at(i)
                a += p ushr 24; red += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
            }
            for (i in 0 until len) {
                val out = ((a / div) shl 24) or ((red / div) shl 16) or ((g / div) shl 8) or (b / div)
                if (horizontal) dst[line * w + i] = out else dst[i * w + line] = out
                val add = at(i + r + 1)
                val rem = at(i - r)
                a += (add ushr 24) - (rem ushr 24)
                red += ((add shr 16) and 0xFF) - ((rem shr 16) and 0xFF)
                g += ((add shr 8) and 0xFF) - ((rem shr 8) and 0xFF)
                b += (add and 0xFF) - (rem and 0xFF)
            }
        }
    }
}

/**
 * Full-screen blurred artwork behind a screen, dimmed so text and glass on top stay readable.
 * [url] may change on every focus move: it is debounced by [JbosMotion.BackdropDebounceMs], and
 * the new image cross-fades in only once it is ready (never through an empty frame).
 */
@Composable
fun BlurredBackdrop(url: String?, modifier: Modifier = Modifier, dim: Float = 0.55f) {
    val context = LocalContext.current
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        delay(JbosMotion.BackdropDebounceMs)
        if (url == null) return@LaunchedEffect
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(BACKDROP_WIDTH, BACKDROP_HEIGHT)
            .precision(Precision.INEXACT)
            .transformations(BlurTransformation())
            .build()
        val result = SingletonImageLoader.get(context).execute(request)
        (result as? SuccessResult)?.image?.toBitmap()?.let { image = it.asImageBitmap() }
    }
    Box(modifier.fillMaxSize().background(JbosPalette.Base)) {
        Crossfade(
            targetState = image,
            animationSpec = tween(JbosMotion.BackdropCrossfadeMs, easing = JbosMotion.Ease),
            label = "backdrop",
        ) { img ->
            if (img != null) {
                Image(img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Box(Modifier.fillMaxSize().background(JbosPalette.Base.copy(alpha = dim)))
    }
}

/**
 * Sharp full-screen artwork (movie detail): decoded at 1280x720 in RGB_565, half the memory of
 * ARGB_8888 and invisible on photographic art.
 */
fun artRequest(context: android.content.Context, url: String?): ImageRequest =
    ImageRequest.Builder(context)
        .data(url)
        .size(1280, 720)
        .precision(Precision.INEXACT)
        .bitmapConfig(Bitmap.Config.RGB_565)
        .build()

/** Scrim that fades artwork into the background from the left (text side) and the bottom. */
fun artScrim(): Brush = Brush.horizontalGradient(
    0f to JbosPalette.Base.copy(alpha = 0.92f),
    0.45f to JbosPalette.Base.copy(alpha = 0.6f),
    1f to Color.Transparent,
)

fun bottomScrim(): Brush = Brush.verticalGradient(
    0f to Color.Transparent,
    0.55f to Color.Transparent,
    1f to JbosPalette.Base,
)
