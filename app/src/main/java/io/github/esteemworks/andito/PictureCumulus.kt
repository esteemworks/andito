package io.github.esteemworks.andito

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Cumulus: five banks of cloud of cut paper, one behind the other, under a sun or a moon that is
 * a disc of paper in front of three larger sheets and partly hidden by the second bank. Each
 * bank is a sheet of round bumps with a lit rim, and a lower fold of the same bank in front of
 * it. A hot air balloon of seven paper gores floats between the banks, a second one in the
 * middle distance and a third far away.
 *
 * Paper with depth (06.12.2026, artboard CumulusPaper): depth comes mostly from the air and from
 * the bumps growing towards the viewer. The blur is mild: the light and the farthest bank 2, the
 * puffs 1.6, the far balloon 1.5 so that it stays a balloon, the next bank 1.1, the third bank
 * and the middle balloon 0.6; the near banks and the balloon stay sharp. The far balloons are
 * veiled by the air, the farther the more. Bands of air part the far banks and lie in front of
 * the middle balloon. The light rises low on the left in the morning and sets right of the
 * middle, in a wider glow. Under the shelf the near banks settle into their body tone.
 *
 * What moves: the four nearer banks drift sideways, each by its own measure and the near ones
 * furthest; two groups of loose puffs high up drift against each other; the balloon rises,
 * sinks and sways a little, the middle one drifts slowly; birds cross the sky by day and stars
 * flicker at night. The sky, the light with its sheets, the far balloon and the farthest bank
 * stand still: the TV can afford about six sheets as wide as the screen, and the farthest bank
 * drifted by eight pixels only.
 */
object Cumulus : Picture("cumulus", "Cumulus") {

    private class Light(val x: Float, val y: Float, val r: Float, val color: Int, val rim: Int)

    private fun light(): Light {
        val (x, y, r) = when (Look.phase) {
            Phase.MORNING -> Triple(760f, 470f, 92f)
            Phase.DAY -> Triple(1150f, 400f, 70f)
            Phase.EVENING -> Triple(1240f, 478f, 104f)
            Phase.NIGHT -> Triple(1140f, 390f, 58f)
        }
        val warm = mix(Look.wall1, Look.wall4, 0.6f)
        val color = when (Look.phase) {
            Phase.NIGHT -> 0xFFE9ECFF.toInt()
            Phase.DAY -> mix(Color.WHITE, 0xFFFFE2A0.toInt(), 0.55f)
            Phase.MORNING -> mix(Color.WHITE, 0xFFFFC27A.toInt(), 0.40f)
            Phase.EVENING -> mix(Color.WHITE, warm, 0.42f)
        }
        val rim = if (Look.phase == Phase.NIGHT) mix(color, Look.wall4, 0.82f)
        else mix(color, if (Look.light) 0xFFFFA860.toInt() else warm, if (Look.light) 0.45f else 0.70f)
        return Light(x, y, r, color, rim)
    }

    private val night get() = Look.phase == Phase.NIGHT
    private val air get() = mix(Look.wall4, Look.wallBase, 0.5f)
    private val skyAir get() = mix(Look.wall4, Look.wallBase, if (Look.light) 0.55f else 0.42f)
    private val horizon get() = mix(Look.wall1, Look.wallBase, if (Look.light) 0.6f else 0.5f)
    private val ink get() = mix(Look.wall3, Color.BLACK, if (Look.light) 0.42f else 0.30f)
    private val rimLight get() = if (Look.light) 0.6f else 0.34f

    // Cloud tones: far banks take the color of the air, near banks the full tone of the world; every top is lit.
    private val full get() = if (Look.light) mix(Look.wall3, Look.wall2, 0.55f) else mix(mix(Look.wall2, Look.wall3, 0.35f), Color.BLACK, 0.72f)
    private fun body(n: Float) = mix(full, air, (if (Look.light) 0.18f else 0.3f) + (if (Look.light) 0.72f else 0.7f) * min(1f, n))
    private fun top(n: Float, sun: Light) =
        if (Look.light) mix(mix(Color.WHITE, sun.color, 0.5f), body(n), 0.62f)
        else mix(mix(Look.wall1, sun.color, 0.5f), body(n), if (night) 0.36f else 0.5f)
    private fun bottom(n: Float) = mix(body(n), if (Look.light) mix(Look.wall3, Color.BLACK, 0.8f) else Color.BLACK, 0.6f)

    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    private fun line(width: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }

    // ----- heaps of circles -----

    /** A circle of a heap: its middle and its radius. */
    private class Ball(val x: Float, val y: Float, val r: Float)

    /**
     * A heap of circles over a ground line. Its upper outline is made of arcs; where no circle
     * reaches above the ground line, the line itself is the edge, so no bump ever ends in a straight drop.
     */
    private class Heap(val balls: List<Ball>, val ground: (Float) -> Float) {
        private fun yOf(id: Int, x: Float): Float {
            if (id < 0) return ground(x)
            val c = balls[id]
            val dx = x - c.x
            return if (abs(dx) >= c.r) c.y else c.y - sqrt(c.r * c.r - dx * dx)
        }

        /** Which circle is uppermost at [x], or -1 where the ground line is. */
        private fun topAt(x: Float): Int {
            var y = ground(x)
            var id = -1
            balls.forEachIndexed { j, c ->
                if (abs(x - c.x) < c.r) {
                    val yy = yOf(j, x)
                    if (yy < y) {
                        y = yy
                        id = j
                    }
                }
            }
            return id
        }

        fun heightAt(x: Float) = yOf(topAt(x), x)

        /** The outline from [xa] to [xb], open at its ends. */
        fun outline(xa: Float, xb: Float): Path {
            val path = Path()
            var cur = topAt(xa)
            var last = xa
            path.moveTo(xa, yOf(cur, xa))
            fun seg(id: Int, x: Float) {
                if (id < 0) {
                    var gx = last + 10f
                    while (gx < x) {
                        path.lineTo(gx, ground(gx))
                        gx += 10f
                    }
                    path.lineTo(x, ground(x))
                } else if (x > last) {
                    // Over the top of the circle from where the outline met it to where it leaves it.
                    val c = balls[id]
                    // Both angles lie on the upper half, from -180 to 0. A point at the very height
                    // of the middle on the left came out as +180, and the arc then went the long way
                    // round, under the circle: a bowl hung below the cloud (17.11.2026).
                    fun upper(a: Float) = if (a > 0f) a - 360f else a
                    val from = upper(Math.toDegrees(atan2((yOf(id, last) - c.y).toDouble(), (last - c.x).toDouble())).toFloat())
                    val to = upper(Math.toDegrees(atan2((yOf(id, x) - c.y).toDouble(), (x - c.x).toDouble())).toFloat())
                    path.arcTo(RectF(c.x - c.r, c.y - c.r, c.x + c.r, c.y + c.r), from, (to - from).coerceIn(0f, 180f), false)
                }
                last = x
            }
            var x = xa + 2f
            while (x <= xb) {
                val id = topAt(x)
                if (id != cur) {
                    seg(cur, x - 1f)
                    path.lineTo(x - 1f, yOf(id, x - 1f))
                    cur = id
                }
                x += 2f
            }
            seg(cur, xb)
            return path
        }
    }

    // ----- the banks -----

    /** Where a bank piles up: the middle, the height and the width of the pile. */
    private class Pile(val x: Float, val high: Float, val wide: Float)

    /** One bank: its base line, its smallest and largest bump, how near it is, and where it piles up. */
    private class Def(val y: Float, val small: Float, val large: Float, val near: Float, val piles: List<Pile>)

    /** The second bank piles up beside the light, so that it always hides a part of the disc. */
    private fun defs(sun: Light) = listOf(
        Def(540f, 14f, 30f, 0.0f, listOf(Pile(1500f, 50f, 260f), Pile(300f, 22f, 300f))),
        Def(600f, 22f, 46f, 0.22f, listOf(Pile(sun.x + sun.r * 1.3f, 570f - (sun.y - sun.r * 0.1f), 110f), Pile(250f, 40f, 240f), Pile(1850f, 70f, 200f))),
        Def(668f, 34f, 70f, 0.46f, listOf(Pile(1760f, 190f, 170f), Pile(760f, 70f, 200f), Pile(80f, 60f, 220f))),
        Def(748f, 50f, 100f, 0.72f, listOf(Pile(330f, 150f, 230f), Pile(1250f, 70f, 260f), Pile(2000f, 90f, 200f))),
        Def(850f, 70f, 140f, 0.96f, listOf(Pile(1560f, 130f, 280f), Pile(-40f, 110f, 260f), Pile(900f, 40f, 300f))),
    )

    /** How far each bank drifts to either side, and in how many seconds. The farthest stands still in the ground. */
    private val drifts = listOf(0f to 0f, -13f to 93f, 19f to 80f, -27f to 68f, 38f to 57f)

    /** How soft each bank is: the three far ones mildly, the near ones sharp. */
    private val softness = floatArrayOf(Depth.FAR, 1.1f, 0.6f, 0f, 0f)

    /** How strong the band of air is that lies at the foot of the bank before each one. */
    private val airs = floatArrayOf(0f, 1f, 0.9f)

    /** Where the far balloon and the middle one stand, and how large they are. */
    private const val FAR_X = 1020f
    private const val FAR_Y = 400f
    private const val FAR_SIZE = 0.2f
    private const val MID_X = 400f
    private const val MID_Y = 452f
    private const val MID_SIZE = 0.44f

    /** One fold of a bank: circles strung along a ground line that is lifted where the bank piles up. */
    private fun fold(dice: Dice, y0: Float, small: Float, large: Float, piles: List<Pile>, k: Float): Heap {
        val ground = { x: Float -> y0 - piles.fold(0f) { s, l -> s + l.high * k * exp(-((x - l.x) / l.wide) * ((x - l.x) / l.wide)) } }
        val balls = ArrayList<Ball>()
        var x = -290f
        while (x < 2210f) {
            val r = small + dice.next() * (large - small)
            val cy = ground(x) + r * (0.1f + dice.next() * 0.35f)
            balls.add(Ball(x, cy, r))
            if (dice.next() < 0.5f) {
                val q = r * (0.42f + dice.next() * 0.2f)
                val ox = (dice.next() - 0.5f) * r
                balls.add(Ball(x + ox, cy - r * 0.78f, q))
            }
            x += r * (0.7f + dice.next() * 0.5f)
        }
        return Heap(balls, ground)
    }

    private class Bank(val index: Int, val def: Def, val back: Heap, val rim: Path, val shape: Path, val rim2: Path, val shape2: Path, val highest: Float)

    private fun closed(outline: Path) = Path(outline).apply {
        lineTo(2190f, 1170f)
        lineTo(-270f, 1170f)
        close()
    }

    /** Cuts one bank, its back fold and its lower front fold, from a run of numbers of its own. */
    private fun bank(index: Int, sun: Light): Bank {
        val def = defs(sun)[index]
        val dice = Dice(41 + index * 17)
        val back = fold(dice, def.y, def.small, def.large, def.piles, 1f)
        val front = fold(dice, def.y + def.large * 0.75f, def.small, def.large, def.piles.map { Pile(it.x + 50f, it.high, it.wide * 1.25f) }, 0.55f)
        val rim = back.outline(-270f, 2190f)
        val rim2 = front.outline(-270f, 2190f)
        val bounds = RectF()
        rim.computeBounds(bounds, true)
        return Bank(index, def, back, rim, closed(rim), rim2, closed(rim2), bounds.top)
    }

    /**
     * One bank: each fold casts its shadow upwards on what lies behind, has a lit rim along its
     * top, a body a little lower that darkens downwards, and a line of light along its outline.
     */
    private fun bank(canvas: Canvas, bank: Bank, sun: Light) {
        val def = bank.def
        val n = def.near
        val lift = 5f + n * 10f
        val blur = if (bank.index < 3) 5f else 12f
        val high = def.piles.maxOf { it.high }
        val p = paint()
        fun ply(shape: Path, outline: Path, n: Float, dark: Float, from: Float, to: Float, edge: Float, width: Float) {
            Wallpaper.shadow(canvas, shape, 0f, -lift, blur, Look.wallShadow * dark)
            p.shader = null
            p.color = top(n, sun)
            canvas.drawPath(shape, p)
            canvas.save()
            canvas.translate(0f, lift)
            p.shader = LinearGradient(
                0f, from, 0f, to,
                intArrayOf(mix(top(n, sun), body(n), edge), body(n), bottom(n)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawPath(shape, p)
            canvas.restore()
            p.shader = null
            canvas.drawPath(outline, line(width, alpha(sun.color, rimLight * (if (width < 2.5f) 0.7f else 1f))))
        }
        ply(bank.shape, bank.rim, n, 0.62f, def.y - high - def.large, def.y + 260f, 0.45f, 2.5f)
        ply(bank.shape2, bank.rim2, n + 0.1f, 0.5f, def.y - high * 0.55f - def.large * 0.25f, def.y + 300f, 0.4f, 2f)
    }

    // ----- puffs and balloons -----

    /** A loose puff: four circles over a flat belly. */
    private fun puff(cx: Float, cy: Float, s: Float): Path {
        val balls = listOf(Ball(cx - s * 0.62f, cy, s * 0.3f), Ball(cx - s * 0.2f, cy - s * 0.3f, s * 0.42f), Ball(cx + s * 0.28f, cy - s * 0.2f, s * 0.36f), Ball(cx + s * 0.66f, cy, s * 0.24f))
        return Heap(balls) { cy }.outline(cx - s, cx + s).apply { close() }
    }

    /** A group of puffs that drift together: one small sheet, 1.6 soft, for they lie far off in the sky. */
    private fun puffs(spots: List<Triple<Float, Float, Float>>, seconds: Float, reach: Float, sun: Light): Sheet {
        val shapes = spots.map { (x, y, s) -> puff(x, y, s) }
        // The highest bump reaches 0.72 of the size above the belly; below it lie the darker underside and the shadow.
        val at = RectF(
            spots.minOf { it.first - it.third } - 16f, spots.minOf { it.second - it.third * 0.72f } - 4f,
            spots.maxOf { it.first + it.third } + 16f, spots.maxOf { it.second } + 9f + 12f,
        )
        val upper = top(0f, sun)
        val under = mix(body(0f), skyAir, 0.6f)
        return Sheet(at, move = { t, m -> m.setTranslate(Scene.swing(t, seconds, reach), 0f) }, soft = 1.6f) { canvas ->
            val p = paint()
            for (shape in shapes) {
                Wallpaper.shadow(canvas, shape, 0f, 9f, 5f, Look.wallShadow * 0.6f)
                p.color = upper
                canvas.drawPath(shape, p)
                canvas.save()
                canvas.translate(0f, 6f)
                p.color = under
                canvas.drawPath(shape, p)
                canvas.restore()
            }
        }
    }

    /** The outline of the balloon's envelope, drawn around its middle with a radius of 100. */
    private fun envelope() = Path().apply {
        moveTo(-100f, 0f)
        arcTo(RectF(-100f, -100f, 100f, 100f), 180f, 180f, false)
        cubicTo(100f, 55f, 42f, 95f, 22f, 128f)
        lineTo(-22f, 128f)
        cubicTo(-42f, 95f, -100f, 55f, -100f, 0f)
        close()
    }

    /** One gore between two meridians, each a squeezed copy of the outline. */
    private fun gore(a: Float, b: Float) = Path().apply {
        moveTo(0f, -100f)
        arcTo(RectF(-abs(b) * 100f, -100f, abs(b) * 100f, 100f), -90f, if (b > 0) 90f else -90f, false)
        cubicTo(b * 100f, 55f, b * 42f, 95f, b * 22f, 128f)
        lineTo(a * 22f, 128f)
        cubicTo(a * 42f, 95f, a * 100f, 55f, a * 100f, 0f)
        arcTo(RectF(-abs(a) * 100f, -100f, abs(a) * 100f, 100f), if (a > 0) 0f else 180f, if (a > 0) -90f else 90f, false)
        close()
    }

    private val meridians = floatArrayOf(-1f, -0.8f, -0.47f, -0.15f, 0.15f, 0.47f, 0.8f, 1f)

    /** The gores and the shade laid over them for roundness, in the balloon's own measure. */
    private fun envelopeOf(canvas: Canvas) {
        val colors = intArrayOf(Look.wall2, Look.wall3, Look.wall1, Look.wall2, Look.wall1, Look.wall3, Look.wall2)
        val p = paint()
        for (i in colors.indices) {
            p.color = colors[i]
            canvas.drawPath(gore(meridians[i], meridians[i + 1]), p)
        }
        p.shader = LinearGradient(
            -100f, 0f, 100f, 0f,
            intArrayOf(alpha(Color.WHITE, 0.18f), alpha(Color.WHITE, 0f), alpha(Color.BLACK, 0f), alpha(Color.BLACK, 0.34f)),
            floatArrayOf(0f, 0.4f, 0.55f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawPath(envelope(), p)
        p.shader = null
        p.color = ink
        canvas.drawPath(Path().apply { moveTo(-22f, 128f); lineTo(22f, 128f); lineTo(17f, 140f); lineTo(-17f, 140f); close() }, p)
    }

    /**
     * The balloon in the middle distance, between the far one and the near one in size and in
     * haze: a breath of the air lies over its envelope. It drifts slowly to and fro.
     */
    private fun middleBalloon(): Sheet = Sheet(
        RectF(MID_X - 48f, MID_Y - 48f, MID_X + 48f, MID_Y + 86f),
        move = { t, m -> m.setTranslate(Scene.swing(t, 83f, 11f), Scene.swing(t, 83f, -5.5f)) },
        soft = 0.6f,
    ) { canvas ->
        canvas.save()
        canvas.translate(MID_X, MID_Y)
        canvas.scale(MID_SIZE, MID_SIZE)
        envelopeOf(canvas)
        val p = paint()
        canvas.drawPath(Path().apply { moveTo(-16f, 140f); lineTo(-12f, 164f); moveTo(16f, 140f); lineTo(12f, 164f) }, line(3f, ink))
        p.color = mix(ink, Look.wall2, 0.6f)
        canvas.drawRoundRect(-14f, 164f, 14f, 186f, 3f, 3f, p)
        p.color = alpha(skyAir, 0.22f)
        canvas.drawPath(envelope(), p)
        canvas.restore()
    }

    /** A breath of the horizon's own color across the picture, at [top] and 160 high, so two planes part. */
    private fun air(canvas: Canvas, top: Float, strength: Float) {
        val c = horizon
        val p = paint()
        p.shader = LinearGradient(0f, top, 0f, top + 160f, intArrayOf(alpha(c, 0f), alpha(c, 0.16f * strength), alpha(c, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-200f, top, 2120f, top + 160f, p)
    }

    /** Towards the bottom, where the shelf lies, the body tone of the nearest bank settles over the picture. */
    private fun calm(canvas: Canvas) {
        val c = body(1f)
        val p = paint()
        p.shader = LinearGradient(0f, 780f, 0f, 1080f, intArrayOf(alpha(c, 0f), alpha(c, 0.5f), alpha(c, 0.7f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-300f, 780f, 2220f, 1180f, p)
    }

    /** The balloon: it rises and sinks, and sways around the middle of its envelope. */
    private fun balloon(): Sheet = Sheet(
        // The envelope, its shadow 16 right and 20 down with its blur, and the basket below.
        RectF(1400f, 230f, 1636f, 512f),
        move = { t, m ->
            m.setRotate(Scene.swing(t, 19f, 1.5f), 1500f, 330f)
            m.postTranslate(0f, Scene.swing(t, 46f, 17f))
        },
    ) { canvas ->
        canvas.save()
        canvas.translate(1500f, 330f)
        canvas.scale(0.96f, 0.96f)
        Wallpaper.shadow(canvas, envelope(), 16f, 20f, 12f, Look.wallShadow * 0.55f)
        envelopeOf(canvas)
        val p = paint()
        canvas.drawPath(Path().apply { moveTo(-16f, 140f); lineTo(-12f, 164f); moveTo(16f, 140f); lineTo(12f, 164f); moveTo(0f, 140f); lineTo(0f, 164f) }, line(1.6f, ink))
        p.color = mix(ink, Look.wall2, 0.6f)
        canvas.drawRoundRect(-14f, 164f, 14f, 186f, 3f, 3f, p)
        p.color = ink
        canvas.drawRoundRect(-15.5f, 162f, 15.5f, 167f, 2.5f, 2.5f, p)
        canvas.restore()
    }

    // ----- the picture -----

    override fun ground(canvas: Canvas) {
        val sun = light()
        val p = paint()
        p.shader = LinearGradient(0f, 0f, 0f, 640f, intArrayOf(Look.wallBase, skyAir, horizon), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        // A wide glow around the light, bright close to it and long in running out.
        val glare = if (night) 0.16f else if (Look.light) 0.55f else 0.34f
        p.shader = RadialGradient(
            sun.x, sun.y, sun.r * (if (night) 6f else 9f),
            intArrayOf(alpha(sun.color, glare * 1.7f), alpha(sun.color, glare), alpha(sun.color, glare * 0.22f), alpha(sun.color, 0f)),
            floatArrayOf(0f, 0.08f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null

        // Three sheets behind the disc, each casting its shadow on the one behind it. In the
        // design they rose and sank by a few pixels; here they stand still, as in Dunes. Sheets
        // and disc are as soft as the farthest bank in front of them (06.12.2026).
        val ring = if (Look.light) mix(sun.color, horizon, 0.55f) else mix(sun.color, skyAir, 0.30f)
        val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        fun sheet(radius: Float, shown: Float, dark: Float) {
            shade.maskFilter = BlurMaskFilter(30f, BlurMaskFilter.Blur.NORMAL)
            shade.color = alpha(Color.BLACK, (Look.wallShadow * dark).coerceIn(0f, 1f))
            canvas.drawCircle(sun.x, sun.y + 14f, radius, shade)
            p.color = alpha(ring, shown)
            canvas.drawCircle(sun.x, sun.y, radius, Depth.soft(p, Depth.FAR))
            p.maskFilter = null
        }
        sheet(sun.r * 3.9f, 0.38f, 0.5f)
        sheet(sun.r * 2.7f, 0.5f, 0.55f)
        sheet(sun.r * 1.75f, 0.7f, 0.6f)
        shade.maskFilter = BlurMaskFilter(12f, BlurMaskFilter.Blur.NORMAL)
        shade.color = alpha(Color.BLACK, (Look.wallShadow * 0.9f).coerceIn(0f, 1f))
        canvas.drawCircle(sun.x, sun.y + 8f, sun.r, shade)
        p.shader = RadialGradient(sun.x - sun.r * 0.25f, sun.y - sun.r * 0.25f, sun.r * 1.3f, sun.color, sun.rim, Shader.TileMode.CLAMP)
        canvas.drawCircle(sun.x, sun.y, sun.r, Depth.soft(p, Depth.FAR))
        p.maskFilter = null
        p.shader = null

        // A balloon far away, veiled by the air. In the design it drifted by a few pixels; so
        // small, it may stand still.
        Depth.softly(canvas, RectF(FAR_X - 24f, FAR_Y - 24f, FAR_X + 24f, FAR_Y + 40f), 1.5f) {
            it.save()
            it.translate(FAR_X, FAR_Y)
            it.scale(FAR_SIZE, FAR_SIZE)
            envelopeOf(it)
            val q = paint()
            q.color = ink
            it.drawRoundRect(-15f, 160f, 15f, 184f, 3f, 3f, q)
            q.color = alpha(skyAir, 0.45f)
            it.drawPath(envelope(), q)
            it.drawRoundRect(-15f, 160f, 15f, 184f, 3f, 3f, q)
            it.restore()
        }

        // The farthest bank, soft as a whole. Below the base line of the next bank nothing of it is ever seen.
        val far = bank(0, sun)
        Depth.softly(canvas, RectF(-20f, far.highest - 30f, 1940f, defs(sun)[1].y + 40f), softness[0]) { bank(it, far, sun) }
        air(canvas, defs(sun)[0].y - 100f, airs[1])
    }

    override fun pieces(): List<Piece> {
        val sun = light()
        val out = ArrayList<Piece>()
        if (night) out.add(stars(sun))
        // Loose puffs high in the sky, in two groups that drift against each other.
        out.add(puffs(listOf(Triple(650f, 446f, 64f), Triple(1010f, 196f, 50f)), 101f, 64f, sun))
        out.add(puffs(listOf(Triple(1790f, 236f, 78f)), 87f, -52f, sun))
        val defs = defs(sun)
        for (i in 1..4) {
            if (i == 3) {
                out.add(middleBalloon())
                out.add(balloon())
            }
            val bank = bank(i, sun)
            val (reach, seconds) = drifts[i]
            // Above the outline lies the shadow, moved up and blurred. Below the base line of the
            // next bank nothing of this one is ever seen; the sheet ends a good way below it, so
            // that its end stays hidden through glass too. The third bank also carries the band
            // of air at its foot, behind it, and the one in front of it.
            var top = bank.highest - (5f + bank.def.near * 10f) - (if (i < 3) 12f else 24f) - 4f
            if (i == 2) top = minOf(top, defs[1].y - 100f)
            val bottom = if (i < 4) defs[i + 1].y + 160f else 1100f
            out.add(
                Sheet(
                    RectF(-abs(reach) - 8f, top, 1928f + abs(reach), bottom),
                    move = { t, m -> m.setTranslate(Scene.swing(t, seconds, reach), 0f) },
                    soft = softness[i],
                ) {
                    if (i == 2) air(it, defs[1].y - 100f, airs[2])
                    bank(it, bank, sun)
                    // The band of air between the far banks and the near ones, over the third bank.
                    if (i == 2) air(it, 568f, 0.8f)
                    // Under the shelf the near banks settle into their body tone.
                    if (i >= 3) {
                        it.save()
                        it.clipPath(Path(bank.shape).apply { op(bank.shape2, Path.Op.UNION) })
                        calm(it)
                        it.restore()
                    }
                },
            )
        }
        // The birds come last: they fly in front of every sheet. As the first piece they flew
        // behind the hills wherever their way dipped below a crest (17.11.2026).
        if (!night) out.add(
            flock(
                listOf(
                    Bird(1230f, 226f, 16f, 0.9f, 5.3f), Bird(1282f, 198f, 13f, 0.76f, 4.1f), Bird(1316f, 242f, 14.5f, 1.05f, 6.2f),
                    Bird(1372f, 212f, 11f, 0.9f, 4.1f), Bird(1186f, 258f, 11.5f, 0.76f, 5.3f), Bird(1414f, 250f, 10f, 1.05f, 6.2f),
                    Bird(1338f, 176f, 9f, 0.9f, 5.3f),
                ),
                alpha(ink, 0.8f), seconds = 125f, ahead = 58f, fromX = 790f, fromY = 60f, toX = -480f, toY = -310f,
            ),
        )

        return out
    }

    /**
     * The stars. In the design they lie behind the moon, its sheets, the far balloon and the
     * farthest bank, which are all in the ground here, and the stars are drawn over it. So a star
     * behind the moon, the balloon or the bank is left out, and one behind a sheet is dimmed by
     * what it covers. The puffs and the nearer banks are sheets and cover the stars themselves.
     */
    private fun stars(sun: Light): Live {
        class Star(val x: Float, val y: Float, val r: Float, val light: Float, val seconds: Float, val start: Float)
        val farBank = bank(0, sun).back
        val places = Dice(11)
        val times = Dice(12)
        val all = ArrayList<Star>()
        for (i in 0 until 130) {
            val x = 420f + places.next() * 1500f
            val y = places.next() * 520f
            val r = 0.9f + places.next() * 1.5f
            val light = 0.25f + places.next() * 0.55f
            val start = times.next() * 6.28f
            val away = sqrt((x - sun.x) * (x - sun.x) + (y - sun.y) * (y - sun.y))
            if (away < sun.r + 2f || y > farBank.heightAt(x) - 2f) continue
            if (x in FAR_X - 22f..FAR_X + 22f && y in FAR_Y - 24f..FAR_Y + 40f) continue
            var veil = 1f
            if (away < sun.r * 3.9f) veil *= 0.62f
            if (away < sun.r * 2.7f) veil *= 0.5f
            if (away < sun.r * 1.75f) veil *= 0.3f
            all.add(Star(x, y, r, light * veil, 5f + 2f * (i % 3), start))
        }
        val point = Paint(Paint.ANTI_ALIAS_FLAG)
        return Live { canvas, t ->
            for (star in all) {
                point.color = alpha(Color.WHITE, star.light * (0.675f + 0.325f * sin(2 * Math.PI.toFloat() * t / star.seconds + star.start)))
                canvas.drawCircle(star.x, star.y, star.r, point)
            }
        }
    }
}
