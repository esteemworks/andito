package io.github.esteemworks.andito

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.hypot

/**
 * Bloom: a fan of five paper leaves around one root, each lying on the one before it, in front
 * of a larger and paler fan of four that grows from a point below the shelf. Every leaf is
 * folded along its midrib, carries veins, throws a wide shadow and a close one on the leaf behind
 * and catches light on its upper rim.
 *
 * Paper with depth (06.12.2026, artboard BloomPaper): three planes of leaves. Farthest, two tall
 * plain leaves that keep only a quarter of their own tone, the softest of all; then the pale fan,
 * a breath soft, its midrib fainter; then the front fan, full and sharp. Bands of the air of the
 * hour part the planes, a wide glow lies behind them all, and towards the shelf the picture calms
 * down. The petals lie at three depths: a large near one with the longest and softest shadow, a
 * middle one, and a small pale soft one that has fallen between the two fans.
 *
 * The planes behind stand still. Each leaf of the front fan sways a degree or two around the
 * root, in a time of its own. The petals drift to and fro and up and down and turn a little,
 * every one of these in a different time, so no petal comes the same way twice.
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

    // The farthest plane: two tall leaves from a root further right and lower still.
    private const val FAR_X = 1560f
    private const val FAR_Y = 1010f
    private const val FAR_SIZE = 0.92f

    // The design gives its blurs as a spread, Android wants a radius, about 1.7 times as much.
    private const val WIDE_BLUR = 110f
    private const val CLOSE_BLUR = 15f

    /** How near a leaf stands: in the front fan, in the fan behind, or in the farthest plane. */
    private enum class Depthness { FRONT, BACK, FARTHEST }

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

    /** The fan behind keeps a little less than half of its own tones; the rest is the ground, which sets it back. */
    private fun backLeaves(): List<Leaf> {
        val share = if (Look.light) 0.46f else 0.42f
        fun pale(vararg colors: Int) = IntArray(colors.size) { mix(colors[it], Look.wallBase, share) }
        return listOf(
            Leaf(-81f, pale(Look.wall3, Look.wall3, Look.wall2), floatArrayOf(0f, 0.6f, 1f)),
            Leaf(43f, pale(Look.wall1, Look.wall2, Look.wall3), floatArrayOf(0f, 0.5f, 1f)),
            Leaf(63f, pale(Look.wall2, Look.wall3, Look.wall3), floatArrayOf(0f, 0.6f, 1f)),
            Leaf(83f, pale(Look.wall4, Look.wall2, Look.wall3), floatArrayOf(0f, 0.5f, 1f)),
        )
    }

    /**
     * The farthest plane keeps only about a quarter of its own tones. In the light hours the rest
     * is the ground; after dark it is the ground with a breath of the hour's light in it, so the
     * leaves stand in the air rather than sink into the dark.
     */
    private fun farthestLeaves(): List<Leaf> {
        val share = if (Look.light) 0.26f else 0.30f
        val air = if (Look.light) Look.wallBase else mix(Look.wallBase, mix(Look.wall4, Look.wallBase, 0.45f), 0.7f)
        fun pale(vararg colors: Int) = IntArray(colors.size) { mix(colors[it], air, share) }
        return listOf(
            Leaf(-24f, pale(Look.wall2, Look.wall3, Look.wall3), floatArrayOf(0f, 0.6f, 1f)),
            Leaf(16f, pale(Look.wall1, Look.wall2, Look.wall3), floatArrayOf(0f, 0.55f, 1f)),
        )
    }

    private val night get() = Look.phase == Phase.NIGHT

    /** The light of the picture: a wide glow high behind all leaves. */
    private val glow get() = mix(Color.WHITE, Look.wall4, if (Look.light) 0.70f else if (night) 0.60f else 0.50f)

    private val glare
        get() = when (Look.phase) {
            Phase.MORNING -> 0.50f
            Phase.DAY -> 0.45f
            Phase.EVENING -> 0.42f
            Phase.NIGHT -> 0.26f
        }

    /** The air of the hour, in the bands between the planes and over the fallen petal. */
    private val mist get() = if (Look.light) mix(Color.WHITE, Look.wall4, 0.60f) else mix(Look.wall4, Look.wallBase, if (night) 0.35f else 0.45f)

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
     * either side, its rise and fall and its turning the seconds and the reach of each. Its
     * shadow lies [shadowX], [shadowY] off and is [blur] soft, in the petal's own measure: the
     * nearer the petal, the farther off and the softer its shadow.
     */
    private class Petal(
        val x: Float, val y: Float, val turned: Float, val size: Float,
        val secondsX: Float, val reachX: Float, val secondsY: Float, val reachY: Float, val secondsTurn: Float, val reachTurn: Float,
        val shadowX: Float, val shadowY: Float, val blur: Float,
    ) {
        /** Room for the petal however it is turned, and for its shadow, which turns and grows with it. */
        val room: Float get() = size * (52f + hypot(shadowX, shadowY) + 3 * (0.58f * blur + 0.5f)) + 4f
    }

    // The near two, in front of the fan.
    private val petals = listOf(
        Petal(1790f, 250f, 28f, 1.22f, 71f, 70f, 97f, 30f, 53f, 16f, -16f, 26f, 19f),
        Petal(1560f, 420f, -36f, 0.78f, 83f, -56f, 61f, 36f, 47f, -22f, -9f, 14f, 9.5f),
    )

    /** The small one that has fallen between the two fans. */
    private val fallen = Petal(1770f, 610f, 70f, 0.62f, 89f, 64f, 67f, -22f, 59f, 18f, -5f, 8f, 9.5f)

    override fun ground(canvas: Canvas) {
        canvas.drawColor(Look.wallBase)
        // A breath of the picture's own colors, so the ground is never flat.
        Wallpaper.field(canvas, 0.72f, 0.55f, 1400f, Look.wall2, if (Look.light) 0.20f else 0.16f)
        Wallpaper.field(canvas, 0.05f, 1.0f, 1100f, Look.wall3, if (Look.light) 0.14f else 0.12f)
        val p = Wallpaper.fill()
        p.shader = RadialGradient(
            1340f, 280f, 1000f,
            intArrayOf(alpha(glow, glare * 0.95f), alpha(glow, glare * 0.55f), alpha(glow, glare * 0.12f), alpha(glow, 0f)),
            floatArrayOf(0f, 0.08f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)

        // The two planes behind. In the design each sways by less than a degree as one sheet.
        // Here they stand still: they are far and pale, and the TV has sheets of that size only
        // for what is near. Each leaf is soft at its outline, the farthest the softest.
        val shape = leafShape()
        fan(canvas, shape, farthestLeaves(), FAR_X, FAR_Y, FAR_SIZE, Depthness.FARTHEST)
        band(canvas, 380f, 0.2f)
        fan(canvas, shape, backLeaves(), BACK_X, BACK_Y, BACK_SIZE, Depthness.BACK)
        band(canvas, 560f, 0.18f)
        calm(canvas)
    }

    /** A fan of leaves that stands still, its root at ([x], [y]). */
    /**
     * What [draw] paints, soft at its outline: drawn sharp on a layer of its own, then cut by
     * [mask], the outline filled [softness] soft. Far planes of the artboard are soft as a whole;
     * a blur of whole planes in pixels took the TV seconds, so here the outline alone is soft, which
     * is what the eye reads, and the platform does it at once.
     */
    private fun softEdged(canvas: Canvas, bounds: RectF, softness: Float, mask: (Canvas, Paint) -> Unit, draw: () -> Unit) {
        if (softness <= 0f) return draw()
        canvas.saveLayer(bounds, null)
        draw()
        canvas.saveLayer(bounds, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        mask(canvas, Depth.soft(Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }, softness))
        canvas.restore()
        canvas.restore()
    }

    private fun fan(canvas: Canvas, shape: Path, leaves: List<Leaf>, x: Float, y: Float, size: Float, depth: Depthness) {
        canvas.save()
        canvas.translate(x - FAN_X * size, y - FAN_Y * size)
        canvas.scale(size, size)
        for (it in leaves) {
            canvas.save()
            canvas.rotate(it.angle, FAN_X, FAN_Y)
            leaf(canvas, shape, it, depth, null)
            canvas.restore()
        }
        canvas.restore()
    }

    /** A band of the air of the hour across the picture, 160 high, that parts two planes. */
    private fun band(canvas: Canvas, top: Float, strength: Float) {
        val c = mist
        val p = Wallpaper.fill()
        p.shader = LinearGradient(0f, top, 0f, top + 160f, intArrayOf(alpha(c, 0f), alpha(c, strength), alpha(c, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-40f, top, 1960f, top + 160f, p)
    }

    /** Towards the shelf the picture fades a little into its ground and calms down. */
    private fun calm(canvas: Canvas) {
        val c = Look.wallBase
        val p = Wallpaper.fill()
        p.shader = LinearGradient(0f, 780f, 0f, 1080f, intArrayOf(alpha(c, 0f), alpha(c, 0.32f), alpha(c, 0.6f)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-40f, 760f, 1960f, 1080f, p)
    }

    override fun pieces(): List<Piece> {
        val out = ArrayList<Piece>()
        val shape = leafShape()
        val veins = veins()
        out.add(petalSheet(fallen, near = false))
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
                    val dx = SET_X - FAN_X * FAN_SIZE
                    val dy = SET_Y - FAN_Y * FAN_SIZE
                    c.save()
                    c.translate(dx, dy)
                    c.scale(FAN_SIZE, FAN_SIZE)
                    leaf(c, shape, leaf, Depthness.FRONT, veins)
                    // The calm towards the shelf lies on the leaf as on the ground. The sheet is
                    // turned to its place only when shown, so the calm is turned back here.
                    c.clipPath(shape)
                    c.scale(1 / FAN_SIZE, 1 / FAN_SIZE)
                    c.translate(-dx, -dy)
                    c.rotate(-leaf.angle, SET_X, SET_Y)
                    calm(c)
                    c.restore()
                },
            )
        }
        for (loose in petals) out.add(petalSheet(loose, near = true))
        return out
    }

    /** A petal's sheet. The fallen petal is soft, blurred once into its sheet. */
    private fun petalSheet(loose: Petal, near: Boolean): Sheet {
        val room = loose.room
        return Sheet(
            RectF(loose.x - room, loose.y - room, loose.x + room, loose.y + room),
            move = { t, m ->
                m.setRotate(Scene.swing(t, loose.secondsTurn, loose.reachTurn), loose.x, loose.y)
                m.postTranslate(Scene.swing(t, loose.secondsX, loose.reachX), Scene.swing(t, loose.secondsY, loose.reachY))
            },
            soft = if (near) 0f else 1f,
        ) { petal(it, loose, near) }
    }

    /**
     * One leaf, standing upright in the leaf's own measure, with the shadows it casts. A leaf of
     * the front fan has [veins]. One of the fan behind has only the midrib, fainter, weaker
     * shadows and a thinner rim of light. One of the farthest plane has only its fill, its light
     * across, a thin rim and one wide faint shadow.
     */
    private fun leaf(canvas: Canvas, shape: Path, it: Leaf, depth: Depthness, veins: Path?) {
        val front = depth == Depthness.FRONT
        val faint = if (front) 1f else 0.6f
        val light = (if (Look.light) 0.30f else 0.14f) * faint
        val dark = (if (Look.light) 0.07f else 0.20f) * faint
        // The shadows fall to the left, onto the leaf before this one: a wide one that says how
        // far the leaf stands off, and a close one that draws its edge.
        when (depth) {
            Depthness.FRONT -> {
                Wallpaper.shadow(canvas, shape, -64f, 28f, WIDE_BLUR, Look.wallShadow * 1.25f)
                Wallpaper.shadow(canvas, shape, -14f, 7f, CLOSE_BLUR, Look.wallShadow * 0.9f)
            }
            Depthness.BACK -> {
                Wallpaper.shadow(canvas, shape, -50f, 24f, WIDE_BLUR, Look.wallShadow * 0.9f)
                Wallpaper.shadow(canvas, shape, -12f, 6f, CLOSE_BLUR, Look.wallShadow * 0.6f)
            }
            Depthness.FARTHEST -> Wallpaper.shadow(canvas, shape, -30f, 14f, WIDE_BLUR, Look.wallShadow * 0.55f)
        }
        val softness = when (depth) {
            Depthness.FRONT -> 0f
            Depthness.BACK -> 1f
            Depthness.FARTHEST -> Depth.FAR
        }
        softEdged(canvas, RectF(LEAF_LEFT - 2f, LEAF_TOP - 2f, LEAF_RIGHT + 2f, 1302f), softness, { c, p -> c.drawPath(shape, p) }) {
            leafBody(canvas, shape, it, depth, veins, light, dark)
        }
    }

    private fun leafBody(canvas: Canvas, shape: Path, it: Leaf, depth: Depthness, veins: Path?, light: Float, dark: Float) {
        val front = depth == Depthness.FRONT
        val paint = Wallpaper.fill()
        paint.shader = LinearGradient(0f, LEAF_TOP, 0f, LEAF_FOOT, it.colors, it.stops, Shader.TileMode.CLAMP)
        canvas.drawPath(shape, paint)

        canvas.save()
        canvas.clipPath(shape)
        if (depth == Depthness.FARTHEST) {
            canvas.saveLayerAlpha(LEAF_LEFT, LEAF_TOP, LEAF_RIGHT, 1300f, (0.6f * 255).toInt())
            across(canvas, paint)
            canvas.restore()
            rim(canvas, shape, 4f, 0.7f)
            canvas.restore()
            return
        }
        across(canvas, paint)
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

        rim(canvas, shape, if (front) 7f else 5f, 1f)
        canvas.restore()
    }

    /** Across the leaf: lit where it faces the light, darker where the next leaf will cover it. */
    private fun across(canvas: Canvas, paint: Paint) {
        paint.shader = LinearGradient(
            LEAF_LEFT, 0f, LEAF_RIGHT, 0f,
            intArrayOf(alpha(Color.WHITE, if (Look.light) 0.20f else 0.12f), alpha(Color.WHITE, 0f), alpha(Color.BLACK, 0f), alpha(Color.BLACK, if (Look.light) 0.06f else 0.20f)),
            floatArrayOf(0f, 0.42f, 0.42f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(LEAF_LEFT, LEAF_TOP, LEAF_RIGHT, 1300f, paint)
        paint.shader = null
    }

    /** A thin edge of light along the upper rim. The outline cuts the stroke, so only its inner half shows. */
    private fun rim(canvas: Canvas, shape: Path, width: Float, strength: Float) {
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = width
            shader = LinearGradient(0f, LEAF_TOP, 0f, 640f, alpha(Color.WHITE, (if (Look.light) 0.60f else 0.34f) * strength), alpha(Color.WHITE, 0f), Shader.TileMode.CLAMP)
        }
        canvas.drawPath(shape, rim)
    }

    /** A long thin triangle on the midrib, from two points at the foot of the leaf up to its tip. */
    private fun wedge(left: Float, right: Float) = Path().apply {
        moveTo(left, LEAF_FOOT)
        lineTo(LEAF_MIDDLE, 60f)
        lineTo(right, LEAF_FOOT)
        close()
    }

    /**
     * A petal with its shadow: a small leaf, lighter on its left half. A [near] petal has a fine
     * line down its middle and a lit edge; the fallen one lies in the air of the hour instead.
     */
    private fun petal(canvas: Canvas, it: Petal, near: Boolean) {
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
        Wallpaper.shadow(canvas, shape, it.shadowX, it.shadowY, it.blur, Look.wallShadow * if (near) 1.1f else 0.8f)
        val paint = Wallpaper.fill()
        // From the upper left to the lower right of the petal, 48 wide and 104 high: the gradient
        // is given for a square of one by one and stretched over the petal, as the design has it.
        val light = mix(Look.wall4, Color.WHITE, if (Look.light) 0.55f else if (night) 0.82f else 0.66f)
        paint.shader = LinearGradient(0.2f, 0f, 0.8f, 1f, light, mix(Look.wall1, Look.wall4, 0.55f), Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(48f, 104f)
                postTranslate(-24f, -52f)
            })
        }
        canvas.drawPath(shape, paint)
        paint.shader = null
        if (!near) {
            paint.color = alpha(mist, 0.3f)
            canvas.drawPath(shape, paint)
        }
        paint.color = alpha(Color.WHITE, if (Look.light) 0.30f else 0.14f)
        canvas.drawPath(leftEdge, paint)
        if (!near) return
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
