package ly.anoma.hex

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import androidx.annotation.Keep
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val MAX_IMAGE_SIDE = 2400
private const val MODEL_SIZE = 4_113_088
private const val MODEL_SHA256 = "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2"

internal sealed interface VisionInput {
    class Image(val uri: Uri) : VisionInput
    class Ink(val strokes: List<List<Offset>>, val strokeWidth: Float) : VisionInput
}

@Keep
internal object VisionOcr {
    private val pending = Mutex()

    suspend fun read(context: Context, input: VisionInput): String = pending.withLock {
        withContext(Dispatchers.IO) {
            val bitmap = when (input) {
                is VisionInput.Image -> decode(context, input.uri)
                is VisionInput.Ink -> rasterize(input)
            }
            try {
                val model = context.assets.open("vision/eng.traineddata").use { it.readBytes() }
                check(model.size == MODEL_SIZE)
                val digest = MessageDigest.getInstance("SHA-256").digest(model)
                check(digest.joinToString("") { "%02x".format(it) } == MODEL_SHA256)
                ensureActive()
                System.loadLibrary("hexvision")
                checkNotNull(recognize(bitmap, model, input is VisionInput.Ink)).decodeToString().trim()
            } finally {
                bitmap.recycle()
            }
        }
    }

    private external fun recognize(bitmap: Bitmap, model: ByteArray, singleLine: Boolean): ByteArray?

    private fun decode(context: Context, uri: Uri): Bitmap {
        require(uri.scheme == "content")
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val (width, height) = visionImageSize(info.size.width, info.size.height)
            decoder.setTargetSize(width, height)
        }.let { decoded ->
            if (decoded.config == Bitmap.Config.ARGB_8888) decoded
            else try {
                checkNotNull(decoded.copy(Bitmap.Config.ARGB_8888, false))
            } finally {
                decoded.recycle()
            }
        }
    }

    private fun rasterize(ink: VisionInput.Ink): Bitmap {
        val points = ink.strokes.flatten()
        val left = points.minOf { it.x } - ink.strokeWidth
        val top = points.minOf { it.y } - ink.strokeWidth
        val width = points.maxOf { it.x } + ink.strokeWidth - left
        val height = points.maxOf { it.y } + ink.strokeWidth - top
        val scale = minOf(1600f / width, 160f / height, 4f)
        val margin = 24
        val bitmap = Bitmap.createBitmap(
            ceil(width * scale).toInt() + margin * 2,
            ceil(height * scale).toInt() + margin * 2,
            Bitmap.Config.ARGB_8888
        )
        bitmap.eraseColor(Color.WHITE)
        val canvas = Canvas(bitmap)
        canvas.translate(margin.toFloat(), margin.toFloat())
        canvas.scale(scale, scale)
        canvas.translate(-left, -top)
        drawVisionStrokes(canvas, ink.strokes, visionPen(ink.strokeWidth, Color.BLACK))
        return bitmap
    }
}

internal fun visionImageSize(width: Int, height: Int): Pair<Int, Int> {
    require(width > 0 && height > 0)
    val scale = minOf(1.0, MAX_IMAGE_SIDE.toDouble() / maxOf(width, height))
    return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
}

internal fun visionPen(width: Float, ink: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = ink
    style = Paint.Style.STROKE
    strokeWidth = width
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}

internal fun drawVisionStrokes(canvas: Canvas, strokes: List<List<Offset>>, pen: Paint) {
    val path = Path()
    for (stroke in strokes) {
        val first = stroke.first()
        path.rewind()
        path.moveTo(first.x, first.y)
        if (stroke.size == 1) {
            // A zero-length path has no visible cap. A point keeps dots and taps.
            canvas.drawPoint(first.x, first.y, pen)
        } else {
            for (index in 1 until stroke.size) {
                val next = stroke[index]
                path.lineTo(next.x, next.y)
            }
            canvas.drawPath(path, pen)
        }
    }
}
