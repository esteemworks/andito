package io.github.esteemworks.andito

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader

/**
 * Bloom: a fan of five paper leaves around one root, each lying on the one before it, in front
 * of a larger and paler fan of four that grows from a point below the shelf. Every leaf is
 * folded along its midrib, carries veins, throws a wide shadow and a close one on the leaf behind
 * and catches light on its upper rim. Three loose petals lie in front of everything.
 *
 * The pale fan stands still. Each leaf of the front fan sways a degree or two around the root,
 * in a time of its own. The petals drift to and fro and up and down and turn a little, every
 * one of these in a different time, so no petal comes the same way twice.
 *
 * The design once had seed discs on thin stems between the leaves. They read as eyes and were
 * taken out (17.11.2026); there are none here.
 */
object Bloom : Picture("bloom", "Bloom") {

    // One leaf is drawn upright in a measure of its own, around the point FAN far below its tip,
    // and then set on the screen: turned around FAN, made smaller, and moved so that FAN lies on
    // the root of its fan.
    private const val LEAF_LEFT = 1150f
    private const val LEAF_TOP = 25f
    private const val LEAF_RIGHT = 1850f
    private const val LEAF_FOOT = 1275f
    private const val LEAF_MIDDLE = 1500f
    private const val FAN_X = 1500f
    private const val FAN_Y = 1150f

    // The front fan: its root lies in the window the screen leaves open, above the shelf, right
    // of the clock, below the bar.
    private const val SET_X = 1290f
    private const val SET_Y = 790f
    private const val FAN_SIZE = 0.62f

    // The fan behind: larger, its root below the upper edge of the shelf.
    private const val BACK_X = 1300f
    private const val BACK_Y = 900f
    private const val BACK_SIZE = 0.78f

    // The design gives its blurs as a spread, Android wants a radius, about 1.7 times as much.
    private const val WIDE_BLUR = 110f
    private const val CLOSE_BLUR = 15f

    private class Leaf(val angle: Float, val colors: IntArray, val stops: FloatArray)

    private fun leafShape() = Path().apply {
        val split = LEAF_TOP + 775f
        arcTo(RectF(LEAF_LEFT, LEAF_TOP, LEAF_RIGHT, LEAF_TOP + 1550f), 180f, 180f)
        arcTo(RectF(LEAF_LEFT, split - 475f, LEAF_RIGHT, split + 475f), 0f, 180f)
        close()
    }

    private fun leaves() = listOf(
        Leaf(-64f, intArrayOf(Look.wall2, Look.wall3, Look.wall3), floatArrayOf(0f, 0.7f, 1f)),
        Leaf(-41f, intArrayOf(Look.wall1, Look.wall2, Look.wall3), floatArrayOf(0f, 0.45f, 1f)),
        Leaf(-18f, intArrayOf(Look.wall4, Look.wall1, Look.wall2), floatArrayOf(0f, 0.4f, 0.85f)),
        Leaf(5f, intArrayOf(Look.wall1, Look.wall2, Look.wall3), floatArrayOf(0f, 0.5f, 1f)),
        Leaf(28f, intArrayOf(Look.wall4, Look.wall2, Look.wall3), floatArrayOf(0f, 0.55f, 1f)),
    )

    /** The fan behind keeps only about half of its own tones; the rest is the ground, which sets it back. */
    private fun backLeaves(): List<Leaf> {
        val share = if (Look.light) 0.50f else 0.46f
        fun pale(vararg colors: Int) = IntArray(colors.size) { mix(colors[it], Look.wallBase, share) }
        return listOf(
            Leaf(-81f, pale(Look.wall3, Look.wall3, Look.wall2), floatArrayOf(0f, 0.6f, 1f)),
            Leaf(43f, pale(Look.wall1, Look.wall2, Look.wall3), floatArrayOf(0f, 0.5f, 1f)),
            Leaf(63f, pale(Look.wall2, Look.wall3, Look.wall3), floatArrayOf(0f, 0.6f, 1f)),
            Leaf(83f, pale(Look.wall4, Look.wall2, Look.wall3), floatArrayOf(0f, 0.5f, 1f)),
        )
    }

    /** Veins: from the midrib outwards and towards the tip, seven on either side. The outline of the leaf cuts them. */
    private fun veins() = Path().apply {
        for (k in 0 until 7) {
            val y = 1130f - k * 145f
            for (side in intArrayOf(-1, 1)) {
                moveTo(LEAF_MIDDLE, y)
                cubicTo(LEAF_MIDDLE + side * 110f, y - 40f, LEAF_MIDDLE + side * 250f, y - 150f, LEAF_MIDDLE + side * 400f, y - 330f)
            }
        }
    }

    /** How far each leaf of the front fan sways to either side, in degrees, and in how many seconds. */
    private val sways = listOf(13f to 1.5f, 17f to -1.3f, 11f to 1.7f, 19f to -1.4f, 15f to 1.6f)

    /**
     * A loose petal: where it lies, how it is turned and how large it is, and for its drift to
     * either side, its rise and fall and its turning the seconds and the reach of each.
     */
    private class Petal(
        val x: Float, val y: Float, val turned: Float, val size: Float,
        val secondsX: Float, val reachX: Float, val secondsY: Float, val reachY: Float, val secondsTurn: Float, val reachTurn: Float,
    )

    private val petals = listOf(
        Petal(1790f, 250f, 28f, 1f, 71f, 70f, 97f, 30f, 53f, 16f),
        Petal(1560f, 420f, -36f, 0.72f, 83f, -56f, 61f, 36f, 47f, -22f),
        Petal(1440f, 200f, 70f, 0.58f, 89f, 64f, 67f, -22f, 59f, 18f),
    )

    override fun ground(canvas: Canvas) {
        canvas.drawColor(Look.wallBase)
        // A breath of the picture's own colors, so the ground is never flat.
        Wallpaper.field(canvas, 0.72f, 0.55f, 1400f, Look.wall2, if (Look.light) 0.20f else 0.16f)
        Wallpaper.field(canvas, 0.05f, 1.0f, 1100f, Look.wall3, if (Look.light) 0.14f else 0.12f)

        // The fan behind. In the design it sways by less than a degree as one sheet. Here it
        // stands still: it is far and pale, and the TV has sheets of that size only for what is near.
        val shape = leafShape()
        canvas.save()
        canvas.translate(BACK_X - FAN_X * BACK_SIZE, BACK_Y - FAN_Y * BACK_SIZE)
        canvas.scale(BACK_SIZE, BACK_SIZE)
        for (it in backLeaves()) {
            canvas.save()
            canvas.rotate(it.angle, FAN_X, FAN_Y)
            leaf(canvas, shape, it, null)
            canvas.restore()
        }
        canvas.restore()
    }

    override fun pieces(): List<Piece> {
        val out = ArrayList<Piece>()
        val shape = leafShape()
        val veins = veins()
        // An upright leaf with the room its shadows take. Every sheet holds its leaf upright
        // and is turned to its place in the fan only when it is shown: an upright leaf fits a
        // far smaller sheet than a leaning one.
        fun onScreen(l: Float, t: Float, r: Float, b: Float) = RectF(
            SET_X + (l - FAN_X) * FAN_SIZE, SET_Y + (t - FAN_Y) * FAN_SIZE, SET_X + (r - FAN_X) * FAN_SIZE, SET_Y + (b - FAN_Y) * FAN_SIZE,
        )
        leaves().forEachIndexed { i, leaf ->
            val (seconds, reach) = sways[i]
            out.add(
                Sheet(
                    // The wide shadow lies 64 to the left and 28 down and runs out over about 130.
                    onScreen(LEAF_LEFT - 200f, LEAF_TOP - 100f, LEAF_RIGHT + 70f, LEAF_FOOT + 160f),
                    move = { t, m -> m.setRotate(leaf.angle + Scene.swing(t, seconds, reach), SET_X, SET_Y) },
                ) { c ->
                    c.translate(SET_X - FAN_X * FAN_SIZE, SET_Y - FAN_Y * FAN_SIZE)
                    c.scale(FAN_SIZE, FAN_SIZE)
                    leaf(c, shape, leaf, veins)
                },
            )
        }
        for (loose in petals) {
            // Room for the petal however it is turned, and for its shadow.
            val room = 92f * loose.size
            out.add(
                Sheet(
                    RectF(loose.x - room, loose.y - room, loose.x + room, loose.y + room),
                    move = { t, m ->
                        m.setRotate(Scene.swing(t, loose.secondsTurn, loose.reachTurn), loose.x, loose.y)
                        m.postTranslate(Scene.swing(t, loose.secondsX, loose.reachX), Scene.swing(t, loose.secondsY, loose.reachY))
                    },
                ) { petal(it, loose) },
            )
        }
        return out
    }

    /**
     * One leaf, standing upright in the leaf's own measure, with the shadows it casts. With
     * [veins] it is a leaf of the front fan; without, one of the fan behind, which has only the
     * midrib, weaker shadows and a thinner rim of light.
     */
    private fun leaf(canvas: Canvas, shape: Path, it: Leaf, veins: Path?) {
        val front = veins != null
        val light = if (Look.light) 0.30f else 0.14f
        val dark = if (Look.light) 0.07f else 0.20f
        val paint = Wallpaper.fill()
        // The shadows fall to the left, onto the leaf before this one: a wide one that says how
        // far the leaf stands off, and a close one that draws its edge.
        if (front) {
            Wallpaper.shadow(canvas, shape, -64f, 28f, WIDE_BLUR, Look.wallShadow * 1.25f)
            Wallpaper.shadow(canvas, shape, -14f, 7f, CLOSE_BLUR, Look.wallShadow * 0.9f)
        } else {
            Wallpaper.shadow(canvas, shape, -50f, 24f, WIDE_BLUR, Look.wallShadow * 0.9f)
            Wallpaper.shadow(canvas, shape, -12f, 6f, CLOSE_BLUR, Look.wallShadow * 0.6f)
        }
        paint.shader = LinearGradient(0f, LEAF_TOP, 0f, LEAF_FOOT, it.colors, it.stops, Shader.TileMode.CLAMP)
        canvas.drawPath(shape, paint)

        canvas.save()
        canvas.clipPath(shape)
        // Across the leaf: lit where it faces the light, darker where the next leaf will cover it.
        paint.shader = LinearGradient(
            LEAF_LEFT, 0f, LEAF_RIGHT, 0f,
            intArrayOf(alpha(Color.WHITE, if (Look.light) 0.20f else 0.12f), alpha(Color.WHITE, 0f), alpha(Color.BLACK, 0f), alpha(Color.BLACK, if (Look.light) 0.06f else 0.20f)),
            floatArrayOf(0f, 0.42f, 0.42f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(LEAF_LEFT, LEAF_TOP, LEAF_RIGHT, 1300f, paint)
        // The fold along the midrib: the right half turns away from the light and is darkest at the fold.
        paint.shader = LinearGradient(LEAF_MIDDLE, 0f, 1740f, 0f, alpha(Color.BLACK, if (Look.light) 0.07f else 0.16f), alpha(Color.BLACK, 0f), Shader.TileMode.CLAMP)
        canvas.drawRect(LEAF_MIDDLE, LEAF_TOP, LEAF_RIGHT, 1300f, paint)
        paint.shader = null

        // Veins and midrib are pressed into the paper: a line of light, and beside it one of shade.
        if (veins != null) {
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f
                strokeCap = Paint.Cap.ROUND
            }
            line.color = alpha(Color.BLACK, dark)
            canvas.save()
            canvas.translate(2.5f, 3f)
            canvas.drawPath(veins, line)
            canvas.restore()
            line.color = alpha(Color.WHITE, light)
            canvas.drawPath(veins, line)
        }
        // The midrib runs from the foot to a point just below the tip, shade to its right, light to its left.
        paint.color = alpha(Color.BLACK, dark)
        canvas.drawPath(wedge(1505f, if (front) 1513f else 1512f), paint)
        paint.color = alpha(Color.WHITE, light)
        canvas.drawPath(wedge(if (front) 1494f else 1495f, 1505f), paint)

        // A thin edge of light along the upper rim. The outline cuts the stroke, so only its inner half shows.
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = if (front) 7f else 5f
            shader = LinearGradient(0f, LEAF_TOP, 0f, 640f, alpha(Color.WHITE, if (Look.light) 0.60f else 0.34f), alpha(Color.WHITE, 0f), Shader.TileMode.CLAMP)
        }
        canvas.drawPath(shape, rim)
        canvas.restore()
    }

    /** A long thin triangle on the midrib, from two points at the foot of the leaf up to its tip. */
    private fun wedge(left: Float, right: Float) = Path().apply {
        moveTo(left, LEAF_FOOT)
        lineTo(LEAF_MIDDLE, 60f)
        lineTo(right, LEAF_FOOT)
        close()
    }

    /** A petal with its shadow: a small leaf, lighter on its left half, with a fine line down its middle. */
    private fun petal(canvas: Canvas, it: Petal) {
        canvas.translate(it.x, it.y)
        canvas.rotate(it.turned)
        canvas.scale(it.size, it.size)
        val shape = Path().apply {
            moveTo(0f, -52f)
            cubicTo(30f, -30f, 34f, 18f, 0f, 52f)
            cubicTo(-34f, 18f, -30f, -30f, 0f, -52f)
            close()
        }
        val leftEdge = Path().apply {
            moveTo(0f, -52f)
            cubicTo(-30f, -30f, -34f, 18f, 0f, 52f)
        }
        Wallpaper.shadow(canvas, shape, -10f, 16f, 9.5f, Look.wallShadow * 1.1f)
        val paint = Wallpaper.fill()
        // From the upper left to the lower right of the petal, 48 wide and 104 high: the gradient
        // is given for a square of one by one and stretched over the petal, as the design has it.
        val light = mix(Look.wall4, Color.WHITE, if (Look.light) 0.55f else if (Look.phase == Phase.NIGHT) 0.82f else 0.66f)
        paint.shader = LinearGradient(0.2f, 0f, 0.8f, 1f, light, mix(Look.wall1, Look.wall4, 0.55f), Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(48f, 104f)
                postTranslate(-24f, -52f)
            })
        }
        canvas.drawPath(shape, paint)
        paint.shader = null
        paint.color = alpha(Color.WHITE, if (Look.light) 0.30f else 0.14f)
        canvas.drawPath(leftEdge, paint)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            strokeCap = Paint.Cap.ROUND
        }
        line.color = alpha(Color.BLACK, if (Look.light) 0.07f else 0.20f)
        canvas.drawLine(1f, -46f, 1f, 46f, line)
        line.color = alpha(Color.WHITE, if (Look.light) 0.60f else 0.34f)
        canvas.drawPath(leftEdge, line)
    }
}
