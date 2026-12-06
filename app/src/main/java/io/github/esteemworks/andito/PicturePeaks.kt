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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Peaks: six mountain ranges of cut paper, one behind the other, and the sun or the moon standing
 * low in a gap of the farthest one, a disc of paper in front of three larger sheets. Every peak
 * is folded along a leaning arete into a lit and a shaded facet, the two middle ranges carry
 * snow, the two nearest a row of pines along their crest.
 *
 * Paper with depth (06.12.2026, artboard PeaksPaper): depth comes mostly from the air, far ranges
 * pale and near ones deep, and a band of air lies at the foot of each far range. The blur is
 * mild: the farthest range 2, the next 1.2, the third 0.6, the near ones sharp, and the light
 * behind the farthest range is as soft as it, in a wider glow; in the morning it rises low on
 * the left. Pines shrink with distance: small ones in the low saddles of the middle range, clear
 * of the snow, larger ones on the two near ranges, and two big ones in each bottom corner, cut
 * by the edges, frame it all and rock a little. Under the shelf the near range settles darker.
 *
 * What moves: the five nearer ranges drift sideways, each by its own measure and the near ones
 * furthest, two bands of mist drift in the valleys between them, the corner pines rock, birds
 * cross the sky by day and stars flicker at night. The sky, the light with its sheets and the
 * farthest range stand still: the TV can afford about six sheets as wide as the screen, and the
 * farthest range drifted by four pixels only. The design had a third band of mist, the lowest
 * one; it was left out for the same reason.
 */
object Peaks : Picture("peaks", "Peaks") {

    private class Light(val x: Float, val y: Float, val r: Float, val color: Int, val rim: Int)

    private class Spot(val x: Float, val y: Float)

    /** One peak: its tip, its height over the base line, and the valleys to its left and right. */
    private class Peak(val x: Float, val y: Float, val h: Float, val xl: Float, val xr: Float, val yl: Float, val yr: Float)

    /**
     * One range as the design lays it out: the seed of its outline, its base line, the height of
     * its peaks, the distance between them, how near it is (0 far, 1 near), how deep the gap for
     * the light is cut, and how much it stays low on the left, where the clock stands.
     */
    private class Def(val seed: Int, val base: Float, val amp: Float, val step: Float, val near: Float, val notch: Float, val calm: Float)

    private val defs = listOf(
        Def(31, 486f, 140f, 250f, 0.0f, 0.85f, 1f), Def(47, 550f, 200f, 330f, 0.16f, 0.7f, 1f), Def(59, 628f, 290f, 420f, 0.36f, 0.55f, 1f),
        Def(83, 702f, 215f, 330f, 0.58f, 0.4f, 0.6f), Def(97, 776f, 110f, 240f, 0.8f, 0.22f, 0.2f), Def(113, 852f, 95f, 300f, 1.0f, 0.1f, 0f),
    )

    /** How far each range drifts to either side, and in how many seconds. The farthest stands still in the ground. */
    private val drifts = listOf(0f to 0f, -7f to 91f, 11f to 79f, -16f to 67f, 23f to 57f, -32f to 48f)

    /** How soft each range is, from the farthest: only the three far ones, mildly. */
    private val softness = floatArrayOf(Depth.FAR, 1.2f, 0.6f, 0f, 0f, 0f)

    /** How strong the band of air is that lies at the foot of the range before each one, the farther the stronger. */
    private val airs = floatArrayOf(0f, 1f, 0.9f, 0.75f)

    /** The pines' size on each range: none on the far ones, small in the middle, large in front. */
    private val pines = floatArrayOf(0f, 0f, 0f, 22f, 44f, 76f)

    /** One range cut for this hour: where the light stands decides its gap, its lit sides and the leaning of its aretes. */
    private class Chain(
        val index: Int, val def: Def, val line: List<Spot>, val top: Float,
        val shape: Path, val edge: Path, val lit: Path, val shaded: Path,
        val snowLit: Path, val snowShaded: Path, val trees: Path, val treesLit: Path,
    )

    private val night get() = Look.phase == Phase.NIGHT
    private val air get() = mix(Look.wall4, Look.wallBase, 0.5f)
    private val skyAir get() = mix(Look.wall4, Look.wallBase, if (Look.light) 0.55f else 0.42f)
    private val horizon get() = mix(Look.wall1, Look.wallBase, if (Look.light) 0.6f else 0.5f)
    private val deep get() = mix(Look.wall3, Color.BLACK, if (Look.light) 0.86f else 0.62f)
    private val ink get() = mix(Look.wall3, Color.BLACK, if (Look.light) 0.42f else 0.30f)

    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    private fun sq(v: Float) = v * v

    /** Where the light stands from left to right at this hour: low on the left in the morning, low on the right in the evening. */
    private fun sunX() = when (Look.phase) {
        Phase.MORNING -> 740f
        Phase.DAY -> 1330f
        Phase.EVENING -> 1400f
        Phase.NIGHT -> 1250f
    }

    /** The light of this hour. Its height follows from the gap in the farthest range: it stands a little sunk into it. */
    private fun light(far: Chain): Light {
        val x = sunX()
        val r = when (Look.phase) {
            Phase.MORNING -> 88f
            Phase.DAY -> 66f
            Phase.EVENING -> 104f
            Phase.NIGHT -> 56f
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
        return Light(x, height(far.line, x) - r * 0.35f, r, color, rim)
    }

    /** How high the outline of a range lies at [x]. */
    private fun height(line: List<Spot>, x: Float): Float {
        for (j in 1 until line.size) if (line[j].x >= x) {
            val a = line[j - 1]
            val b = line[j]
            return a.y + (b.y - a.y) * (x - a.x) / (b.x - a.x)
        }
        return line.last().y
    }

    private fun Path.corners(spots: List<Spot>) {
        spots.forEachIndexed { i, s -> if (i == 0) moveTo(s.x, s.y) else lineTo(s.x, s.y) }
        close()
    }

    /**
     * Cuts one range. The numbers are drawn in the order the design draws them, so the outline
     * comes out as it was designed; every range has a seed of its own and can be cut alone.
     */
    private fun cut(index: Int, sunX: Float): Chain {
        val def = defs[index]
        val base = def.base
        val amp = def.amp
        val dice = Dice(def.seed)
        val line = ArrayList<Spot>()
        val peaks = ArrayList<Peak>()

        // A flank is never a straight cut: it gets a flat shoulder, a tooth or a kink.
        fun flank(ax: Float, ay: Float, bx: Float, by: Float) {
            val u = dice.next()
            val t = 0.28f + dice.next() * 0.34f
            val v = dice.next()
            fun at(tx: Float, ty: Float) {
                line.add(Spot(ax + (bx - ax) * tx, ay + (by - ay) * ty))
            }
            if (u < 0.3f) {
                at(t, t + 0.07f)
                at(t + 0.16f, t + 0.11f)
            } else if (u < 0.55f) {
                at(t, t + 0.15f)
                at(t + 0.09f, t + 0.03f)
            } else at(t, t + (v - 0.5f) * 0.3f)
        }

        var x = -210f - dice.next() * def.step * 0.5f
        var valley = base
        line.add(Spot(x, valley))
        while (x < 2110f) {
            val w = def.step * (0.7f + dice.next() * 0.75f)
            val px = x + w * (0.36f + dice.next() * 0.28f)
            val nx = x + w
            // Low on the left where the clock stands, and low where the light looks through.
            val t = ((px - 380f) / 800f).coerceIn(0f, 1f)
            var k = (1 - (0.5f - 0.5f * t * t * (3 - 2 * t)) * def.calm) * (0.5f + dice.next() * 0.5f) * (1 - def.notch * exp(-sq((px - sunX) / 170f)))
            // The third range has its highest peak on the right, as a weight against the clock.
            if (index == 2) k *= 1 + 0.28f * exp(-sq((px - 1640f) / 230f))
            val h = amp * k
            val py = base - h
            val next = base + (dice.next() - 0.5f) * amp * 0.2f
            flank(x, valley, px, py)
            line.add(Spot(px, py))
            flank(px, py, nx, next)
            line.add(Spot(nx, next))
            peaks.add(Peak(px, py, h, x, nx, valley, next))
            x = nx
            valley = next
        }
        var top = line.minOf { it.y }

        val crest = Path()
        line.forEachIndexed { i, s -> if (i == 0) crest.moveTo(s.x, s.y) else crest.lineTo(s.x, s.y) }
        val shape = Path(crest).apply {
            lineTo(line.last().x, 1140f)
            lineTo(line.first().x, 1140f)
            close()
        }

        // The line of light: only the cuts that face the light.
        val edge = Path()
        var open = false
        for (j in 1 until line.size) {
            val a = line[j - 1]
            val b = line[j]
            val faces = if ((a.x + b.x) / 2 < sunX) b.y > a.y else b.y < a.y
            if (faces) {
                if (!open) edge.moveTo(a.x, a.y)
                edge.lineTo(b.x, b.y)
            }
            open = faces
        }

        // Every peak is split along a leaning arete into a lit and a shaded facet; the two middle ranges carry snow.
        val lit = Path()
        val shaded = Path()
        val snowLit = Path()
        val snowShaded = Path()
        for (p in peaks) {
            if (p.h < amp * 0.16f) continue
            val sunLeft = sunX < p.x
            val fy = max(p.yl, p.yr) + amp * 0.3f
            val fx = max(p.xl + 12f, min(p.xr - 12f, p.x + (if (sunLeft) 1 else -1) * p.h * 0.3f))
            val left = line.filter { it.x >= p.xl && it.x <= p.x } + Spot(fx, fy)
            val right = line.filter { it.x >= p.x && it.x <= p.xr } + Spot(fx, fy)
            (if (sunLeft) lit else shaded).corners(left)
            (if (sunLeft) shaded else lit).corners(right)
            if ((index == 2 || index == 3) && p.h > amp * 0.4f) {
                val share = 0.2f + 0.26f * (p.h / amp)
                val xa = p.x - (p.x - p.xl) * share
                val xb = p.x + (p.xr - p.x) * share
                val depth = p.h * share
                val u = depth * 1.15f / (fy - p.y)
                val cx = p.x + (fx - p.x) * u
                val cy = max(p.y + depth * 1.15f, height(line, cx) + 3f)
                // The lower edge of the snow runs in three teeth from the arete out to the flank.
                fun teeth(end: Float) = (1..3).map { z ->
                    val tt = z / 4f
                    val zx = cx + (end - cx) * tt
                    Spot(zx, height(line, zx) + max(3f, depth * (1 - tt) * (if (z % 2 == 1) 0.3f else 0.85f)))
                }
                val leftSnow = listOf(Spot(xa, height(line, xa))) + line.filter { it.x > xa && it.x < p.x } + listOf(Spot(p.x, p.y), Spot(cx, cy)) + teeth(xa)
                val rightSnow = listOf(Spot(p.x, p.y)) + line.filter { it.x > p.x && it.x < xb } + listOf(Spot(xb, height(line, xb))) + teeth(xb).reversed() + Spot(cx, cy)
                (if (sunLeft) snowLit else snowShaded).corners(leftSnow)
                (if (sunLeft) snowShaded else snowLit).corners(rightSnow)
            }
        }

        // The nearer ranges carry pines along their crest: three stacked triangles and a stub of a
        // trunk. They shrink with distance; on the middle range only small ones stand in the low
        // saddles, clear of the snow.
        val trees = Path()
        val treesLit = Path()
        val size = pines[index]
        if (size > 0f) {
            var tx = -170f
            while (tx < 2090f) {
                tx += size * (0.2f + dice.next() * 0.5f)
                if (dice.next() < 0.16f) tx += size * (0.8f + dice.next() * 2.6f)
                if (index == 3 && height(line, tx) < base - amp * 0.3f) continue
                val s = size * (0.55f + dice.next() * 0.75f)
                val w = s * 0.3f
                val x0 = tx
                val y0 = height(line, tx) + s * 0.05f
                fun side(m: Float) = listOf(
                    Spot(x0, y0 - s), Spot(x0 + m * w * 0.5f, y0 - s * 0.62f), Spot(x0 + m * w * 0.26f, y0 - s * 0.62f),
                    Spot(x0 + m * w * 0.78f, y0 - s * 0.3f), Spot(x0 + m * w * 0.4f, y0 - s * 0.3f), Spot(x0 + m * w, y0),
                )
                val trunk = listOf(Spot(x0 + w * 0.1f, y0), Spot(x0 + w * 0.1f, y0 + s * 0.12f), Spot(x0 - w * 0.1f, y0 + s * 0.12f), Spot(x0 - w * 0.1f, y0))
                trees.corners(side(1f) + trunk + side(-1f).reversed())
                // The half of each pine that is turned to the light.
                treesLit.corners(side(if (sunX < x0) -1f else 1f) + Spot(x0, y0))
                top = min(top, y0 - s)
            }
        }
        return Chain(index, def, line, top, shape, edge, lit, shaded, snowLit, snowShaded, trees, treesLit)
    }

    override fun ground(canvas: Canvas) {
        val far = cut(0, sunX())
        val sun = light(far)
        val p = paint()
        p.shader = LinearGradient(0f, 0f, 0f, 700f, intArrayOf(Look.wallBase, skyAir, horizon), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        // A wide glow around where the sun stands, bright close to it and long in running out.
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
        // and disc are as soft as the farthest range in front of them (06.12.2026).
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

        // The farthest range, with the light in its gap, soft as a whole. Below the valleys of
        // the next range nothing of it is ever seen, so its soft copy ends there.
        Depth.softly(canvas, RectF(-20f, far.top - 40f, 1940f, defs[1].base + 150f), softness[0]) { chain(it, far, sun) }
        // The band of air at the foot of the farthest range.
        air(canvas, 1, sun)
    }

    /** The mist's own color, of which the bands of air between the ranges are made. */
    private fun mistColor(sun: Light) = mix(sun.color, air, if (Look.light) 0.55f else 0.34f)

    /** A breath of air at the foot of the range before [index], so the two part. */
    private fun air(canvas: Canvas, index: Int, sun: Light) {
        val strength = airs.getOrNull(index) ?: 0f
        if (strength <= 0f) return
        val top = defs[index - 1].base - 100f
        val c = mistColor(sun)
        val p = paint()
        p.shader = LinearGradient(0f, top, 0f, top + 160f, intArrayOf(alpha(c, 0f), alpha(c, 0.16f * strength), alpha(c, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-200f, top, 2120f, top + 160f, p)
    }

    /** Towards the bottom, where the shelf lies, the deep tone of the nearest range settles over the picture. */
    private fun calm(canvas: Canvas) {
        val c = deep
        val p = paint()
        p.shader = LinearGradient(0f, 780f, 0f, 1080f, intArrayOf(alpha(c, 0f), alpha(c, 0.5f), alpha(c, 0.7f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-200f, 780f, 2120f, 1140f, p)
    }

    /** A big pine for the corners: the cut of the pines on the ranges, many times larger. The lit half goes into [lit]. */
    private fun bigPine(into: Path, lit: Path, x: Float, y: Float, s: Float, sunX: Float) {
        val w = s * 0.34f
        fun side(m: Float) = listOf(
            Spot(x, y - s), Spot(x + m * w * 0.42f, y - s * 0.74f), Spot(x + m * w * 0.22f, y - s * 0.74f),
            Spot(x + m * w * 0.64f, y - s * 0.48f), Spot(x + m * w * 0.36f, y - s * 0.48f),
            Spot(x + m * w * 0.86f, y - s * 0.22f), Spot(x + m * w * 0.5f, y - s * 0.22f), Spot(x + m * w, y),
        )
        val trunk = listOf(Spot(x + w * 0.07f, y), Spot(x + w * 0.07f, y + s * 0.3f), Spot(x - w * 0.07f, y + s * 0.3f), Spot(x - w * 0.07f, y))
        into.corners(side(1f) + trunk + side(-1f).reversed())
        lit.corners(side(if (sunX < x) -1f else 1f) + Spot(x, y))
    }

    /** The two big pines of one bottom corner, nearer than every range and cut by the edge, rocking a little around their foot. */
    private fun frame(left: Boolean, sun: Light): Sheet {
        val trees = Path()
        val lit = Path()
        val stand = if (left) listOf(floatArrayOf(-40f, 930f, 330f), floatArrayOf(96f, 950f, 220f)) else listOf(floatArrayOf(1890f, 930f, 350f), floatArrayOf(1770f, 960f, 230f))
        for ((x, y, s) in stand) bigPine(trees, lit, x, y, s, sun.x)
        val tree = mix(mix(deep, air, 0.95f), Color.BLACK, if (Look.light) 0.36f else 0.5f)
        val treeLit = mix(tree, mix(Look.wall2, sun.color, 0.7f), 0.8f)
        val pivotX = if (left) 40f else 1880f
        val seconds = if (left) 10f else 12f
        val at = if (left) RectF(-12f, 590f, 184f, 1040f) else RectF(1684f, 570f, 1932f, 1040f)
        return Sheet(at, move = { t, m -> m.setRotate(Scene.swing(t, seconds, 0.4f), pivotX, 960f) }) { canvas ->
            val p = paint()
            p.color = tree
            canvas.drawPath(trees, p)
            p.color = treeLit
            canvas.drawPath(lit, p)
            canvas.save()
            canvas.clipPath(trees)
            calm(canvas)
            canvas.restore()
        }
    }

    override fun pieces(): List<Piece> {
        val sunX = sunX()
        val far = cut(0, sunX)
        val sun = light(far)
        val out = ArrayList<Piece>()
        if (night) out.add(stars(sun, far))
        for (i in 1..5) {
            // Before a range lies the band of mist that fills the valley behind it.
            if (i == 2) out.add(mist(760f, 592f, 1180f, 44f, 5, 95f, 140f, sun))
            if (i == 3) out.add(mist(1470f, 668f, 1040f, 50f, 9, 86f, 90f, sun))
            val chain = cut(i, sunX)
            val (reach, seconds) = drifts[i]
            // Below the lowest valley of the next range nothing of this one is ever seen. The
            // sheet ends a good way below that, so that its end stays hidden through glass too,
            // where every edge is blurred wide.
            val bottom = if (i < 5) defs[i + 1].base + defs[i + 1].amp * 0.1f + 160f else 1100f
            // Above the crest lies the shadow: 12 up and the reach of its blur. Higher still may
            // lie the band of air at the foot of the range behind, which drifts with this one.
            val top = if ((airs.getOrNull(i) ?: 0f) > 0f && i > 1) minOf(chain.top - 40f, defs[i - 1].base - 100f) else chain.top - 40f
            out.add(
                Sheet(
                    RectF(-abs(reach) - 6f, top, 1926f + abs(reach), bottom),
                    move = { t, m -> m.setTranslate(Scene.swing(t, seconds, reach), 0f) },
                    soft = softness[i],
                ) {
                    if (i > 1) air(it, i, sun)
                    chain(it, chain, sun)
                    // Under the shelf the near ranges settle darker.
                    if (i >= 3) {
                        it.save()
                        it.clipPath(Path(chain.shape).apply { op(chain.trees, Path.Op.UNION) })
                        calm(it)
                        it.restore()
                    }
                },
            )
        }
        out.add(frame(true, sun))
        out.add(frame(false, sun))
        // The birds come last: they fly in front of every sheet. As the first piece they flew
        // behind the hills wherever their way dipped below a crest (17.11.2026).
        if (!night) out.add(
            // The flock comes in beyond the right edge and climbs out over the top before it reaches
            // the clock: the upper left stays calm, and no bird appears or vanishes in the open sky.
            flock(
                listOf(
                    Bird(760f, 268f, 16f, 0.9f, 5.3f), Bird(812f, 238f, 13f, 0.76f, 4.1f), Bird(846f, 284f, 14.5f, 1.05f, 6.2f),
                    Bird(902f, 252f, 11f, 0.9f, 4.1f), Bird(716f, 300f, 11.5f, 0.76f, 5.3f), Bird(944f, 296f, 10f, 1.05f, 6.2f),
                    Bird(1690f, 232f, 10.5f, 0.9f, 5.3f), Bird(1736f, 252f, 8.5f, 0.76f, 4.1f),
                ),
                alpha(ink, 0.8f), seconds = 148.5f, ahead = 60f, fromX = 1260f, fromY = 40f, toX = 0f, toY = -350f,
            ),
        )

        return out
    }

    private fun chain(canvas: Canvas, chain: Chain, sun: Light) {
        val def = chain.def
        // The shadow lies above the crest and away from the light, on the range behind: that is what parts the sheets.
        Wallpaper.shadow(canvas, chain.shape, if (sun.x > 960f) -9f else 9f, -12f, 12f, Look.wallShadow * 0.62f)
        val body = mix(deep, air, 0.22f + def.near * 0.78f)
        val crest = mix(mix(Look.wall2, sun.color, 0.7f), air, 0.2f + def.near * 0.6f)
        val p = paint()
        p.shader = LinearGradient(
            0f, def.base - def.amp, 0f, def.base + 320f,
            intArrayOf(crest, mix(crest, body, 0.45f), body, mix(body, Color.BLACK, 0.74f)), floatArrayOf(0f, 0.25f, 0.6f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawPath(chain.shape, p)
        // The facets: the side away from the light darker, the side towards it brighter, both running out towards the foot.
        val foot = def.base + def.amp * 0.3f
        p.shader = LinearGradient(0f, def.base - def.amp, 0f, foot, alpha(Color.BLACK, if (Look.light) 0.20f else 0.36f), alpha(Color.BLACK, 0f), Shader.TileMode.CLAMP)
        canvas.drawPath(chain.shaded, p)
        val facet = if (night) 0.10f else if (Look.light) 0.30f else 0.20f
        p.shader = LinearGradient(0f, def.base - def.amp, 0f, foot, alpha(sun.color, facet), alpha(sun.color, 0f), Shader.TileMode.CLAMP)
        canvas.drawPath(chain.lit, p)
        p.shader = null
        val snow = mix(mix(Color.WHITE, sun.color, 0.5f), air, if (night) 0.5f else if (Look.light) 0.86f else 0.7f)
        p.color = mix(snow, mix(body, Look.wall2, 0.7f), 0.5f)
        canvas.drawPath(chain.snowShaded, p)
        p.color = snow
        canvas.drawPath(chain.snowLit, p)
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = alpha(sun.color, if (Look.light) 0.6f else 0.34f)
        }
        canvas.drawPath(chain.edge, rim)
        val tree = mix(body, Color.BLACK, if (Look.light) 0.66f else 0.6f)
        p.color = tree
        canvas.drawPath(chain.trees, p)
        p.color = mix(tree, crest, 0.72f)
        canvas.drawPath(chain.treesLit, p)
    }

    /** The outline of a band of mist: a low row of swellings on top, a flat belly below. */
    private fun band(cx: Float, cy: Float, w: Float, h: Float, seed: Int): Path {
        val dice = Dice(seed)
        val n = 6
        val x0 = cx - w / 2
        val path = Path()
        path.moveTo(x0, cy)
        var px = x0
        for (k in 1..n) {
            val x1 = x0 + w * k / n
            val swell = sin(PI.toFloat() * (k - 0.5f) / n)
            val end = if (k == n) cy else cy - h * 0.45f * sin(PI.toFloat() * k / n)
            val mx = (px + x1) / 2 + (dice.next() - 0.5f) * w * 0.04f
            val my = cy - h * swell * (1 + dice.next() * 0.5f)
            path.quadTo(mx, my, x1, end)
            px = x1
        }
        path.quadTo(cx, cy + h * 0.9f, x0, cy)
        path.close()
        return path
    }

    /** A band of mist in a valley: a sheet of its own that thins out downwards and drifts to and fro. */
    private fun mist(cx: Float, cy: Float, w: Float, h: Float, seed: Int, seconds: Float, reach: Float, sun: Light): Sheet {
        val path = band(cx, cy, w, h, seed)
        // The swellings reach up to half their height again, the shadow lies 8 higher and blurs 22 further.
        val at = RectF(cx - w / 2 - 26f, cy - h * 1.5f - 34f, cx + w / 2 + 26f, cy + h * 0.9f + 4f)
        val color = mix(sun.color, air, if (Look.light) 0.55f else 0.34f)
        val shown = if (Look.light) 0.85f else 0.62f
        val dark = Look.wallShadow * 0.3f
        return Sheet(at, move = { t, m -> m.setTranslate(Scene.swing(t, seconds, reach), 0f) }) { canvas ->
            // Shadow and band are thinned together, so the shadow does not show through the band.
            canvas.saveLayerAlpha(at, (shown * 255).toInt())
            Wallpaper.shadow(canvas, path, 0f, -8f, 12f, dark)
            val p = paint()
            p.shader = LinearGradient(0f, cy - h, 0f, cy + h * 0.7f, intArrayOf(color, alpha(color, 0.7f), alpha(color, 0f)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
            canvas.drawPath(path, p)
            canvas.restore()
        }
    }

    /**
     * The stars. In the design they lie behind the moon, its sheets and the farthest range, but
     * here all of those are in the ground and the stars are drawn over it. So a star behind the
     * moon or the range is left out, and one behind a sheet is dimmed by what the sheet covers.
     */
    private fun stars(sun: Light, far: Chain): Live {
        class Star(val x: Float, val y: Float, val r: Float, val light: Float, val seconds: Float, val start: Float)
        val places = Dice(11)
        // The design let the stars flicker in three groups; each one gets a start of its own here.
        val times = Dice(12)
        val all = ArrayList<Star>()
        for (i in 0 until 120) {
            val x = 420f + places.next() * 1500f
            val y = places.next() * 420f
            val r = 0.9f + places.next() * 1.5f
            val light = 0.25f + places.next() * 0.55f
            val start = times.next() * 6.28f
            val away = sqrt(sq(x - sun.x) + sq(y - sun.y))
            if (away < sun.r + 2f || y > height(far.line, x) - 2f) continue
            var veil = 1f
            if (away < sun.r * 3.9f) veil *= 0.62f
            if (away < sun.r * 2.7f) veil *= 0.5f
            if (away < sun.r * 1.75f) veil *= 0.3f
            all.add(Star(x, y, r, light * veil, 5f + 2f * (i % 3), start))
        }
        val point = Paint(Paint.ANTI_ALIAS_FLAG)
        return Live { canvas, t ->
            for (star in all) {
                point.color = alpha(Color.WHITE, star.light * (0.675f + 0.325f * sin(2 * PI.toFloat() * t / star.seconds + star.start)))
                canvas.drawCircle(star.x, star.y, star.r, point)
            }
        }
    }
}
