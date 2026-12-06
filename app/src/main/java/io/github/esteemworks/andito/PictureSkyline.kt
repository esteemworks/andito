package io.github.esteemworks.andito

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Skyline: a city cut from four sheets of paper, from far to near, under a sun or a moon that is a
 * paper disc in front of three larger sheets. Sky, light and the farthest row of buildings stand
 * still. The three nearer rows drift sideways, each by its own measure and the near ones furthest,
 * with their windows drawn into them. Two long low clouds drift between the rows. In the dark
 * hours a few groups of windows go dark and light again, two beacons on the tallest towers blink
 * and stars flicker over the city.
 *
 * Paper with depth (06.12.2026, artboard SkylinePaper): the light stands behind the farthest row,
 * as soft as it (2), the second row and its cloud are 1 soft, the nearer ones sharp, and a breath
 * of the horizon's air lies before the second and third row. The third row stands on a river now:
 * the city is mirrored in it, the light shimmers on it, and after dark the windows glow in the
 * water. The nearest row only frames the two lower corners, big and cut by the edges, so the
 * river lies open between them. Under the shelf the tone of the nearest row settles over all.
 *
 * Drawn first in Claude Design (artboard Skyline). The artboard has a third cloud right behind
 * the second row; it stands still here, drawn into the ground, and the artboard's six window
 * groups that go dark are four, the two on the nearest row stay lit (they lie under the glass).
 */
object Skyline : Picture("skyline", "Skyline") {

    private class Light(val x: Float, val y: Float, val r: Float, val color: Int, val rim: Int)

    /** Where the light stands at this hour, how large it looks and its colors. */
    private fun light(): Light {
        val (x, y, r) = when (Look.phase) {
            Phase.MORNING -> Triple(800f, 372f, 92f)
            Phase.DAY -> Triple(1420f, 190f, 70f)
            Phase.EVENING -> Triple(1540f, 390f, 110f)
            Phase.NIGHT -> Triple(1390f, 205f, 58f)
        }
        val color = when (Look.phase) {
            Phase.NIGHT -> 0xFFE9ECFF.toInt()
            Phase.DAY -> mix(Color.WHITE, 0xFFFFE2A0.toInt(), 0.55f)
            Phase.MORNING -> mix(Color.WHITE, 0xFFFFC27A.toInt(), 0.40f)
            Phase.EVENING -> mix(Color.WHITE, warm, 0.42f)
        }
        val rim = if (night) mix(color, Look.wall4, 0.82f)
        else mix(color, if (Look.light) 0xFFFFA860.toInt() else warm, if (Look.light) 0.45f else 0.70f)
        return Light(x, y, r, color, rim)
    }

    private val night get() = Look.phase == Phase.NIGHT
    private val dark get() = !Look.light
    private val warm get() = mix(Look.wall1, Look.wall4, 0.6f)
    private val air get() = mix(Look.wall4, Look.wallBase, 0.5f)
    private val skyAir get() = mix(Look.wall4, Look.wallBase, if (Look.light) 0.55f else 0.42f)
    private val horizon get() = mix(Look.wall1, Look.wallBase, if (Look.light) 0.6f else 0.5f)

    /** The light in the windows: the warm tone of the world in the dark hours, a glint of the sun by day. */
    private fun lamp(sun: Light) = if (dark) mix(Color.WHITE, warm, 0.42f) else sun.color

    private val beacon get() = if (dark) mix(Color.WHITE, mix(Look.wall1, Look.wall4, 0.45f), 0.3f) else mix(mix(Look.wall2, Look.wall3, 0.4f), Color.BLACK, 0.82f)

    /** The share of windows that are lit. */
    private val share get() = when (Look.phase) {
        Phase.EVENING -> 0.5f
        Phase.NIGHT -> 0.3f
        else -> 0.06f
    }

    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    // ----- the city -----

    private class Hero(val x0: Float, val x1: Float, val top: Float, val kind: String)

    /**
     * How one row of buildings is made: where its foot lies, how wide and tall its blocks are, how
     * flat, how often a gap opens, how large its roof things are, which kinds of roof it has, its
     * windows (width, height, step across, step down, how far down they go), the towers that
     * stand at a fixed place, and where it leaves the view open.
     */
    private class Plan(
        val ground: Float, val w0: Float, val w1: Float, val h0: Float, val h1: Float, val flat: Float,
        val gap: Float, val g0: Float, val g1: Float, val k: Float, val kinds: Array<String>,
        val win: FloatArray?, val heroes: List<Hero>, val open: FloatArray? = null,
    )

    private val plans = listOf(
        Plan(600f, 24f, 54f, 130f, 320f, 0f, 0.6f, 8f, 36f, 0.6f, arrayOf("flat", "flat", "flat", "step", "spire", "antenna", "slant"), null, emptyList()),
        Plan(
            690f, 50f, 112f, 150f, 365f, 0f, 0.3f, 6f, 26f, 0.85f, arrayOf("flat", "step", "step2", "spire", "antenna", "slant", "crown", "step"),
            floatArrayOf(5f, 8f, 12f, 16f, 650f), listOf(Hero(1206f, 1286f, 228f, "heroA")),
        ),
        // The third row stands on the river.
        Plan(
            740f, 72f, 150f, 120f, 340f, 0f, 0.25f, 8f, 30f, 1f, arrayOf("flat", "step", "tank", "antenna", "crown", "slant", "step2", "tank"),
            floatArrayOf(7f, 11f, 16f, 21f, 760f), listOf(Hero(1642f, 1742f, 300f, "heroB")),
        ),
        // The nearest row only frames the two lower corners, big and cut by the edges; the river lies open between.
        Plan(
            1100f, 140f, 220f, 370f, 440f, 0.8f, 0.12f, 10f, 30f, 1.35f, arrayOf("roof", "roof", "roof", "step", "roof"),
            floatArrayOf(11f, 15f, 24f, 30f, 1010f), emptyList(), open = floatArrayOf(430f, 1530f),
        ),
    )

    /** How soft each row is as a whole: the farther, the softer. The artboard's 0.5 for the third is less than a pixel shows. */
    private val softness = floatArrayOf(Depth.FAR, 1f, 0f, 0f)

    /** How near each row is: the far ones take on the color of the air. */
    private val near = floatArrayOf(0f, 0.3f, 0.62f, 1f)

    /** How far each row drifts to either side, and in how many seconds. The first one stands still in the ground. */
    private val drifts = listOf(0f to 92f, -8f to 78f, 13f to 66f, -20f to 54f)

    /** Windows that go dark and light again as one group: seconds of one round, and how far into it they start. */
    private val rounds = listOf(23f to 0f, 31f to 12f, 37f to 5f, 43f to 27f, 29f to 18f, 53f to 40f)

    /** Only the first four groups go dark: they lie on the second and third row. Those of the nearest row stay lit. */
    private const val GROUPS = 4

    /** A group of windows: the row in the block where it begins, its number, and its windows as left, top, right, bottom. */
    private class Group(val r0: Int, val number: Int) {
        val rects = ArrayList<Float>()
    }

    private class Block(val x0: Float, val x1: Float, val top: Float, val kind: String) {
        var flick: Group? = null
    }

    /**
     * One row cut out: its outline with all roof things, the edges that catch the light, the
     * windows, those lit, the groups that go dark; with an open view, where its buildings end on
     * the left of it and begin again on the right.
     */
    private class Row(
        val outline: Path, val edge: Path, val panes: Path, val lamps: Path, val groups: List<Group>,
        val minY: Float, val ground: Float, val windows: Boolean, val leftEnd: Float, val rightStart: Float,
    )

    /** The city: its four rows, and the strokes of light on the river (each x from, x to, y, width, how much shows). */
    private class City(val rows: List<Row>, val shimmer: List<FloatArray>)

    private fun round(v: Float) = floor(v + 0.5f)

    private fun smoothStep(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    /** How tall the city may stand at x: low under the clock, highest right of the middle, a little lower at the right edge. */
    private fun rise(x: Float) = 0.4f + 0.6f * smoothStep(520f, 1120f, x) - 0.26f * smoothStep(1500f, 1980f, x)

    /**
     * All four rows, cut as the artboard cuts them. The order in which the dice are asked is the
     * artboard's, so the city comes out as designed. The side the light stands on decides which
     * edges are lit, and the hour how many windows. In the dark hours the window groups that do
     * not go dark here are simply lit. The strokes of light on the river come last from the dice.
     */
    private fun city(sx: Float, share: Float, dark: Boolean): City {
        val dice = Dice(29)
        fun r(a: Float, b: Float) = dice.between(a, b)
        fun rnd() = dice.next()
        var flickN = 0
        val rows = ArrayList<Row>()
        for ((si, c) in plans.withIndex()) {
            val k = c.k
            val blocks = ArrayList<Block>()
            var x = -150f
            var hi = 0
            while (x < 2075f) {
                val open = c.open
                if (open != null && x > open[0] && x < open[1]) {
                    x = open[1]
                    continue
                }
                val w = round(r(c.w0, c.w1))
                val hero = c.heroes.getOrNull(hi)
                if (hero != null && x + w > hero.x0 - 8) {
                    blocks.add(Block(hero.x0, hero.x1, hero.top, hero.kind))
                    x = hero.x1 + round(r(6f, 16f))
                    hi++
                    continue
                }
                val top = round(c.ground - r(c.h0, c.h1) * (c.flat + (1 - c.flat) * rise(x + w / 2)))
                blocks.add(Block(x, x + w, top, c.kinds[floor(rnd() * c.kinds.size).toInt().coerceAtMost(c.kinds.size - 1)]))
                x += w + if (rnd() < c.gap) round(r(c.g0, c.g1)) else 0f
            }

            // Two blocks per row whose windows go dark and light again as one group.
            val groups = ArrayList<Group>()
            val win = c.win
            if (win != null) {
                val cand = blocks.filter {
                    val mid = (it.x0 + it.x1) / 2
                    mid > 700 && mid < 1850 && it.x1 - it.x0 >= win[2] * 3.4f && it.top < (if (si == 3) 720f else win[4] - win[3] * 7)
                }
                for (q in floatArrayOf(0.28f, 0.72f)) {
                    val b = cand.getOrNull(floor(cand.size * q).toInt())
                    if (b != null && b.flick == null) {
                        val g = Group(if (si == 3) 0 else 1 + floor(rnd() * 4).toInt(), ++flickN)
                        b.flick = g
                        groups.add(g)
                    }
                }
            }

            val pts = ArrayList<PointF>()
            pts.add(PointF(-160f, c.ground))
            val extra = Path()
            val edge = Path()
            val panes = Path()
            val lamps = Path()
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
                edge.moveTo(x1, y1)
                edge.lineTo(x2, y2)
            }
            fun rect(path: Path, rx: Float, ry: Float, rw: Float, rh: Float) =
                path.addRect(min(rx, rx + rw), min(ry, ry + rh), max(rx, rx + rw), max(ry, ry + rh), Path.Direction.CW)
            fun box(bx: Float, by: Float, bw: Float, bh: Float) {
                rect(extra, bx, by - bh, bw, bh)
                line(bx, by - bh, bx + bw, by - bh)
                if (sx > bx + bw / 2) line(bx + bw, by - bh, bx + bw, by) else line(bx, by - bh, bx, by)
            }
            fun tank(tx: Float, ty: Float, s: Float) {
                val bw = 30 * s
                val bh = 24 * s
                val lg = 13 * s
                val cn = 10 * s
                val y0 = ty - lg - bh
                rect(extra, tx - bw * 0.42f, ty - lg, 3 * s, lg)
                rect(extra, tx + bw * 0.42f - 3 * s, ty - lg, 3 * s, lg)
                extra.moveTo(tx - bw / 2, y0)
                extra.lineTo(tx, y0 - cn)
                extra.lineTo(tx + bw / 2, y0)
                extra.lineTo(tx + bw / 2, y0 + bh)
                extra.lineTo(tx - bw / 2, y0 + bh)
                extra.close()
                if (sx > tx) {
                    line(tx, y0 - cn, tx + bw / 2, y0)
                    line(tx + bw / 2, y0, tx + bw / 2, y0 + bh)
                } else {
                    line(tx - bw / 2, y0, tx, y0 - cn)
                    line(tx - bw / 2, y0, tx - bw / 2, y0 + bh)
                }
            }
            fun mast(mx: Float, my: Float, h: Float, s: Float) {
                rect(extra, mx - 1.5f * s, my - h, 3 * s, h)
                rect(extra, mx - 9 * s, my - h * 0.78f, 18 * s, 2.5f * s)
                rect(extra, mx - 6 * s, my - h * 0.56f, 12 * s, 2.5f * s)
                val ex = if (sx > mx) mx + 1.5f * s else mx - 1.5f * s
                line(ex, my - h, ex, my)
            }

            for (b in blocks) {
                val x0 = b.x0
                val x1 = b.x1
                val t = b.top
                val w = x1 - x0
                val cx = (x0 + x1) / 2
                var outline = arrayListOf(PointF(x0, t))
                var end = true
                fun p(px: Float, py: Float) = outline.add(PointF(px, py))
                when (b.kind) {
                    "heroA" -> {
                        p(x0 + 12, t); p(x0 + 12, t - 34); p(x0 + 24, t - 34); p(x0 + 24, t - 62); p(cx - 4, t - 62); p(cx, t - 118)
                        p(cx + 4, t - 62); p(x1 - 24, t - 62); p(x1 - 24, t - 34); p(x1 - 12, t - 34); p(x1 - 12, t)
                    }
                    "heroB" -> {
                        p(x0 + 16, t); p(x0 + 16, t - 22); p(cx - 2, t - 22); p(cx - 2, t - 104); p(cx + 2, t - 104); p(cx + 2, t - 22); p(x1 - 16, t - 22); p(x1 - 16, t)
                        rect(extra, cx - 9, t - 84, 18f, 2.5f)
                        rect(extra, cx - 6, t - 64, 12f, 2.5f)
                    }
                    "step", "step2", "spire" -> {
                        val a = w * r(0.12f, 0.22f)
                        val s = r(14f, 32f) * k
                        p(x0 + a, t); p(x0 + a, t - s)
                        if (b.kind == "step2") {
                            val a2 = w * r(0.1f, 0.16f)
                            val s2 = r(12f, 26f) * k
                            p(x0 + a + a2, t - s); p(x0 + a + a2, t - s - s2); p(x1 - a - a2, t - s - s2); p(x1 - a - a2, t - s)
                        }
                        if (b.kind == "spire") {
                            val hw = 2 + 2 * k
                            val sh = r(36f, 80f) * k
                            p(cx - hw, t - s); p(cx, t - s - sh); p(cx + hw, t - s)
                        }
                        p(x1 - a, t - s); p(x1 - a, t)
                    }
                    "antenna" -> {
                        val ax = x0 + w * r(0.25f, 0.75f)
                        val ah = r(28f, 64f) * k
                        p(ax - 1.5f, t); p(ax - 1.5f, t - ah); p(ax + 1.5f, t - ah); p(ax + 1.5f, t)
                    }
                    "crown" -> {
                        val bx = x0 + w * r(0.12f, 0.4f)
                        val bw = w * r(0.25f, 0.42f)
                        val bh = r(8f, 18f) * k
                        p(bx, t); p(bx, t - bh); p(bx + bw, t - bh); p(bx + bw, t)
                    }
                    "slant" -> {
                        val s = r(10f, 26f) * k
                        outline = if (rnd() < 0.5f) arrayListOf(PointF(x0, t), PointF(x1, t - s)) else arrayListOf(PointF(x0, t - s), PointF(x1, t))
                        end = false
                    }
                    "tank" -> tank(x0 + w * r(0.3f, 0.7f), t, k)
                    "roof" -> {
                        val n = 1 + floor(rnd() * 3).toInt()
                        for (j in 0 until n) {
                            val px = x0 + w * (j + r(0.28f, 0.72f)) / n
                            val pick = rnd()
                            when {
                                pick < 0.3f -> tank(px, t, k)
                                pick < 0.52f -> { val bw = r(24f, 40f) * k; val bh = r(10f, 18f) * k; box(px - 16 * k, t, bw, bh) }
                                pick < 0.74f -> mast(px, t, r(40f, 78f) * k, k)
                                pick < 0.88f -> box(px - 5 * k, t, 10 * k, r(22f, 38f) * k)
                                else -> box(px - 18 * k, t, 36 * k, 24 * k)
                            }
                        }
                    }
                }
                if (end) p(x1, t)

                if (win != null && w >= win[2] * 2.4f) {
                    val px = win[2]
                    val py = win[3]
                    val st = rnd()
                    val ww = if (st > 0.84f) px - 2 else win[0]
                    val wh = if (st < 0.16f) py - 3 else win[1]
                    val cols = floor((w - px * 0.9f + (px - ww)) / px).toInt()
                    val floors = min(40, floor((win[4] - t - py * 0.8f) / py).toInt())
                    val xa = x0 + (w - (cols * px - (px - ww))) / 2
                    val ya = t + py * 0.75f
                    val chance = share * r(0.4f, 1.3f)
                    val g = b.flick
                    for (row in 0 until floors) for (q in 0 until cols) {
                        val wx = xa + q * px
                        val wy = ya + row * py
                        val on = rnd() < chance
                        panes.addRect(wx, wy, wx + ww, wy + wh, Path.Direction.CW)
                        if (g != null && row >= g.r0 && row < g.r0 + 3) {
                            g.rects.add(wx); g.rects.add(wy); g.rects.add(wx + ww); g.rects.add(wy + wh)
                        } else if (on) lamps.addRect(wx, wy, wx + ww, wy + wh, Path.Direction.CW)
                    }
                }

                val last = pts[pts.size - 1]
                if (x0 > last.x + 0.5f) {
                    if (last.y != c.ground) pts.add(PointF(last.x, c.ground))
                    pts.add(PointF(x0, c.ground))
                }
                pts.addAll(outline)
            }
            val last = pts[pts.size - 1]
            if (last.y != c.ground) pts.add(PointF(last.x, c.ground))
            pts.add(PointF(2090f, c.ground))

            // The line of light: every edge that looks up or towards the side the light stands on,
            // but not the foot of the row where it runs along the ground between two buildings.
            var run = false
            var minY = c.ground
            for (i in 0 until pts.size - 1) {
                val a = pts[i]
                val b = pts[i + 1]
                val dx = b.x - a.x
                val dy = b.y - a.y
                val len = hypot(dx, dy)
                val ok = len > 0.01f && !(a.y == c.ground && b.y == c.ground) &&
                    (dy / len) * (if (sx > (a.x + b.x) / 2) 0.8f else -0.8f) + (dx / len) * 0.6f > 0.05f
                if (ok) {
                    if (!run) edge.moveTo(a.x, a.y)
                    edge.lineTo(b.x, b.y)
                }
                run = ok
                if (b.y < minY) minY = b.y
            }

            // In the dark hours the groups that do not go dark here are lit like the others.
            if (dark) for (g in groups) if (g.number > GROUPS) {
                var i = 0
                while (i < g.rects.size) {
                    lamps.addRect(g.rects[i], g.rects[i + 1], g.rects[i + 2], g.rects[i + 3], Path.Direction.CW)
                    i += 4
                }
            }

            val shape = Path()
            shape.moveTo(-160f, 1140f)
            for (pt in pts) shape.lineTo(pt.x, pt.y)
            shape.lineTo(2090f, 1140f)
            shape.close()
            shape.addPath(extra)
            val open = c.open
            val leftEnd = if (open == null) 2090f else blocks.filter { it.x0 <= open[0] }.maxOfOrNull { it.x1 } ?: -160f
            val rightStart = if (open == null) -160f else blocks.filter { it.x0 >= open[1] }.minOfOrNull { it.x0 } ?: 2090f
            rows.add(Row(shape, edge, panes, lamps, groups, minY, c.ground, win != null, leftEnd, rightStart))
        }
        // The light shimmers on the river below where it stands, in strokes that widen towards the shore.
        val shimmer = ArrayList<FloatArray>()
        for (i in 0 until 9) {
            val y = 752f + i * 12f + i * i * 1.2f
            val half = (60f + i * 16f) * r(0.6f, 1.1f)
            val cx = sx + r(-20f, 20f)
            shimmer.add(floatArrayOf(cx - half, cx + half, y, 2.2f + i * 0.35f, (if (Look.light) 0.7f else 0.55f) - i * 0.04f))
        }
        return City(rows, shimmer)
    }

    // ----- drawing -----

    override fun ground(canvas: Canvas) {
        val sun = light()
        val rows = city(sun.x, share, dark).rows
        val p = paint()
        p.shader = LinearGradient(0f, 0f, 0f, 760f, intArrayOf(Look.wallBase, skyAir, horizon), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        // The glow around the light: bright at the disc and falling away fast.
        val glare = if (night) 0.16f else if (Look.light) 0.55f else 0.34f
        p.shader = RadialGradient(
            sun.x, sun.y, sun.r * (if (night) 5f else 7f),
            intArrayOf(alpha(sun.color, (glare * 1.73f).coerceAtMost(1f)), alpha(sun.color, glare), alpha(sun.color, glare * 0.22f), alpha(sun.color, 0f)),
            floatArrayOf(0f, 0.08f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null

        // The light stands behind the farthest row, as soft as it: a sharp sun over a soft city
        // looked pasted on (06.12.2026). Both stand still.
        light(canvas, sun)
        drawRow(canvas, 0, rows[0], sun, softness[0])
        // A breath of the horizon's air before the second row, and the cloud right behind it,
        // which stands still too: two moving clouds are enough.
        mist(canvas, 520f)
        cloud(canvas, cloudPath(640f, 452f, 560f), softness[1])
    }

    /** The disc of light in front of three larger sheets, each casting its shadow on the one behind it; all of it as soft as the farthest row. */
    private fun light(canvas: Canvas, sun: Light) {
        val p = Depth.soft(paint(), Depth.FAR)
        val ring = if (Look.light) mix(sun.color, horizon, 0.55f) else mix(sun.color, skyAir, 0.30f)
        val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        fun sheet(radius: Float, shown: Float, dark: Float) {
            shade.maskFilter = BlurMaskFilter(30f, BlurMaskFilter.Blur.NORMAL)
            shade.color = alpha(Color.BLACK, (Look.wallShadow * dark).coerceIn(0f, 1f))
            canvas.drawCircle(sun.x, sun.y + 14f, radius, shade)
            p.color = alpha(ring, shown)
            canvas.drawCircle(sun.x, sun.y, radius, p)
        }
        sheet(sun.r * 3.9f, 0.38f, 0.5f)
        sheet(sun.r * 2.7f, 0.5f, 0.55f)
        sheet(sun.r * 1.75f, 0.7f, 0.6f)
        shade.maskFilter = BlurMaskFilter(12f, BlurMaskFilter.Blur.NORMAL)
        shade.color = alpha(Color.BLACK, (Look.wallShadow * 0.9f).coerceIn(0f, 1f))
        canvas.drawCircle(sun.x, sun.y + 8f, sun.r, shade)
        // The gradient's middle is kept off the middle of a pixel: a pixel exactly there came out black or
        // white on the Chromecast, a speck in the disc on the workbench's half-size sheets.
        p.shader = RadialGradient(sun.x - sun.r * 0.25f + 0.3f, sun.y - sun.r * 0.25f + 0.3f, sun.r * 1.3f, sun.color, sun.rim, Shader.TileMode.CLAMP)
        canvas.drawCircle(sun.x, sun.y, sun.r, p)
    }

    /** A breath of the horizon's air between two rows, so they part: 160 high, 0 to 16 percent to 0. */
    private fun mist(canvas: Canvas, top: Float) {
        val p = paint()
        p.shader = LinearGradient(0f, top, 0f, top + 160f, intArrayOf(alpha(horizon, 0f), alpha(horizon, 0.16f), alpha(horizon, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-40f, top, 1960f, top + 160f, p)
    }

    /** The color of a row's buildings: the far ones take on the color of the air. */
    private fun body(index: Int) = mix(mix(Look.wall3, Color.BLACK, if (Look.light) 0.86f else 0.62f), air, 0.25f + near[index] * 0.75f)

    /** How strongly the calm under the shelf lies at [y]: from y 770 down, 0 to 35 to 60 percent. */
    private fun calmAt(y: Float): Float {
        val u = ((y - 770f) / 310f).coerceIn(0f, 1f)
        return if (u < 0.45f) 0.35f * u / 0.45f else 0.35f + 0.25f * (u - 0.45f) / 0.55f
    }

    /** Under the shelf the tone of the nearest row settles over everything, from y 770 down. */
    private fun calm(canvas: Canvas, paint: Paint = paint()) {
        val c = body(3)
        paint.shader = LinearGradient(0f, 770f, 0f, 1080f, intArrayOf(alpha(c, 0f), alpha(c, 0.35f), alpha(c, 0.6f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-80f, 770f, 2000f, 1110f, paint)
    }

    /** The river before the third row: the sky of the hour in the water, the row mirrored in it, its windows glowing in it after dark. */
    private val mirror = Matrix().apply { setValues(floatArrayOf(1f, 0f, 0f, 0f, -0.55f, 1147f, 0f, 0f, 1f)) }

    private fun river(canvas: Canvas, row: Row, sun: Light) {
        val body = body(2)
        val p = paint()
        p.shader = LinearGradient(
            0f, 740f, 0f, 1000f,
            mix(mix(horizon, sun.color, 0.6f), body, if (Look.light) 0.6f else 0.45f), mix(body, Color.BLACK, if (Look.light) 0.9f else 0.7f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(-80f, 740f, 2000f, 1110f, p)
        p.shader = null
        canvas.save()
        canvas.clipRect(-80f, 741f, 2000f, 1110f)
        canvas.concat(mirror)
        p.color = alpha(mix(body, Color.BLACK, if (Look.light) 0.85f else 0.7f), 0.4f)
        canvas.drawPath(row.outline, p)
        if (dark && !row.lamps.isEmpty) {
            p.color = alpha(lamp(sun), 0.5f)
            p.maskFilter = BlurMaskFilter(5f, BlurMaskFilter.Blur.NORMAL)
            canvas.drawPath(row.lamps, p)
            p.maskFilter = null
        }
        canvas.restore()
        canvas.drawLine(-80f, 741f, 2000f, 741f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2f
            color = alpha(sun.color, if (Look.light) 0.55f else 0.30f)
        })
        // The water is whole from here down, so the calm needs no layer of its own.
        calm(canvas)
    }

    override fun pieces(): List<Piece> {
        val sun = light()
        val city = city(sun.x, share, dark)
        val rows = city.rows
        val lampColor = lamp(sun)
        val out = ArrayList<Piece>()
        if (night) out.add(stars(sun, rows[0]))
        for (i in 1..3) {
            if (i == 2) out.add(cloudSheet(cloudPath(1250f, 500f, 640f), 109f, -230f))
            if (i == 3) out.add(cloudSheet(cloudPath(300f, 640f, 560f), 83f, 260f))
            val row = rows[i]
            val (reach, seconds) = drifts[i]
            val bounds = RectF()
            row.outline.computeBounds(bounds, true)
            val room = abs(reach) + 30f
            val top = bounds.top - 10f - 2f * i - 40f
            val move = { t: Float, m: Matrix -> m.setTranslate(Scene.swing(t, seconds, reach), 0f) }
            when (i) {
                // The second row, 1 soft, with the breath of air before the third drawn over it:
                // it is level across the picture, so it may drift with the row.
                1 -> out.add(Sheet(RectF(-room, top, 1920f + room, 1100f), move = move, soft = softness[1]) {
                    drawRow(it, 1, row, sun, 0f)
                    mist(it, 610f)
                })
                // The third row with the river before it. The river drifts with the row, which
                // only keeps its mirror under it, and saves a sheet the width of the screen.
                2 -> out.add(Sheet(RectF(-room, top, 1920f + room, 1100f), move = move) {
                    drawRow(it, 2, row, sun, 0f)
                    river(it, row, sun)
                })
                // The nearest row: two sheets, one for each corner, the open river between them
                // costs nothing. Each is calmed under the shelf only where it lies, its shadow
                // included, in a layer of its own.
                else -> {
                    out.add(shimmer(city.shimmer, sun))
                    for (at in listOf(RectF(-room, top, row.leftEnd + 40f, 1100f), RectF(row.rightStart - 40f, top, 1920f + room, 1100f))) {
                        out.add(Sheet(at, move = move) {
                            it.saveLayer(at, null)
                            drawRow(it, 3, row, sun, 0f)
                            calm(it, paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) })
                            it.restore()
                        })
                    }
                }
            }
            // What lies on the row and is drawn anew takes the same drift, so it stays on its building.
            if (dark) for (g in row.groups) if (g.number <= GROUPS && g.rects.isNotEmpty()) {
                val (period, ahead) = rounds[g.number - 1]
                out.add(windowsGoingDark(g.rects.toFloatArray(), period, ahead, reach, seconds, lampColor))
            }
            if (i == 1) out.add(beaconLight(1246f, 108f, 9f, 0f, reach, seconds))
            if (i == 2) out.add(beaconLight(1692f, 194f, 13f, 4f, reach, seconds))
        }
        return out
    }

    /** One row of buildings with its shadow on the row behind, its gradient, the light falling on it, its lit edges and its windows; [soft] as a still row far off is. */
    private fun drawRow(canvas: Canvas, index: Int, row: Row, sun: Light, soft: Float) {
        Wallpaper.shadow(canvas, row.outline, (if (sun.x > 960f) -1f else 1f) * (6f + index * 3f), -8f - index * 2f, 12f, Look.wallShadow * 0.7f)
        val body = body(index)
        val crest = mix(mix(Look.wall2, sun.color, 0.7f), air, 0.2f + near[index] * 0.6f)
        val p = Depth.soft(paint(), soft)
        p.shader = LinearGradient(
            0f, row.minY, 0f, row.ground + 140f,
            intArrayOf(
                mix(crest, body, floatArrayOf(0.6f, 0.5f, 0.4f, 0.2f)[index]), mix(crest, body, floatArrayOf(0.3f, 0.25f, 0.18f, 0.07f)[index]),
                body, mix(body, Color.BLACK, 0.74f),
            ),
            floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawPath(row.outline, p)
        p.shader = RadialGradient(sun.x, max(sun.y, row.minY + 60f), 800f, alpha(sun.color, if (night) 0.10f else 0.22f), alpha(sun.color, 0f), Shader.TileMode.CLAMP)
        canvas.drawPath(row.outline, p)
        p.shader = null
        val rim = Depth.soft(Paint(Paint.ANTI_ALIAS_FLAG), soft).apply {
            style = Paint.Style.STROKE
            strokeWidth = floatArrayOf(1.6f, 2f, 2.4f, 3f)[index]
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = alpha(sun.color, if (Look.light) 0.55f else 0.30f)
        }
        canvas.drawPath(row.edge, rim)
        if (!row.windows) return
        p.color = alpha(Color.BLACK, if (dark) 0.2f + index * 0.05f else 0.07f + index * 0.035f)
        canvas.drawPath(row.panes, p)
        if (row.lamps.isEmpty) return
        val lampColor = lamp(sun)
        if (dark) {
            // The windows throw a little light around them in the dark.
            val glow = Paint(Paint.ANTI_ALIAS_FLAG)
            glow.color = alpha(lampColor, 0.5f)
            glow.maskFilter = BlurMaskFilter(5f, BlurMaskFilter.Blur.NORMAL)
            canvas.drawPath(row.lamps, glow)
        }
        p.color = alpha(lampColor, if (dark) floatArrayOf(0f, 0.6f, 0.85f, 1f)[index] else floatArrayOf(0f, 0.35f, 0.45f, 0.5f)[index])
        canvas.drawPath(row.lamps, p)
    }

    // ----- clouds -----

    /** A long flat cloud of paper: a few rounded bars laid over each other. */
    private fun cloudPath(x: Float, y: Float, w: Float): Path {
        val path = Path()
        fun bar(bx: Float, by: Float, bw: Float, bh: Float) = path.addRoundRect(bx, by, bx + bw, by + bh, bh / 2, bh / 2, Path.Direction.CW)
        bar(x, y - 30, w, 30f)
        bar(x + w * 0.14f, y - 51, w * 0.56f, 30f)
        bar(x + w * 0.36f, y - 69, w * 0.26f, 28f)
        bar(x + w * 0.62f, y - 39, w * 0.3f, 24f)
        return path
    }

    /** A cloud with its shadow below it; [soft] as the row it lies before. */
    private fun cloud(canvas: Canvas, path: Path, soft: Float = 0f) {
        val sun = light()
        val cloud = mix(sun.color, skyAir, if (Look.light) 0.8f else 0.42f)
        val under = mix(mix(warm, Look.wallBase, if (Look.light) 0.35f else 0.45f), skyAir, 0.6f)
        Wallpaper.shadow(canvas, path, 0f, 14f, 12f, Look.wallShadow * 0.55f)
        val p = Depth.soft(paint(), soft)
        // A rim of light above, where the body of the cloud sits a little lower.
        p.color = mix(Color.WHITE, cloud, if (Look.light) 0.9f else 0.35f)
        canvas.drawPath(path, p)
        val b = RectF()
        path.computeBounds(b, true)
        p.shader = LinearGradient(0f, b.top, 0f, b.bottom, cloud, under, Shader.TileMode.CLAMP)
        canvas.save()
        canvas.translate(0f, 3f)
        canvas.drawPath(path, p)
        canvas.restore()
    }

    /** A cloud between two rows that drifts out to one side and back. */
    private fun cloudSheet(path: Path, seconds: Float, far: Float): Sheet {
        val b = RectF()
        path.computeBounds(b, true)
        return Sheet(RectF(b.left - 30f, b.top - 10f, b.right + 30f, b.bottom + 56f), move = { t, m -> m.setTranslate(Scene.breath(t, seconds, far), 0f) }) { cloud(it, path) }
    }

    /**
     * The light shimmering on the river, in two groups of strokes that fade and come back, each in
     * its own time. Drawn anew, so the calm under the shelf is taken into how much of each shows.
     */
    private fun shimmer(lines: List<FloatArray>, sun: Light): Live {
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        val color = sun.color
        val shown = lines.map { it[4] * (1f - calmAt(it[2])) }
        val turn = 2 * PI.toFloat()
        return Live { canvas, t ->
            lines.forEachIndexed { i, l ->
                val (seconds, ahead) = if (i % 2 == 0) 3.6f to 0f else 4.8f to 1.9f
                val glint = 1f - 0.7f * (1 - cos(turn * (t + ahead) / seconds)) / 2
                line.strokeWidth = l[3]
                line.color = alpha(color, shown[i] * glint)
                canvas.drawLine(l[0], l[2], l[1], l[2], line)
            }
        }
    }

    // ----- what is drawn anew -----

    private fun ease(a: Float) = a * a * (3 - 2 * a)

    /** How much of a group of windows is lit: on for a long while, out for a while, on again. */
    private fun dim(t: Float, seconds: Float, ahead: Float): Float {
        val at = ((t + ahead) / seconds) % 1f
        return when {
            at < 0.38f -> 1f
            at < 0.46f -> 1f - 0.95f * ease((at - 0.38f) / 0.08f)
            at < 0.68f -> 0.05f
            at < 0.76f -> 0.05f + 0.95f * ease((at - 0.68f) / 0.08f)
            else -> 1f
        }
    }

    /** A group of windows that goes dark and light again, drifting with the row it lies on. */
    private fun windowsGoingDark(rects: FloatArray, seconds: Float, ahead: Float, reach: Float, driftSeconds: Float, color: Int): Live {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        return Live { canvas, t ->
            p.color = alpha(color, dim(t, seconds, ahead))
            canvas.save()
            canvas.translate(Scene.swing(t, driftSeconds, reach), 0f)
            var i = 0
            while (i < rects.size) {
                canvas.drawRect(rects[i], rects[i + 1], rects[i + 2], rects[i + 3], p)
                i += 4
            }
            canvas.restore()
        }
    }

    /** The light on top of a tower that slowly blinks, drifting with its row. Its halo is a small gradient, not a blur. */
    private fun beaconLight(x: Float, y: Float, seconds: Float, ahead: Float, reach: Float, driftSeconds: Float): Live {
        val color = beacon
        val haloStrength = if (dark) 0.6f else 0.25f
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                x, y, 27f,
                intArrayOf(alpha(color, haloStrength), alpha(color, haloStrength * 0.95f), alpha(color, haloStrength * 0.5f), alpha(color, haloStrength * 0.1f), alpha(color, 0f)),
                floatArrayOf(0f, 0.3f, 0.55f, 0.8f, 1f), Shader.TileMode.CLAMP,
            )
        }
        val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val turn = 2 * PI.toFloat()
        return Live { canvas, t ->
            val shown = 0.12f + 0.88f * (1 + cos(turn * (t + ahead) / seconds)) / 2
            val a = (shown * 255).toInt()
            halo.alpha = a
            core.alpha = a
            canvas.save()
            canvas.translate(Scene.swing(t, driftSeconds, reach), 0f)
            canvas.drawCircle(x, y, 27f, halo)
            canvas.drawCircle(x, y, 4.5f, core)
            canvas.restore()
        }
    }

    /**
     * Stars over the city. In the artboard they lie behind everything; here they are drawn in front
     * of the ground, so those that would fall on the far row, the still cloud or the disc are left
     * out, and those behind the three sheets of light are dimmed as the sheets would dim them.
     */
    private fun stars(sun: Light, far: Row): Live {
        class Star(val x: Float, val y: Float, val r: Float, val light: Float, val seconds: Float, val ahead: Float)
        val hidden = Path(far.outline)
        hidden.addPath(cloudPath(640f, 452f, 560f))
        hidden.addCircle(sun.x, sun.y, sun.r, Path.Direction.CW)
        val region = Region()
        region.setPath(hidden, Region(-200, -200, 2200, 1300))
        val twinkles = listOf(8f to 0f, 11f to 3f, 14f to 6f)
        val dice = Dice(11)
        val all = ArrayList<Star>()
        for (i in 0 until 120) {
            val x = 380f + dice.next() * 1540f
            val y = dice.next() * 430f
            val r = 0.9f + dice.next() * 1.5f
            val o = 0.25f + dice.next() * 0.55f
            if (region.contains(x.toInt(), y.toInt())) continue
            val d = hypot(x - sun.x, y - sun.y)
            val veil = when {
                d < sun.r * 1.75f -> 0.62f * 0.5f * 0.3f
                d < sun.r * 2.7f -> 0.62f * 0.5f
                d < sun.r * 3.9f -> 0.62f
                else -> 1f
            }
            val (seconds, ahead) = twinkles[i % 3]
            all.add(Star(x, y, r, o * veil, seconds, ahead))
        }
        val point = Paint(Paint.ANTI_ALIAS_FLAG)
        val turn = 2 * PI.toFloat()
        return Live { canvas, t ->
            for (star in all) {
                point.color = alpha(Color.WHITE, star.light * (1f - 0.65f * (1 - cos(turn * (t + star.ahead) / star.seconds)) / 2))
                canvas.drawCircle(star.x, star.y, star.r, point)
            }
        }
    }
}
