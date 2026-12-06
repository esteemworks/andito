package io.github.esteemworks.andito

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF

/**
 * A background picture, described once and shown two ways: standing still, and moving.
 *
 * A picture is cut paper in sheets. Behind everything lies its [ground], which never moves. In
 * front of it lie its [pieces], from far to near. From this one description come the still
 * picture (ground and pieces as they are at second zero) and the [Scene] (the ground as one
 * bitmap, every sheet as a bitmap of its own that is shifted, turned or faded per frame). So the
 * two cannot drift apart, and the change from still to moving is not seen.
 *
 * Everything is drawn in the measure of the design, 1920 by 1080, with the colors of [Look].
 * What holds a picture up on a large screen is noted at [Wallpaper].
 */
abstract class Picture(val id: String, val name: String) {
    /** Sky, light, far things: all that stands still behind the sheets. */
    abstract fun ground(canvas: Canvas)

    /** The sheets and the small live things, from far to near. Called once per picture that is drawn. */
    abstract fun pieces(): List<Piece>
}

sealed class Piece

/**
 * One sheet of paper: a ridge, a leaf, a cloud bank, with its own shadow and light drawn into it.
 *
 * [at] is the place of the design it covers at rest, shadow included. Keep it as small as the
 * sheet allows: the TV keeps and paints a bitmap of that size. [move] says how the place changes
 * with the seconds, as a matrix in the measure of the design: shifted, turned around a point,
 * grown, or several of these. It returns to where it began, and at second zero it should leave
 * the sheet where the still picture has it. [shine] is how much of the sheet shows, 0 to 1.
 *
 * [soft] makes the whole sheet that soft, as a far cloud bank or a distant ridge that moves (see
 * [Depth]). It is blurred once, when its bitmap is made, and costs nothing per frame; the bitmap
 * grows by [Depth.room] on every side for the blur to run out into ([area]). A sheet that stands
 * still and is soft in parts needs no softness of its own: [Depth.soft] and [Depth.softly] inside
 * its drawing are cheaper.
 */
class Sheet(
    val at: RectF,
    val move: ((t: Float, matrix: Matrix) -> Unit)? = null,
    val shine: ((t: Float) -> Float)? = null,
    val soft: Float = 0f,
    val draw: (canvas: Canvas) -> Unit,
) : Piece() {
    /** The place the sheet's bitmap covers: [at], and room for its blur. */
    val area: RectF get() = Depth.room(soft).let { RectF(at.left - it, at.top - it, at.right + it, at.bottom + it) }
}

/**
 * Something small that is drawn anew for every frame, where it stands among the sheets: stars
 * that flicker, birds that beat their wings, a lamp. A handful of plain shapes and no more,
 * no blur and no gradients over large areas: this runs thirty times a second.
 */
class Live(val draw: (canvas: Canvas, t: Float) -> Unit) : Piece()

/** Every picture there is, in the order the settings show them. */
object Pictures {
    val all: List<Picture> by lazy {
        listOf<Picture>(
            Bloom,
            Flow,
            Dunes,
            Glow,
            Plain,
            Peaks,
            Tide,
            Cumulus,
            Canopy,
            Woods,
            Koi,
            Skyline,
            Orbit,
            Contour,
            Deco,
            Lisboa,
        )
    }

    fun of(id: String): Picture? = all.firstOrNull { it.id == id }

    /** The picture standing still, at this size, with the grain over it. */
    fun still(picture: Picture, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val k = width / 1920f
        val matrix = Matrix()
        canvas.save()
        canvas.scale(k, k)
        picture.ground(canvas)
        for (piece in picture.pieces()) {
            when (piece) {
                is Live -> piece.draw(canvas, 0f)
                is Sheet -> {
                    val shown = piece.shine?.invoke(0f) ?: 1f
                    if (shown <= 0f) continue
                    matrix.reset()
                    piece.move?.invoke(0f, matrix)
                    if (shown < 1f) canvas.saveLayerAlpha(piece.area, (shown * 255).toInt()) else canvas.save()
                    canvas.concat(matrix)
                    // A soft sheet is blurred here as in the scene, so still and moving look alike.
                    Depth.softly(canvas, piece.at, piece.soft, piece.draw)
                    canvas.restore()
                }
            }
        }
        canvas.restore()
        Wallpaper.grain(canvas, width, height)
        return bitmap
    }

    /**
     * The picture as a scene. Takes a second or two and room for the sheets: call it away from
     * the screen, and be ready for it not to fit in memory.
     */
    fun scene(picture: Picture, width: Int, height: Int, glass: String): Scene {
        val k = width / 1920f
        val ground = Wallpaper.groundOf(width, height) { picture.ground(it) }
        val items = picture.pieces().map { piece ->
            when (piece) {
                is Live -> piece
                is Sheet -> {
                    val area = piece.area
                    val sharp = Wallpaper.part(area, k, piece.soft, draw = piece.draw)
                    val (soft, softAt) = Wallpaper.softPart(sharp, area, glass)
                    val at = RectF(area.left, area.top, area.left + sharp.width / k, area.top + sharp.height / k)
                    Layer(sharp, at, soft, softAt, piece.move ?: { _, _ -> }, piece.shine)
                }
            }
        }
        return SheetScene(ground, Wallpaper.blur(ground, glass), items)
    }
}

/** A ground that stands still, and over it sheets that move and small things drawn fresh, in their order from far to near. */
class SheetScene(
    private val ground: Bitmap,
    private val softGround: Bitmap,
    /** Each one a [Layer] or a [Live]. */
    private val items: List<Any>,
) : Scene() {
    // Smoothed, so that a sheet that is only shifted lands between pixels: see LayerScene.
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val matrix = Matrix()

    override fun draw(canvas: Canvas, t: Float, k: Float) {
        canvas.drawBitmap(ground, 0f, 0f, null)
        canvas.save()
        canvas.scale(k, k)
        for (item in items) {
            when (item) {
                is Live -> item.draw(canvas, t)
                is Layer -> put(canvas, item.sharp ?: continue, item.sharpAt, item, t)
            }
        }
        canvas.restore()
    }

    override fun drawSoft(canvas: Canvas, t: Float) {
        paint.alpha = 255
        canvas.drawBitmap(softGround, null, whole, paint)
        // The small live things are left out: through glass they are not to be seen anyway.
        for (item in items) if (item is Layer) put(canvas, item.soft, item.softAt, item, t)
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
        for (item in items) if (item is Layer) {
            item.sharp?.recycle()
            item.soft.recycle()
        }
    }
}

/** Numbers that come out the same every time: a picture drawn twice must be the same picture. */
class Dice(seed: Int) {
    private var state = seed.toLong().coerceAtLeast(1)

    /** The next number, from 0 up to but not including 1. */
    fun next(): Float {
        state = state * 16807 % 2147483647
        return state / 2147483647f
    }

    fun between(from: Float, to: Float) = from + next() * (to - from)
}

/** One bird of a flock: where it flies at rest, half the reach of its wings, the seconds of one beat and of one rise and fall. */
class Bird(val x: Float, val y: Float, val span: Float, val beat: Float = 0.92f, val sway: Float = 5.3f)

/**
 * Birds that cross the picture in one direction and beat their wings, each in its own time.
 * They went to and fro without moving a wing at first, and that is how nothing flies
 * (17.11.2026). The flock travels from ([fromX], [fromY]) to ([toX], [toY]), added to each bird's
 * own place, once every [seconds], and stands [ahead] seconds into that way at the start.
 *
 * Let the way begin beyond an edge and end beyond one, so no bird appears or vanishes in the
 * open sky, and keep it out of the upper left, where the clock stands: there birds flew across
 * the date (17.11.2026). Put the flock last among the pieces, so it flies in front of every sheet.
 */
fun flock(
    birds: List<Bird>, color: Int, seconds: Float, ahead: Float,
    fromX: Float, fromY: Float, toX: Float, toY: Float, width: Float = 3.5f,
): Live {
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }
    val wings = android.graphics.Path()
    val turn = 2 * Math.PI.toFloat()
    return Live { canvas, t ->
        val way = ((t + ahead) / seconds) % 1f
        val dx = fromX + (toX - fromX) * way
        val dy = fromY + (toY - fromY) * way
        birds.forEachIndexed { i, bird ->
            val x = bird.x + dx
            val y = bird.y + dy + 5.5f * kotlin.math.sin(turn * t / bird.sway + i)
            // The wings swing at the shoulder: the tips go up and down, the body stays where it
            // is, and each wing keeps its bend. At first the tips stayed at the height of the body
            // and only the bend flipped from above to below, and the birds seemed to turn over
            // rather than to beat their wings (17.11.2026). The stroke down is quicker than
            // the way up, as with a real bird.
            val p = ((t / bird.beat + i * 0.27f) % 1f + 1f) % 1f
            val stroke = if (p < 0.4f) p / 0.4f * 0.5f else 0.5f + (p - 0.4f) / 0.6f * 0.5f
            val tip = bird.span * (0.2f + 0.7f * kotlin.math.cos(turn * stroke))
            val bend = bird.span * 0.22f
            wings.rewind()
            wings.moveTo(x - bird.span, y - tip)
            wings.quadTo(x - bird.span * 0.45f, y - tip * 0.3f - bend, x, y)
            wings.quadTo(x + bird.span * 0.45f, y - tip * 0.3f - bend, x + bird.span, y - tip)
            line.strokeWidth = width * (bird.span / 16f).coerceIn(0.6f, 1.2f)
            canvas.drawPath(wings, line)
        }
    }
}
