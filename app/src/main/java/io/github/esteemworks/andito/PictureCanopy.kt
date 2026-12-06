package io.github.esteemworks.andito

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Canopy: looking out of a forest towards the light. Leaves of palm, fern, banana and monstera
 * reach into the picture from its edges, far ones pale in the color of the air, near ones deep
 * and full, each casting its shadow on what lies behind. Long shafts of light fall between them,
 * and a bird sits on a thin branch in the middle distance.
 *
 * Paper with depth (06.12.2026, artboard CanopyPaper): depth comes first from the leaves
 * themselves, the farther a leaf, the more it takes the color of the air, the fainter its veins
 * and edge and the shorter its shadow. Blur only adds a breath: 2 on the far leaves, 0.9 on the
 * middle ones, the near ones sharp. The shafts of light are air, soft at their edges; one of them
 * passes between the far and the middle leaves, which cut across it. Bands of air part the
 * planes, the branch and the bird take a breath of air too, a lit edge on the bird's head and
 * back, and towards the shelf the picture calms into the air.
 *
 * What moves: the six nearest leaves sway, each around the point where its stem leaves the
 * frame, the nearest ones furthest and fastest. The branch with the bird sways a little. Pollen
 * drifts by day, fireflies glow in the dark. The four farthest leaves and the shafts of light
 * stand still in the ground. Nothing pulses.
 *
 * Drawn first in Claude Design (artboards Canopy, CanopyPaper). Every leaf outline there comes
 * from a small generator with its own seed; those generators are ported here, so the shapes come
 * out as designed. There the nearest of the middle leaves, a palm, lies behind two of the shafts
 * and a band of air; here it sways as a sheet of its own, so it lies in front of them.
 */
object Canopy : Picture("canopy", "Canopy") {

    private const val D = (PI / 180).toFloat()
    private const val PI_F = PI.toFloat()
    private const val TURN = 6.2831855f

    private val night get() = Look.phase == Phase.NIGHT

    /** The light of the hour, the same as the sun of Dunes. */
    private val sun: Int
        get() {
            val warm = mix(Look.wall1, Look.wall4, 0.6f)
            return when (Look.phase) {
                Phase.NIGHT -> 0xFFE9ECFF.toInt()
                Phase.DAY -> mix(Color.WHITE, 0xFFFFE2A0.toInt(), 0.55f)
                Phase.MORNING -> mix(Color.WHITE, 0xFFFFC27A.toInt(), 0.40f)
                Phase.EVENING -> mix(Color.WHITE, warm, 0.42f)
            }
        }

    private val air get() = mix(Look.wall4, Look.wallBase, 0.5f)

    /** The air of the hour as the sky shows it: in the bands between the planes and in the calm towards the shelf. */
    private val skyAir get() = mix(Look.wall4, Look.wallBase, if (Look.light) 0.55f else 0.42f)

    // Leaf tones by nearness, 0 far to 1 near: far leaves sink into the air, near ones are deep and full.
    private fun body(near: Float) = mix(mix(Look.wall3, Color.BLACK, if (Look.light) 0.86f else 0.62f), air, 0.25f + near * 0.75f)
    private fun lush(near: Float) = mix(mix(Look.wall2, Look.wall3, if (Look.light) 0.45f else 0.55f), air, 0.3f + near * 0.7f)
    private fun crest(near: Float) = mix(mix(Look.wall2, sun, 0.7f), air, 0.2f + near * 0.6f)
    // The branch and the bird stand in the middle distance: dark, but a breath of air lies on them, less than on the far leaves.
    private val ink get() = mix(mix(Look.wall3, Color.BLACK, if (Look.light) 0.42f else 0.30f), air, 0.68f)

    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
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


    private fun stroke(width: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }

    // ----- the leaf generators -----

    private class P(val x: Float, val y: Float)

    /** Points joined by straight lines, closed unless [open], added to [into]. */
    private fun line(pts: List<P>, open: Boolean = false, into: Path = Path()): Path {
        pts.forEachIndexed { i, p -> if (i == 0) into.moveTo(p.x, p.y) else into.lineTo(p.x, p.y) }
        if (!open) into.close()
        return into
    }

    /**
     * One leaf, lying along +x with its stem at nought and its lit half towards -y: the sheet
     * ([sheet], and [more] where a frond has two sides), its lighter half, stem and midrib, the
     * veins, the line of light along its lit edge, and its length.
     */
    private class Shape(val sheet: Path, val more: Path?, val half: Path, val rib: Path, val veins: Path?, val edge: Path, val len: Float)

    /** What the design says of a leaf: its kind, how near (0 to 3), where its stem leaves the frame, which way it grows, and its measures. */
    private class Def(
        val kind: String, val depth: Int, val x: Float, val y: Float, val ang: Float,
        val len: Float = 0f, val ll: Float = 0f, val n: Int = 0, val bend: Float = 0f, val seed: Int = 1,
        val pet: Float = 0f, val s: Float = 0f, val pl: Float = 0f, val w: Float = 0f,
        val tearsA: IntArray = IntArray(0), val tearsB: IntArray = IntArray(0),
    )

    /** Banana leaf: a long blade with a strong midrib, fine side veins and a few tears along the veins. */
    private fun banana(o: Def, bend: Float): Shape {
        val len = o.len
        val wide = o.w
        val dice = Dice(o.seed)
        val x0 = len * 0.1f
        val steps = 72
        val k = 0.42f
        fun warp(x: Float, y: Float) = P(x, y + bend * (max(0f, x) / len).pow(2))
        fun xAt(u: Float) = x0 + (len - x0) * u
        fun wAt(u: Float) = if (u <= 0f || u >= 1f) 0f
        else wide * max(0f, sin(PI_F * u.pow(0.72f))).pow(0.75f) * (1 + 0.03f * sin(u * 21 + o.seed))
        fun side(sg: Float, tears: IntArray): List<P> {
            val pts = ArrayList<P>()
            for (i in 0..steps) {
                if (i > 0 && i in tears) {
                    val um = (i - 0.5f) / steps
                    val w = wAt(um)
                    val dep = 0.35f + dice.next() * 0.4f
                    pts.add(warp(xAt(um - 0.45f / steps), sg * wAt(um - 0.45f / steps)))
                    pts.add(warp(xAt(um) - k * w * dep, sg * w * (1 - dep)))
                    pts.add(warp(xAt(um + 0.45f / steps), sg * wAt(um + 0.45f / steps) * 0.95f))
                }
                pts.add(warp(xAt(i / steps.toFloat()), sg * wAt(i / steps.toFloat())))
            }
            return pts
        }
        val up = side(-1f, o.tearsA)
        val lo = side(1f, o.tearsB)
        val mid = ArrayList<P>()
        for (i in steps downTo 0 step 4) mid.add(warp(xAt(i / steps.toFloat()), 0f))
        val pw = wide * 0.055f
        val ra = arrayListOf(P(-90f, -pw), P(0f, -pw))
        val rb = arrayListOf(P(-90f, pw), P(0f, pw))
        for (i in 0..steps step 4) {
            val u = i / steps.toFloat()
            val h = pw * (1 - u) + 0.8f
            ra.add(warp(xAt(u), -h))
            rb.add(warp(xAt(u), h))
        }
        val veins = Path()
        for (j in 1..30) {
            val u = j / 31f
            val x = xAt(u)
            val w = wAt(u)
            for (sg in floatArrayOf(-1f, 1f)) {
                val a = warp(x - k * w, 0f)
                val b = warp(x, sg * w * 0.93f)
                veins.moveTo(a.x, a.y)
                veins.lineTo(b.x, b.y)
            }
        }
        return Shape(line(up + lo.reversed()), null, line(up + mid), line(ra + rb.reversed()), veins, line(up, true), len)
    }

    /** The rib of a frond as a tapering strip, and its lit side as a line. */
    private fun strip(len: Float, ribAt: (Float) -> P, angAt: (Float) -> Float): Pair<Path, Path> {
        val ra = ArrayList<P>()
        val rb = ArrayList<P>()
        for (i in -3..24) {
            val t = i / 24f
            val p = if (t < 0) P(len * t, 0f) else ribAt(t)
            val a = if (t < 0) 0f else angAt(t)
            val h = 5.5f - 4.2f * max(0f, t)
            ra.add(P(p.x + sin(a) * h, p.y - cos(a) * h))
            rb.add(P(p.x - sin(a) * h, p.y + cos(a) * h))
        }
        return line(ra + rb.reversed()) to line(ra, true)
    }

    /** Palm frond: many narrow leaflets along a curved rib, swept towards the tip. */
    private fun palm(o: Def, bend: Float): Shape {
        val len = o.len
        val dice = Dice(o.seed)
        val ribAt = { t: Float -> P(len * t, bend * t * t) }
        val angAt = { t: Float -> atan2(2 * bend * t, len) }
        fun leaflet(into: Path, t: Float, sg: Float, alpha: Float, l: Float) {
            val b = ribAt(t)
            val a = angAt(t) + sg * alpha * D
            val dx = cos(a)
            val dy = sin(a)
            val px = -dy * sg
            val py = dx * sg
            val w = 4.5f + l * 0.05f
            val c = l * 0.07f
            val bw = 3.5f
            val mx = b.x + dx * l * 0.45f + px * c
            val my = b.y + dy * l * 0.45f + py * c
            into.moveTo(b.x - px * bw, b.y - py * bw)
            into.quadTo(mx - px * w, my - py * w, b.x + dx * l, b.y + dy * l)
            into.quadTo(mx + px * w, my + py * w, b.x + px * bw, b.y + py * bw)
            into.close()
        }
        fun side(sg: Float): Path {
            val s = Path()
            for (i in 0 until o.n) {
                val t = 0.13f + 0.85f * (i / (o.n - 1f))
                val l = o.ll * (0.3f + 0.7f * sin(PI_F * (0.12f + 0.8f * t))) * (0.9f + dice.next() * 0.2f)
                leaflet(s, t, sg, 64f - 36f * t + (dice.next() - 0.5f) * 8f, l)
            }
            return s
        }
        val a = side(-1f)
        val b = side(1f)
        leaflet(b, 1f, 1f, 0f, o.ll * 0.42f)
        val (rib, edge) = strip(len, ribAt, angAt)
        return Shape(a, b, a, rib, null, edge, len)
    }

    /** Fern: short scalloped pinnae standing close together, longest in the lower third, running out into a fine tip. */
    private fun fern(o: Def, bend: Float): Shape {
        val len = o.len
        val dice = Dice(o.seed)
        val gap = len * 0.9f / o.n
        val ribAt = { t: Float -> P(len * t, bend * t.pow(2.4f)) }
        val angAt = { t: Float -> atan2(2.4f * bend * t.pow(1.4f), len) }
        fun side(sg: Float): Path {
            val s = Path()
            for (i in 0 until o.n) {
                val t = 0.1f + 0.9f * (i / (o.n - 1f))
                val shape = if (t < 0.3f) 0.5f + 0.5f * (t - 0.1f) / 0.2f else 0.05f + 0.95f * max(0f, 1 - (t - 0.3f) / 0.7f).pow(0.85f)
                val l = o.pl * shape * (0.94f + dice.next() * 0.12f)
                val b = ribAt(t)
                val a = angAt(t) + sg * (80f - 26f * t) * D
                val dx = cos(a)
                val dy = sin(a)
                val gx = dy * sg
                val gy = -dx * sg
                val w0 = gap * 0.56f
                val m = max(2, (l / 15f).roundToInt())
                val steps = m * 4
                val fw = ArrayList<P>()
                val bk = ArrayList<P>()
                for (j in 0..steps) {
                    val q = j / steps.toFloat()
                    val hw = w0 * (1 - q).pow(0.75f) * (0.64f + 0.36f * abs(sin(PI_F * q * m)))
                    val cv = l * 0.1f * q * q
                    val cx = b.x + dx * l * q + gx * cv
                    val cy = b.y + dy * l * q + gy * cv
                    fw.add(P(cx + gx * hw, cy + gy * hw))
                    bk.add(P(cx - gx * hw, cy - gy * hw))
                }
                line(fw + bk.reversed(), into = s)
            }
            return s
        }
        val a = side(-1f)
        val b = side(1f)
        val (rib, edge) = strip(len, ribAt, angAt)
        return Shape(a, b, a, rib, null, edge, len)
    }

    /** Monstera: a heart-shaped sheet, cut by slits from the edge towards the midrib, with oval holes behind every second slit. */
    private fun monstera(o: Def, bend: Float): Shape {
        val size = o.s
        val pet = o.pet
        val dice = Dice(o.seed)
        val cx = pet + 0.22f * size
        val len = cx + 1.1f * size
        val hw = size * 0.034f
        fun warp(p: P) = P(p.x, p.y + bend * (max(0f, p.x) / len).pow(2))
        val table = floatArrayOf(1.0f, 0.86f, 0.78f, 0.75f, 0.73f, 0.68f, 0.22f)
        // The outline as a radius around the middle of the sheet: 0 degrees is the tip, 180 the notch where the stem sits.
        fun radius(deg: Float): Float {
            val x = min(179.99f, max(0f, deg)) / 30f
            val i = floor(x).toInt()
            val t = x - i
            fun g(j: Int) = table[if (j < 0) -j else if (j > 6) 12 - j else j]
            val p0 = g(i - 1)
            val p1 = g(i)
            val p2 = g(i + 1)
            val p3 = g(i + 2)
            return 0.5f * (2 * p1 + (p2 - p0) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t + (3 * p1 - p0 - 3 * p2 + p3) * t * t * t) +
                0.1f * max(0f, 1 - deg / 16f).pow(1.6f)
        }
        class Side(val pts: List<P>, val holes: List<List<P>>, val veins: Path)
        fun side(sg: Float): Side {
            val pts = ArrayList<P>()
            val holes = ArrayList<List<P>>()
            val mids = ArrayList<Float>()
            fun at(deg: Float, rad: Float) = P(cx + rad * cos(deg * D), sg * rad * sin(deg * D))
            val inner = floatArrayOf(0.5f, 0.36f, 0.48f, 0.34f, 0.46f)
            val slits = floatArrayOf(38f, 63f, 88f, 113f, 138f).mapIndexed { i, a ->
                val angle = a + (dice.next() - 0.5f) * 6f
                angle to inner[i] + (dice.next() - 0.5f) * 0.04f
            }
            fun arc(a0: Float, a1: Float, cut0: Boolean, cut1: Boolean) {
                val n = max(4, ceil((a1 - a0) / 2.5f).toInt())
                for (i in 0..n) {
                    val a = a0 + (a1 - a0) * i / n
                    var q = 1f
                    if (cut0 && i < 2) q = if (i != 0) 0.99f else 0.955f
                    if (cut1 && i > n - 2) q = if (i == n) 0.955f else 0.99f
                    pts.add(at(a, size * radius(a) * q))
                }
            }
            var from = 0f
            slits.forEachIndexed { i, (angle, rin) ->
                val rk = size * radius(angle)
                val dl = asin(hw / rk) / D
                val ex = cos(angle * D)
                val ey = sin(angle * D)
                val rb = rk * rin
                fun cut(rad: Float, off: Float) = P(cx + ex * rad - ey * off, sg * (ey * rad + ex * off))
                arc(from, angle - dl, i > 0, true)
                if (i > 0) mids.add((from + angle - dl) / 2)
                for (j in 0..6) {
                    val tau = PI_F * j / 6
                    pts.add(cut(rb - hw * sin(tau), -hw * cos(tau)))
                }
                if (i % 2 == 0) holes.add(List(14) { j ->
                    val tau = TURN * j / 14
                    cut(rk * 0.27f + size * 0.07f * cos(tau), size * 0.03f * sin(tau))
                })
                from = angle + dl
            }
            arc(from, 180f, true, false)
            mids.add((from + 180f) / 2)
            val veins = Path()
            for (m in mids) {
                val a = warp(at(m, size * 0.05f))
                val b = warp(at(m, size * radius(m) * 0.86f))
                veins.moveTo(a.x, a.y)
                veins.lineTo(b.x, b.y)
            }
            return Side(pts.map { warp(it) }, holes.map { h -> h.map { warp(it) } }, veins)
        }
        val a = side(-1f)
        val b = side(1f)
        // The holes are cut by the even-odd rule, which needs no care for which way round they run.
        val sheet = line(a.pts + b.pts.reversed()).apply {
            for (h in a.holes + b.holes) line(h, into = this)
            fillType = Path.FillType.EVEN_ODD
        }
        val halfPts = ArrayList(a.pts)
        for (i in 1 until 8) halfPts.add(warp(P(pet + (len - pet) * i / 8, 0f)))
        val half = line(halfPts).apply {
            for (h in a.holes) line(h, into = this)
            fillType = Path.FillType.EVEN_ODD
        }
        val pw = size * 0.024f
        val ra = arrayListOf(P(-90f, -pw), P(0f, -pw))
        val rb = arrayListOf(P(-90f, pw), P(0f, pw))
        for (i in 0..10) {
            val x = if (i < 2) pet * (i + 1) / 2 else pet + (len - 4 - pet) * (i - 1) / 9
            val h = if (i < 2) pw else pw * (1 - (i - 1) / 9f) + 0.6f
            ra.add(warp(P(x, -h)))
            rb.add(warp(P(x, h)))
        }
        val veins = Path(a.veins).apply { addPath(b.veins) }
        return Shape(sheet, null, half, line(ra + rb.reversed()), veins, line(a.pts, true), len)
    }

    // ----- the leaves -----

    /** The leaves from far to near. */
    private val defs = listOf(
        Def("palm", 0, 1160f, -40f, 95f, len = 420f, ll = 105f, n = 17, bend = 40f, seed = 3),
        Def("monstera", 0, 760f, 1140f, 280f, pet = 210f, s = 220f, bend = 0f, seed = 5),
        Def("fern", 1, 1975f, 250f, 170f, len = 700f, pl = 110f, n = 28, bend = 55f, seed = 7),
        Def("monstera", 1, 1560f, -50f, 105f, pet = 300f, s = 270f, bend = 0f, seed = 11),
        Def("palm", 1, 1975f, 800f, 196f, len = 860f, ll = 150f, n = 22, bend = 80f, seed = 13),
        Def("palm", 2, 1975f, 440f, 181f, len = 700f, ll = 150f, n = 20, bend = 90f, seed = 17),
        Def("fern", 2, 1330f, 1130f, 258f, len = 600f, pl = 105f, n = 26, bend = 80f, seed = 19),
        Def("banana", 2, 960f, 1130f, 278f, len = 540f, w = 95f, bend = 50f, seed = 23, tearsA = intArrayOf(22, 39, 55), tearsB = intArrayOf(16, 31, 47, 61)),
        Def("monstera", 3, 1975f, 900f, 200f, pet = 230f, s = 380f, bend = 0f, seed = 29),
        Def("banana", 3, 1985f, 30f, 172f, len = 880f, w = 125f, bend = 70f, seed = 31, tearsA = intArrayOf(14, 27, 41, 52, 63), tearsB = intArrayOf(20, 34, 47, 58)),
    )

    /** How each leaf sways: the seconds of one sway and the degrees to either side. The near ones further and faster. */
    private val sways = listOf(
        21f to 1f, 18.5f to -1f, 16.5f to 1.4f, 19.5f to -1.3f, 14.5f to 1.5f,
        12.5f to -1.9f, 15.5f to 1.8f, 13.5f to -2f, 11f to 2.2f, 9.5f to -2.4f,
    )

    /** The farthest leaves stand still in the ground. The TV affords six large sheets that move, and these move least. */
    private const val FIRST_MOVING = 4

    /** A leaf made and set into the picture: its shape, and the matrix that carries it from its own measure into the picture. */
    private class Leaf(val def: Def, val shape: Shape, val pose: Matrix, val shadow: Path) {
        val near = def.depth / 3f
        val offset = listOf(8f to 10f, 12f to 16f, 18f to 24f, 26f to 34f)[def.depth]
        val blur = if (def.depth > 1) 16f else 10f
        val shade = listOf(0.5f, 0.7f, 0.9f, 1f)[def.depth]

        /** How soft the leaf itself is, not its shadow: the far ones a breath, the middle ones less, the near ones sharp. */
        val soft = listOf(Depth.FAR, 0.9f, 0f, 0f)[def.depth]
    }

    private fun leaf(def: Def): Leaf {
        // Mirror the leaf if needed, so that its lit half faces the light in the upper left, and let it droop downwards.
        val a = def.ang * D
        val flip = if (cos(a) > sin(a)) 1f else -1f
        val bend = def.bend * (if (cos(a) >= 0) 1f else -1f) * flip
        val shape = when (def.kind) {
            "palm" -> palm(def, bend)
            "fern" -> fern(def, bend)
            "banana" -> banana(def, bend)
            else -> monstera(def, bend)
        }
        val pose = Matrix().apply {
            setScale(1f, flip)
            postRotate(def.ang)
            postTranslate(def.x, def.y)
        }
        // The shadow is the sheet and its second side as one shape, so where they overlap it is not darker.
        val shadow = Path(shape.sheet)
        shape.more?.let { if (!shadow.op(it, Path.Op.UNION)) shadow.addPath(it) }
        shadow.transform(pose)
        return Leaf(def, shape, pose, shadow)
    }

    /** The place a leaf covers at rest, shadow included, cut to the screen with room for its sway. */
    private fun place(leaf: Leaf): RectF {
        val at = RectF()
        leaf.shadow.computeBounds(at, true)
        val (dx, dy) = leaf.offset
        at.union(at.left + dx, at.top + dy, at.right + dx, at.bottom + dy)
        at.inset(-leaf.blur * 2.5f, -leaf.blur * 2.5f)
        at.intersect(-60f, -60f, 1980f, 1140f)
        return at
    }

    private fun drawLeaf(canvas: Canvas, leaf: Leaf) {
        Wallpaper.shadow(canvas, leaf.shadow, leaf.offset.first, leaf.offset.second, leaf.blur, Look.wallShadow * 1.3f * leaf.shade)
        if (leaf.soft <= 0f) return leafItself(canvas, leaf)
        // Soft at its outline: around the sheet, with room for the stem.
        val area = RectF()
        leaf.shadow.computeBounds(area, true)
        area.set(max(area.left - 100f, -60f), max(area.top - 100f, -60f), min(area.right + 100f, 1980f), min(area.bottom + 100f, 1140f))
        softEdged(canvas, area, leaf.soft, { c, p ->
            c.save()
            c.concat(leaf.pose)
            c.drawPath(leaf.shape.sheet, p)
            leaf.shape.more?.let { c.drawPath(it, p) }
            c.drawPath(leaf.shape.rib, p)
            c.restore()
        }) { leafItself(canvas, leaf) }
    }

    private fun leafItself(canvas: Canvas, leaf: Leaf) {
        val near = leaf.near
        val b = body(near)
        val c = crest(near)
        val lush = lush(near)
        val shape = leaf.shape
        canvas.save()
        canvas.concat(leaf.pose)
        val p = paint()
        // Dark at the stem, full in the middle, lighter towards the tip.
        p.shader = LinearGradient(
            0f, 0f, shape.len, 0f, intArrayOf(mix(b, Color.BLACK, 0.84f), mix(b, lush, 0.55f), mix(lush, b, 0.8f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawPath(shape.sheet, p)
        shape.more?.let { canvas.drawPath(it, p) }
        p.shader = null
        // The half turned to the light is lighter.
        p.color = alpha(c, if (Look.light) 0.3f else 0.22f)
        canvas.drawPath(shape.half, p)
        shape.veins?.let { canvas.drawPath(it, stroke(1.5f, alpha(c, 0.2f + 0.25f * near))) }
        p.color = mix(c, b, 0.75f)
        canvas.drawPath(shape.rib, p)
        canvas.drawPath(shape.edge, stroke(2.5f, alpha(sun, (if (Look.light) 0.6f else 0.34f) * (0.3f + 0.7f * near))))
        canvas.restore()
    }

    // ----- the ground -----

    override fun ground(canvas: Canvas) {
        val sun = sun
        val p = paint()
        // Paper in the upper left, the air of the hour towards the leaves.
        p.shader = LinearGradient(
            0f, 0f, 1920f, 1080f,
            intArrayOf(Look.wallBase, Look.wallBase, mix(Look.wall4, Look.wallBase, if (Look.light) 0.55f else 0.42f), mix(Look.wall1, Look.wallBase, if (Look.light) 0.6f else 0.5f)),
            floatArrayOf(0f, 0.16f, 0.46f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        // One large still light from the upper left, bright at its heart and wide.
        val glare = if (night) 0.12f else if (Look.light) 0.6f else 0.2f
        p.shader = RadialGradient(
            120f, -80f, 1300f,
            intArrayOf(alpha(sun, (glare * 1.58f).coerceAtMost(1f)), alpha(sun, glare * 0.92f), alpha(sun, glare * 0.2f), alpha(sun, 0f)),
            floatArrayOf(0f, 0.08f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null

        // The far leaves, one shaft between them and the middle leaves, which cut across it, and the air between.
        for (i in 0 until FIRST_MOVING) {
            if (defs[i].depth == 1 && defs[i - 1].depth == 0) {
                shaft(canvas, floatArrayOf(1080f, 1170f, 1580f, 1470f))
                band(canvas, 300f)
                band(canvas, 600f)
            }
            drawLeaf(canvas, leaf(defs[i]))
        }
        band(canvas, 400f)

        // Shafts of light: long pale soft-edged sheets of air in front of the middle leaves. In the
        // design they fade a little, very slowly; here they stand.
        shaft(canvas, floatArrayOf(780f, 930f, 1330f, 1120f))
        shaft(canvas, floatArrayOf(1300f, 1470f, 1900f, 1690f))
        calm(canvas)
    }

    /** A shaft of light from the top edge to below the bottom one: its upper and lower corners, as x. */
    private fun shaft(canvas: Canvas, q: FloatArray) {
        val shaft = if (night) 0.1f else if (Look.light) 0.42f else 0.16f
        val p = Depth.soft(paint(), 16f)
        p.shader = LinearGradient(
            900f, -40f, 1330f, 1120f, intArrayOf(alpha(sun, shaft), alpha(sun, shaft * 0.4f), alpha(sun, 0f)), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawPath(Path().apply {
            moveTo(q[0], -40f); lineTo(q[1], -40f); lineTo(q[2], 1120f); lineTo(q[3], 1120f); close()
        }, p)
    }

    /** A band of air across the picture, 160 high, that parts two planes of leaves. */
    private fun band(canvas: Canvas, top: Float) {
        val c = skyAir
        val p = paint()
        p.shader = LinearGradient(0f, top, 0f, top + 160f, intArrayOf(alpha(c, 0f), alpha(c, 0.16f), alpha(c, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-40f, top, 1960f, top + 160f, p)
    }

    /** Towards the shelf the picture calms into the air. */
    private fun calm(canvas: Canvas, paint: Paint = paint()) {
        val c = skyAir
        paint.shader = LinearGradient(0f, 770f, 0f, 1080f, intArrayOf(alpha(c, 0f), alpha(c, 0.3f), alpha(c, 0.5f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-100f, 770f, 2020f, 1200f, paint)
    }

    /**
     * What [draw] paints inside [at], on a layer of its own, with the calm towards the shelf laid
     * only on what it holds, as much as it holds there: so a sheet calms as the ground under it does.
     */
    private fun calmed(canvas: Canvas, at: RectF, draw: (Canvas) -> Unit) {
        if (at.bottom <= 770f) return draw(canvas)
        canvas.saveLayer(at, null)
        draw(canvas)
        calm(canvas, paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) })
        canvas.restore()
    }

    // ----- the branch with the bird -----

    private val BRANCH = listOf(P(1975f, 420f), P(1700f, 520f), P(1350f, 500f), P(1010f, 462f))

    private fun along(t: Float): P {
        val u = 1 - t
        val (a, b, c, d) = BRANCH
        return P(
            u * u * u * a.x + 3 * u * u * t * b.x + 3 * u * t * t * c.x + t * t * t * d.x,
            u * u * u * a.y + 3 * u * u * t * b.y + 3 * u * t * t * c.y + t * t * t * d.y,
        )
    }

    private fun thick(t: Float) = 6.5f - 5f * t

    /** A thin tapering strip along a curve from the right edge, a few small leaves on it, and the bird near its end. All in one dark ink. */
    private fun branchShape(): Path {
        val top = ArrayList<P>()
        val bottom = ArrayList<P>()
        for (i in 0..24) {
            val t = i / 24f
            val p = along(t)
            val p1 = along(max(0f, t - 0.01f))
            val p2 = along(min(1f, t + 0.01f))
            val n = hypot(p2.x - p1.x, p2.y - p1.y)
            val nx = -(p2.y - p1.y) / n
            val ny = (p2.x - p1.x) / n
            val h = thick(t)
            top.add(P(p.x + nx * h, p.y + ny * h))
            bottom.add(P(p.x - nx * h, p.y - ny * h))
        }
        val path = line(top + bottom.reversed())
        val sprig = Path().apply {
            moveTo(0f, 0f); cubicTo(10f, -12f, 30f, -14f, 46f, 0f); cubicTo(30f, 10f, 10f, 10f, 0f, 0f); close()
        }
        val m = Matrix()
        for ((t, turn, size) in listOf(Triple(1f, 188f, 0.9f), Triple(0.96f, 232f, 0.8f), Triple(0.74f, 250f, 1f), Triple(0.6f, 105f, 0.9f), Triple(0.45f, 255f, 1.1f))) {
            val at = along(t)
            m.setScale(size, size)
            m.postRotate(turn)
            m.postTranslate(at.x, at.y)
            path.addPath(sprig, m)
        }
        return path
    }

    private fun branch(canvas: Canvas) {
        val ink = ink
        val p = paint()
        p.color = ink
        canvas.drawPath(branchShape(), p)
        val perch = along(0.88f)
        canvas.save()
        canvas.translate(perch.x, perch.y - thick(0.88f))
        canvas.drawPath(Path().apply { moveTo(-4f, -12f); lineTo(-4f, 0f); moveTo(6f, -12f); lineTo(6f, 0f) }, stroke(2.2f, ink))
        canvas.drawPath(Path().apply { moveTo(22f, -26f); lineTo(72f, 2f); lineTo(62f, 9f); lineTo(16f, -14f); close() }, p)
        canvas.save()
        canvas.rotate(24f, 4f, -30f)
        canvas.drawOval(4f - 31f, -30f - 19f, 4f + 31f, -30f + 19f, p)
        canvas.restore()
        canvas.drawCircle(-20f, -50f, 14f, p)
        p.color = mix(ink, crest(1f), 0.35f)
        canvas.drawPath(Path().apply { moveTo(-31f, -56f); lineTo(-47f, -50f); lineTo(-31f, -46f); close() }, p)
        p.color = mix(ink, air, 0.6f)
        canvas.drawPath(Path().apply { moveTo(-6f, -40f); cubicTo(12f, -42f, 30f, -30f, 42f, -14f); cubicTo(24f, -15f, 6f, -22f, -8f, -31f); close() }, p)
        p.color = sun
        canvas.drawCircle(-24f, -53f, 1.8f, p)
        // A lit edge over the head and along the back.
        canvas.drawPath(Path().apply {
            arcTo(RectF(-34f, -64f, -6f, -36f), -150.3f, 114.3f, true)
            moveTo(-4f, -51f)
            cubicTo(8f, -50f, 22f, -43f, 32f, -28f)
        }, stroke(2f, alpha(sun, 0.55f)))
        canvas.restore()
    }

    /** Where the branch and its bird lie at rest. */
    private fun branchPlace(): RectF {
        val at = RectF()
        branchShape().computeBounds(at, true)
        val perch = along(0.88f)
        val y = perch.y - thick(0.88f)
        at.union(perch.x - 52f, y - 70f, perch.x + 76f, y + 12f)
        at.inset(-6f, -6f)
        at.intersect(-60f, -60f, 1980f, 1140f)
        return at
    }

    // ----- the pieces -----

    override fun pieces(): List<Piece> {
        val out = ArrayList<Piece>()
        for (i in FIRST_MOVING until defs.size) {
            val leaf = leaf(defs[i])
            val (seconds, reach) = sways[i]
            val at = place(leaf)
            val sheet = Sheet(at, move = { t, m -> m.setRotate(Scene.swing(t, seconds, reach), leaf.def.x, leaf.def.y) }) { c -> calmed(c, at) { drawLeaf(it, leaf) } }
            out.add(sheet)
            // The branch lies in the middle distance: behind the near leaves, in front of the farther ones.
            // The artboard makes it 0.4 soft, less than the TV's blur does at this size, so it stays as it is.
            if (i == FIRST_MOVING) out.add(Sheet(branchPlace(), move = { t, m -> m.setRotate(Scene.swing(t, 17f, 0.5f), 1975f, 420f) }) { branch(it) })
        }
        out.add(motes())
        return out
    }

    /** Pollen that drifts in two swarms by day, fireflies that glow and fade in the dark. One run of numbers for both, as in the design. */
    private fun motes(): Live {
        class Speck(val x: Float, val y: Float, val r: Float, val light: Float, val seconds: Float, val ahead: Float, val swarm: Int)
        val dice = Dice(41)
        val specks = List(18) { i ->
            val x = 700f + dice.next() * 1150f
            val y = 160f + dice.next() * 620f
            val r = 1.4f + dice.next() * 1.8f
            Speck(x, y, r, 0.45f + dice.next() * 0.45f, 0f, 0f, i % 2)
        }
        val times = listOf(4f to 0f, 6.5f to 2f, 9f to 5f)
        val flies = List(18) { i ->
            val r = 1.8f + dice.next() * 1.6f
            val x = 700f + dice.next() * 1180f
            val y = 160f + dice.next() * 620f
            Speck(x, y, r, 1f, times[i % 3].first, times[i % 3].second, 0)
        }
        val sun = sun
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        if (Look.light) {
            val pollen = mix(mix(Look.wall2, Look.wall4, 0.5f), sun, 0.55f)
            return Live { canvas, t ->
                val dx0 = Scene.breath(t, 47f, 70f)
                val dy0 = Scene.breath(t, 47f, 38f)
                val dx1 = Scene.breath(t, 63f, -54f)
                val dy1 = Scene.breath(t, 63f, 46f)
                for (s in specks) {
                    dot.color = alpha(pollen, s.light)
                    canvas.drawCircle(s.x + if (s.swarm == 0) dx0 else dx1, s.y + if (s.swarm == 0) dy0 else dy1, s.r, dot)
                }
            }
        }
        // The glow is one small gradient around nought, moved and sized per fly: nothing is made anew per frame.
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(0f, 0f, 1f, alpha(sun, 0.5f), alpha(sun, 0f), Shader.TileMode.CLAMP)
        }
        return Live { canvas, t ->
            for (f in flies) {
                val shown = 0.575f + 0.425f * cos(TURN * (t + f.ahead) / f.seconds)
                glow.alpha = (shown * 255).toInt()
                canvas.save()
                canvas.translate(f.x, f.y)
                canvas.scale(f.r * 5f, f.r * 5f)
                canvas.drawCircle(0f, 0f, 1f, glow)
                canvas.restore()
                dot.color = alpha(sun, shown)
                canvas.drawCircle(f.x, f.y, f.r, dot)
            }
        }
    }
}
