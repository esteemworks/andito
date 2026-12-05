package io.github.esteemworks.andito

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A background picture that moves. Nothing in it is worked out anew while it moves: a scene is a
 * handful of pictures drawn once, and moving means showing them a little turned, shifted or
 * grown. That is all the TV's graphics chip can do thirty times a second without the rest of the
 * screen paying for it.
 *
 * Every scene can show itself twice: as it is ([draw]), and as it shows through glass
 * ([drawSoft]), blurred. The second one is small, a few hundred pixels across, and is what the
 * glass of bar and shelf is made from, frame by frame. So the glass moves with the picture.
 *
 * All movement is slow and comes back to where it began: at second zero a scene looks like the
 * picture that stands still, so switching between the two cannot be seen.
 */
abstract class Scene {
    /** The picture at second [t], on a canvas in the pixels of the screen. [k] is screen pixels per pixel of the design. */
    abstract fun draw(canvas: Canvas, t: Float, k: Float)

    /** The same as glass shows it. The canvas counts in pixels of the design, 1920 by 1080, however small the bitmap behind it. */
    abstract fun drawSoft(canvas: Canvas, t: Float)

    abstract fun recycle()

    companion object {
        val whole = RectF(0f, 0f, 1920f, 1080f)

        /** A slow swing around zero: [reach] to either side, once every [seconds], starting at zero. */
        fun swing(t: Float, seconds: Float, reach: Float) = reach * sin(2 * PI.toFloat() * t / seconds)

        /** From zero up to [reach] and back, once every [seconds], starting at zero. */
        fun breath(t: Float, seconds: Float, reach: Float) = reach * (1 - cos(2 * PI.toFloat() * t / seconds)) / 2
    }
}

/**
 * One part of a scene that moves by itself: a leaf, a ribbon, a veil of mist. [sharp] may be
 * missing where a part is only ever seen through glass. Each picture says which place of the
 * design it covers while at rest, [move] says how that place changes with time.
 */
class Layer(
    val sharp: Bitmap?,
    val sharpAt: RectF,
    val soft: Bitmap,
    val softAt: RectF,
    val move: (t: Float, matrix: Matrix) -> Unit,
    /** How much of it shows, 0 to 1, where that changes too. */
    val shine: ((t: Float) -> Float)? = null,
)

/** A ground that stands still, parts that move over it, and what is drawn fresh each time, like stars. */
class LayerScene(
    private val ground: Bitmap,
    private val softGround: Bitmap,
    private val layers: List<Layer>,
    private val fresh: ((canvas: Canvas, t: Float) -> Unit)? = null,
) : Scene() {
    // With smoothed edges, and for more than the edges: a part that is only shifted, not turned
    // or grown, is otherwise put down on whole pixels. In the small picture for the glass one
    // pixel is six to twelve on the screen, so the glass stood still for seconds and then
    // jumped, while the picture behind it drifted evenly (17.11.2026, with Flow).
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val matrix = Matrix()

    override fun draw(canvas: Canvas, t: Float, k: Float) {
        canvas.drawBitmap(ground, 0f, 0f, null)
        canvas.save()
        canvas.scale(k, k)
        fresh?.invoke(canvas, t)
        for (layer in layers) put(canvas, layer.sharp ?: continue, layer.sharpAt, layer, t)
        canvas.restore()
    }

    override fun drawSoft(canvas: Canvas, t: Float) {
        paint.alpha = 255
        canvas.drawBitmap(softGround, null, whole, paint)
        for (layer in layers) put(canvas, layer.soft, layer.softAt, layer, t)
    }

    private fun put(canvas: Canvas, picture: Bitmap, at: RectF, layer: Layer, t: Float) {
        val shown = layer.shine?.invoke(t) ?: 1f
        if (shown <= 0f) return
        matrix.reset()
        layer.move(t, matrix)
        paint.alpha = (shown.coerceAtMost(1f) * 255).toInt()
        canvas.save()
        canvas.concat(matrix)
        canvas.drawBitmap(picture, null, at, paint)
        canvas.restore()
    }

    override fun recycle() {
        ground.recycle()
        softGround.recycle()
        for (layer in layers) {
            layer.sharp?.recycle()
            layer.soft.recycle()
        }
    }
}

/**
 * A picture made of soft fields of color and nothing else. It needs no sharp parts at all, so
 * the whole of it is put together small, by the processor, and shown large: one picture for the
 * graphics chip instead of five fields that each cover the screen.
 */
class PaintedScene(private val base: Int, private val fields: List<Field>, grainTile: Bitmap) : Scene() {
    /** A field of color: its picture, where its middle rests, how large it is, and how far and how slowly it wanders. */
    class Field(val picture: Bitmap, val x: Float, val y: Float, val radius: Float, val reachX: Float, val reachY: Float, val secondsX: Float, val secondsY: Float)

    private val frame = Bitmap.createBitmap(WIDTH, WIDTH * 9 / 16, Bitmap.Config.ARGB_8888)
    private val into = Canvas(frame)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    /** For putting the fields into the small picture: without smoothing, which costs most there and shows least. */
    private val rough = Paint()
    private val grain = Paint().apply { shader = BitmapShader(grainTile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    private val at = RectF()
    private var painted = -1f

    private fun paintAt(t: Float) {
        if (t == painted) return
        painted = t
        into.save()
        into.scale(WIDTH / 1920f, WIDTH / 1920f)
        into.drawColor(base)
        for (field in fields) {
            val x = field.x + swing(t, field.secondsX, field.reachX)
            val y = field.y + swing(t, field.secondsY, field.reachY)
            at.set(x - field.radius, y - field.radius, x + field.radius, y + field.radius)
            into.drawBitmap(field.picture, null, at, rough)
        }
        into.restore()
    }

    override fun draw(canvas: Canvas, t: Float, k: Float) {
        paintAt(t)
        at.set(0f, 0f, 1920f * k, 1080f * k)
        canvas.drawBitmap(frame, null, at, paint)
        // The grain hides the steps a panel shows in wide, soft gradients, as in the still pictures.
        canvas.drawRect(at, grain)
    }

    override fun drawSoft(canvas: Canvas, t: Float) {
        paintAt(t)
        canvas.drawBitmap(frame, null, whole, paint)
    }

    override fun recycle() {
        frame.recycle()
        fields.forEach { it.picture.recycle() }
    }

    companion object {
        // Small on purpose: this picture is put together by the processor for every frame, and it
        // holds nothing but soft fields, which lose nothing by being shown ten times as large.
        const val WIDTH = 160
    }
}

/** An own picture: it comes a little closer and goes back again, over a minute and a half. */
class ZoomScene(private val picture: Bitmap, private val soft: Bitmap) : Scene() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    private fun size(t: Float) = 1f + breath(t, 90f, 0.04f)

    override fun draw(canvas: Canvas, t: Float, k: Float) {
        val s = size(t)
        canvas.save()
        canvas.scale(s, s, picture.width / 2f, picture.height / 2f)
        canvas.drawBitmap(picture, 0f, 0f, paint)
        canvas.restore()
    }

    override fun drawSoft(canvas: Canvas, t: Float) {
        val s = size(t)
        canvas.save()
        canvas.scale(s, s, 960f, 540f)
        canvas.drawBitmap(soft, null, whole, paint)
        canvas.restore()
    }

    override fun recycle() {
        picture.recycle()
        soft.recycle()
    }
}
