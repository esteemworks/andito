package io.github.esteemworks.andito

import android.graphics.BlurMaskFilter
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
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Koi: a pond seen from above. The deep tone of the world lies in the middle, sheets of lighter
 * shallow water lie over it towards the shore, each with its shadow in the deep. Six koi swim
 * slow circles under nine lily pads, two of which carry a lotus.
 *
 * Paper with depth (06.12.2026, artboard KoiPaper): depth under water comes from the water
 * itself. The shore falls in steps, three ledges on the left, each a tone deeper and softer the
 * lower it lies, its shadow closer under it. The koi swim at depths: the deeper one swims, the
 * smaller and paler it is under the water over it, the softer, and the closer and tighter its
 * shadow lies under it. Two small pale koi swim far down in the deep, the uppermost one just under
 * the surface is sharp. A haze lies over the deep water, the light of the hour is mirrored on the
 * surface, the pads lie highest and throw the longest shadows, and towards the shelf the water calms.
 *
 * What moves: each fish turns around the middle of its circle and beats its tail. The lily pads
 * lie in three groups that rock a little on the water. Two rings grow from a point on the
 * surface and fade. In the dark, fireflies glow over the water. Nothing pulses.
 *
 * Drawn first in Claude Design (artboards Koi, KoiPaper). There the fine still rings on the
 * surface, the second breath of haze and the mirrored light lie over the fish; here they are part
 * of the ground, under them, so that the water costs one bitmap. The calm lies on the water and
 * the pads, not on the koi that swim through it.
 */
object Koi : Picture("koi", "Koi") {

    private const val D = (PI / 180).toFloat()
    private const val TURN = 6.2831855f

    private val night get() = Look.phase == Phase.NIGHT

    /** The light of the hour, the same as the sun of Dunes. It colors every line of light. */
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

    /** Water: the deeper ([t] towards 1), the more of the world's deep tone. The shallows are the paper ground. */
    private fun tone(t: Float) = mix(mix(Look.wall3, Look.wall2, if (Look.light) 0.72f else 0.5f), Look.wallBase, t * 0.66f)
    private val paper get() = mix(Color.WHITE, Look.wall1, if (Look.light) 0.80f else if (night) 0.40f else 0.66f)
    private val ink get() = mix(Look.wall3, Color.BLACK, if (Look.light) 0.42f else 0.30f)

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

    /** How strongly the light of the hour is mirrored on the surface. */
    private val glare
        get() = when (Look.phase) {
            Phase.MORNING -> 0.8f
            Phase.DAY -> 0.7f
            Phase.EVENING -> 0.6f
            Phase.NIGHT -> 0.35f
        }

    /** The haze over the deep water, strongest in the middle of the pool. */
    private fun haze(canvas: Canvas, strength: Float) {
        val far = tone(0.2f)
        val p = paint()
        p.shader = RadialGradient(1330f, 560f, 980f, intArrayOf(alpha(far, strength), alpha(far, strength * 0.55f), alpha(far, 0f)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
    }

    /** Towards the shelf the water calms into its light tone. */
    private fun calm(canvas: Canvas, paint: Paint = paint()) {
        val far = tone(0.2f)
        paint.shader = LinearGradient(0f, 770f, 0f, 1080f, intArrayOf(alpha(far, 0f), alpha(far, 0.3f), alpha(far, 0.5f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-100f, 770f, 2020f, 1180f, paint)
    }

    private fun stroke(width: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }

    /** A path written as in the design, from absolute M, L, C and Z only: the fish are drawn that way there. */
    private fun svg(d: String): Path {
        val path = Path()
        val parts = d.trim().split(Regex("\\s+"))
        var i = 0
        var command = 'M'
        fun n() = parts[i++].toFloat()
        while (i < parts.size) {
            val token = parts[i]
            if (token[0].isLetter()) {
                command = token[0]
                i++
                if (command == 'Z') {
                    path.close()
                    continue
                }
            }
            when (command) {
                'M' -> {
                    path.moveTo(n(), n())
                    command = 'L'
                }
                'L' -> path.lineTo(n(), n())
                'C' -> path.cubicTo(n(), n(), n(), n(), n(), n())
                else -> i++
            }
        }
        return path
    }

    // ----- the ground: the pool, the shallows, the still rings -----

    /**
     * A sheet of shallow water: its shore through these points, how it closes, its gradient, how
     * deep at either end, whether it faces the light, how soft it is, where its shadow falls and
     * how strongly its shore catches the light.
     */
    private class Shallow(
        val shore: List<Pair<Float, Float>>, val close: List<Pair<Float, Float>>, val from: Pair<Float, Float>, val to: Pair<Float, Float>,
        val deep: Pair<Float, Float>, val lit: Boolean, val soft: Float, val shadow: Pair<Float, Float>, val line: Float = 1f,
    )

    // The shore falls in steps: the lowest ledge reaches farthest into the pool and is the deepest
    // tone, the step on it lighter, the shallows in the corner lightest.
    private val shallows = listOf(
        Shallow(
            listOf(1370f to -60f, 1270f to 130f, 1130f to 320f, 1050f to 500f, 900f to 650f, 660f to 760f, 430f to 860f, 270f to 1000f, 200f to 1140f),
            listOf(-60f to 1140f, -60f to -60f), 0f to 0f, 1100f to 900f, 0.26f to 0.5f, false, 1.8f, 12f to 16f, 0.6f,
        ),
        Shallow(
            listOf(1250f to -60f, 1150f to 120f, 1010f to 300f, 930f to 470f, 790f to 600f, 560f to 690f, 330f to 790f, 170f to 950f, 90f to 1140f),
            listOf(-60f to 1140f, -60f to -60f), 0f to 0f, 1000f to 800f, 0.10f to 0.36f, false, 1.3f, 18f to 24f,
        ),
        Shallow(
            listOf(900f to -60f, 830f to 90f, 770f to 260f, 650f to 400f, 470f to 480f, 260f to 540f, 90f to 640f, -60f to 700f),
            listOf(-60f to -60f), 0f to 0f, 760f to 520f, 0f to 0.12f, false, 0.9f, 22f to 30f,
        ),
        Shallow(
            listOf(1980f to 500f, 1860f to 560f, 1760f to 690f, 1640f to 790f, 1480f to 860f, 1380f to 980f, 1340f to 1140f),
            listOf(1980f to 1140f), 1900f to 1080f, 1480f to 640f, 0.2f to 0.42f, true, 1.3f, 18f to 24f,
        ),
    )

    /** A soft line through points, each piece a curve that leaves a point in the direction of its neighbours. */
    private fun smooth(p: List<Pair<Float, Float>>, into: Path) {
        into.moveTo(p[0].first, p[0].second)
        for (i in 0 until p.size - 1) {
            val a = p[max(0, i - 1)]
            val b = p[i]
            val c = p[i + 1]
            val d = p[min(p.size - 1, i + 2)]
            into.cubicTo(
                b.first + (c.first - a.first) / 6, b.second + (c.second - a.second) / 6,
                c.first - (d.first - b.first) / 6, c.second - (d.second - b.second) / 6, c.first, c.second,
            )
        }
    }

    override fun ground(canvas: Canvas) {
        val sun = sun
        val p = paint()
        // The pool: the deep tone in the middle, the paper ground towards the shore.
        p.shader = RadialGradient(1330f, 560f, 1150f, intArrayOf(tone(1f), tone(0.62f), tone(0.2f)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)

        // The shallows, each casting its shadow into the deep and catching the light along its
        // shore. The lower a step lies, the softer it is: each one shape, soft at its outline.
        for (s in shallows) {
            val shore = Path()
            smooth(s.shore, shore)
            val sheet = Path(shore).apply {
                for ((x, y) in s.close) lineTo(x, y)
                close()
            }
            Wallpaper.shadow(canvas, sheet, s.shadow.first, s.shadow.second, 18f, Look.wallShadow * 0.9f)
            val fill = Depth.soft(paint(), s.soft)
            fill.shader = LinearGradient(s.from.first, s.from.second, s.to.first, s.to.second, tone(s.deep.first), tone(s.deep.second), Shader.TileMode.CLAMP)
            canvas.drawPath(sheet, fill)
            val line = if (s.lit) (if (Look.light) 0.6f else 0.28f) else (if (Look.light) 0.35f else 0.12f) * s.line
            canvas.drawPath(shore, Depth.soft(stroke(2.5f, alpha(sun, line)), s.soft))
        }
        p.shader = null
        // Haze over the deep water, and a second breath of it that the design lays over the koi.
        haze(canvas, 0.14f + 0.07f)
        // The light of the hour mirrored on the surface.
        p.shader = RadialGradient(
            1420f, 170f, 380f,
            intArrayOf(alpha(sun, glare * 0.95f), alpha(sun, glare * 0.55f), alpha(sun, glare * 0.12f), alpha(sun, 0f)),
            floatArrayOf(0f, 0.08f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null

        // Fine still rings on the surface, each fainter than the one inside it.
        val ring = stroke(2f, sun)
        for ((x, y, radii) in listOf(
            Triple(1175f, 430f, floatArrayOf(20f, 44f, 72f)), Triple(1440f, 770f, floatArrayOf(26f, 54f)), Triple(1010f, 180f, floatArrayOf(16f, 36f)),
            Triple(960f, 660f, floatArrayOf(80f, 98f)), Triple(1700f, 262f, floatArrayOf(112f, 128f)),
        )) {
            radii.forEachIndexed { k, r ->
                ring.color = alpha(sun, (if (Look.light) 0.55f else 0.3f) / (1 + k * 0.8f))
                canvas.drawCircle(x, y, r, ring)
            }
        }
        calm(canvas)
    }

    // ----- the koi -----

    /**
     * One koi: the middle of its circle and how far out it swims, where on the circle it starts
     * (degrees), which way round it swims, its size, which patches it wears, the seconds of one
     * round and of one beat of the tail. [z] is how high it swims, from the floor of the deep (0)
     * to just under the surface (1); [colors] which fish's colors it wears.
     */
    private class Fish(
        val cx: Float, val cy: Float, val radius: Float, val start: Float, val way: Int, val size: Float,
        val patches: Int, val seconds: Float, val beat: Float, val z: Float, val colors: Int,
    ) {
        /** The deeper it swims, the closer its shadow lies under it. */
        val shadowX = Math.round(5 + 13 * z).toFloat()
        val shadowY = Math.round(7 + 17 * z).toFloat()

        /** The deepest are a breath soft, those between a little, the uppermost sharp. */
        val soft = if (z < 0.3f) 1.4f else if (z < 0.9f) 0.7f else 0f

        val x = cx + radius * cos(start * D)
        val y = cy + radius * sin(start * D)
        val heading = start + 90f * way

        /** Where the root of the tail lies at rest: the tail beats around it. */
        val tailX = x - 70f * size * cos(heading * D)
        val tailY = y - 70f * size * sin(heading * D)

        /** From the fish's own measure, nose to the right at +150, into the picture. */
        fun pose() = Matrix().apply {
            setScale(size, size)
            postRotate(heading)
            postTranslate(x, y)
        }

        /** How far round its circle the fish has turned at second [t]: the body and the tail have to agree on it. */
        fun turned(t: Float) = 360f * way * ((t / seconds) % 1f)
    }

    private val fishes = listOf(
        Fish(1240f, 560f, 330f, -115f, 1, 1.10f, 0, 72f, 2.6f, 1f, 0),
        Fish(1560f, 430f, 250f, -160f, -1, 0.96f, 1, 58f, 2.2f, 0.62f, 1),
        Fish(820f, 770f, 300f, -70f, 1, 0.90f, 2, 86f, 3.0f, 0.8f, 2),
        Fish(1700f, 930f, 400f, -135f, -1, 0.86f, 1, 66f, 2.4f, 0.5f, 3),
        // Two small koi far down in the deep: pale with the water over them, their shadows right under them.
        Fish(1330f, 400f, 200f, 150f, 1, 0.6f, 2, 94f, 3.4f, 0.12f, 0),
        Fish(1050f, 560f, 250f, 20f, -1, 0.54f, 0, 110f, 3.8f, 0f, 3),
    )

    private val BODY = svg("M 150 0 C 150 -20 118 -37 78 -37 C 30 -37 -30 -22 -72 -9 L -72 9 C -30 22 30 37 78 37 C 118 37 150 20 150 0 Z")
    private val TAIL = svg("M -66 0 C -90 -8 -118 -30 -152 -46 C -146 -28 -138 -12 -128 0 C -138 12 -146 28 -152 46 C -118 30 -90 8 -66 0 Z")
    private val RAYS = svg("M -72 0 L -140 -34 M -72 0 L -126 0 M -72 0 L -140 34")
    private val SIDE_FINS = listOf(
        svg("M 96 -31 C 92 -50 70 -72 40 -78 C 44 -60 54 -42 68 -32 Z"),
        svg("M 96 31 C 92 50 70 72 40 78 C 44 60 54 42 68 32 Z"),
    )
    private val BACK_FINS = listOf(
        svg("M -2 -26 C -10 -40 -26 -50 -44 -52 C -38 -40 -30 -30 -20 -22 Z"),
        svg("M -2 26 C -10 40 -26 50 -44 52 C -38 40 -30 30 -20 22 Z"),
    )
    private val BACK = svg("M 138 0 C 132 -11 104 -17 76 -17 C 30 -17 -30 -9 -68 -3 L -68 3 C -30 9 30 17 76 17 C 104 17 132 11 138 0 Z")
    private val PATCHES = listOf(
        listOf(
            "M 96 -40 C 70 -44 40 -40 30 -18 C 24 0 44 12 66 6 C 88 0 112 -14 96 -40 Z",
            "M 10 40 C -14 44 -40 30 -44 10 C -46 -6 -24 -10 -6 -2 C 12 6 26 24 10 40 Z",
            "M -40 -20 C -56 -22 -74 -14 -74 0 C -74 10 -58 10 -48 4 C -40 0 -34 -12 -40 -20 Z",
        ),
        listOf(
            "M 152 -40 L 152 40 L 112 40 C 104 20 100 -6 116 -40 Z",
            "M 60 -40 C 30 -46 -4 -40 -10 -16 C -14 4 14 16 40 10 C 62 4 80 -18 60 -40 Z",
            "M -20 40 C -44 40 -66 24 -64 6 C -62 -6 -40 -4 -28 6 C -18 14 -10 30 -20 40 Z",
        ),
        listOf(
            "M 124 -40 C 96 -44 78 -20 84 0 C 90 22 110 44 132 40 C 120 20 118 -14 124 -40 Z",
            "M 30 44 C 4 40 -16 18 -8 -4 C 0 -22 28 -22 40 -6 C 50 8 48 34 30 44 Z",
            "M -36 -24 C -58 -20 -72 -6 -70 6 C -60 12 -44 6 -36 -4 Z",
        ),
    ).map { set -> set.map { svg(it) } }

    /**
     * The colors of a fish: head end and tail end of its body, and its patches, each veiled by the
     * water over it: the deeper it swims, the more of the water's tone.
     */
    private fun palette(fish: Fish): Triple<Int, Int, Int> {
        val (head, end, patch) = colorsOf(fish.colors)
        return Triple(veil(fish, head), veil(fish, end), veil(fish, patch))
    }

    private fun veil(fish: Fish, color: Int) = mix(color, tone(0.55f), 1 - (1 - fish.z) * (if (Look.light) 0.44f else 0.5f))

    private fun colorsOf(i: Int): Triple<Int, Int, Int> {
        val l = Look.light
        val w1 = Look.wall1
        val w2 = Look.wall2
        val w3 = Look.wall3
        val paper = paper
        return when (i) {
            0 -> Triple(if (l) mix(mix(w2, w3, 0.60f), Color.BLACK, 0.90f) else mix(w1, w2, 0.80f), if (l) mix(w2, w3, 0.80f) else mix(w2, w1, 0.85f), paper)
            1 -> Triple(paper, mix(paper, w1, 0.55f), if (l) mix(w3, w2, 0.62f) else mix(w2, w3, 0.85f))
            2 -> Triple(if (l) mix(w3, Color.BLACK, 0.86f) else mix(w2, w3, 0.60f), if (l) mix(w3, w2, 0.70f) else mix(w2, w3, 0.80f), if (l) mix(w1, Color.WHITE, 0.70f) else mix(w1, paper, 0.6f))
            else -> Triple(if (l) mix(w3, w2, 0.75f) else mix(Look.wall4, w2, 0.55f), if (l) mix(w2, w3, 0.60f) else mix(w2, Look.wall4, 0.70f), paper)
        }
    }

    /** The fish without its tail fin: side fins, body, patches, eyes, and its shadow on the bottom. */
    private fun fishBody(canvas: Canvas, i: Int) {
        val fish = fishes[i]
        val pose = fish.pose()
        val (head, end, patch) = palette(fish)
        val paper = veil(fish, paper)
        val fin = alpha(mix(end, paper, 0.6f), 0.88f)

        // The shadow is the whole fish with its tail at rest, dark and blurred on the bottom of
        // the pool: the deeper the fish, the closer, tighter and darker.
        val shade = Path(TAIL)
        for (part in SIDE_FINS + BODY) shade.op(part, Path.Op.UNION)
        shade.transform(pose)
        Wallpaper.shadow(canvas, shade, fish.shadowX, fish.shadowY, if (fish.z < 0.3f) 5f else 10f, Look.wallShadow * (1.45f - 0.5f * fish.z))
        val bounds = RectF()
        shade.computeBounds(bounds, true)
        bounds.inset(-4f, -4f)
        val outline = Path()
        for (part in SIDE_FINS + BACK_FINS + BODY) outline.addPath(part, pose)
        softEdged(canvas, bounds, fish.soft, { c, p -> c.drawPath(outline, p) }) { fishItself(canvas, fish, pose, head, end, patch, paper, fin) }
    }

    private fun fishItself(canvas: Canvas, fish: Fish, pose: Matrix, head: Int, end: Int, patch: Int, paper: Int, fin: Int) {
        canvas.save()
        canvas.concat(pose)
        val p = paint()
        p.color = fin
        for (part in SIDE_FINS + BACK_FINS) canvas.drawPath(part, p)
        p.shader = LinearGradient(150f, 0f, -80f, 0f, head, end, Shader.TileMode.CLAMP)
        canvas.drawPath(BODY, p)
        p.shader = null
        canvas.save()
        canvas.clipPath(BODY)
        p.color = patch
        for (part in PATCHES[fish.patches]) canvas.drawPath(part, p)
        canvas.restore()
        // A pale line of light along the back.
        p.color = alpha(paper, 0.3f)
        canvas.drawPath(BACK, p)
        p.color = ink
        canvas.drawCircle(124f, -17f, 3.2f, p)
        canvas.drawCircle(124f, 17f, 3.2f, p)
        canvas.restore()
    }

    private fun fishTail(canvas: Canvas, i: Int) {
        val fish = fishes[i]
        val (_, end, _) = palette(fish)
        val pose = fish.pose()
        val outline = Path(TAIL).apply { transform(pose) }
        val bounds = RectF()
        outline.computeBounds(bounds, true)
        bounds.inset(-4f, -4f)
        softEdged(canvas, bounds, fish.soft, { c, p -> c.drawPath(outline, p) }) {
            canvas.save()
            canvas.concat(pose)
            val p = paint()
            p.color = alpha(mix(end, veil(fish, paper), 0.6f), 0.88f)
            canvas.drawPath(TAIL, p)
            canvas.drawPath(RAYS, stroke(1.6f, alpha(end, 0.45f)))
            canvas.restore()
        }
    }

    /** The place a part of the fish covers at rest, from a box in the fish's own measure, with its shadow and room for the blur. */
    private fun place(fish: Fish, box: RectF, shadow: Boolean): RectF {
        val at = RectF()
        fish.pose().mapRect(at, box)
        if (shadow) at.union(RectF(at.left + fish.shadowX, at.top + fish.shadowY, at.right + fish.shadowX, at.bottom + fish.shadowY))
        at.inset(if (shadow) -20f else -3f, if (shadow) -20f else -3f)
        return at
    }

    // ----- the lily pads -----

    /** A pad: its middle, its radius, where the cut points (degrees), which of two greens, and the size of a lotus on it (0 = none). */
    private class Pad(val x: Float, val y: Float, val r: Float, val phi: Float, val green: Int, val lotus: Float)

    private val pads = listOf(
        Pad(1700f, 262f, 96f, 70f, 0, 1f), Pad(1822f, 372f, 72f, 150f, 1, 0f), Pad(1600f, 640f, 104f, 20f, 0, 1.1f),
        Pad(1730f, 735f, 78f, 115f, 1, 0f), Pad(1856f, 610f, 84f, 60f, 0, 0f), Pad(1130f, 812f, 108f, -30f, 1, 0f),
        Pad(1292f, 892f, 80f, 95f, 0, 0f), Pad(560f, 640f, 84f, 40f, 1, 0f), Pad(960f, 660f, 64f, 130f, 0, 0f),
    )

    /**
     * Pads that rock together as one sheet: which ones, the seconds of one rock, how far it
     * shifts and turns. The design rocks every pad by itself; nine sheets for them would cost more
     * than they show. The widest group turns least, so its outer pads move no more than in the design.
     */
    private class Cluster(val members: IntArray, val seconds: Float, val dx: Float, val dy: Float, val turn: Float)

    private val clusters = listOf(
        Cluster(intArrayOf(0, 1), 23f, 4f, -2f, 1.6f),
        Cluster(intArrayOf(2, 3, 4), 19f, 3f, 4f, 1.2f),
        Cluster(intArrayOf(5, 6, 7, 8), 21f, 5f, 2f, -0.8f),
    )

    /** A pad's outline: a disc with a narrow wedge cut from the edge in to near the middle. */
    private fun disc(x: Float, y: Float, r: Float, phi: Float, half: Float, tip: Float) = Path().apply {
        moveTo(x + tip * cos(phi * D), y + tip * sin(phi * D))
        lineTo(x + r * cos((phi + half) * D), y + r * sin((phi + half) * D))
        arcTo(RectF(x - r, y - r, x + r, y + r), phi + half, 360f - 2 * half)
        close()
    }

    private val PETAL = svg("M 0 4 C 13 -8 14 -30 0 -56 C -14 -30 -13 -8 0 4 Z")

    private fun pad(canvas: Canvas, pad: Pad) {
        val l = Look.light
        val w1 = Look.wall1
        val w2 = Look.wall2
        val w3 = Look.wall3
        val paper = paper
        val pa0 = if (l) mix(w2, w3, 0.40f) else mix(w2, w1, 0.82f)
        val (inner, outer) = if (pad.green == 0) pa0 to (if (l) mix(w3, Color.BLACK, 0.90f) else mix(w3, w2, 0.60f))
        else (if (l) mix(w2, w3, 0.62f) else w2) to (if (l) mix(w3, Color.BLACK, 0.80f) else mix(w3, w2, 0.72f))
        val (x, y, r) = Triple(pad.x, pad.y, pad.r)

        // A pad lies on the surface, highest of all, so its shadow falls further than that of any fish.
        val rim = disc(x, y, r, pad.phi, 9f, r * 0.12f)
        Wallpaper.shadow(canvas, rim, 30f, 38f, 14f, Look.wallShadow * 1.5f)
        val p = paint()
        p.color = mix(w3, Color.BLACK, if (l) 0.70f else 0.58f)
        canvas.drawPath(rim, p)
        val face = disc(x, y, r - 5f, pad.phi, 10.5f, r * 0.17f)
        val box = RectF()
        face.computeBounds(box, true)
        p.shader = RadialGradient(
            box.left + box.width() * 0.34f, box.top + box.height() * 0.3f, (box.width() + box.height()) / 2 * 0.85f,
            inner, outer, Shader.TileMode.CLAMP,
        )
        canvas.drawPath(face, p)
        p.shader = null

        val veins = Path()
        for (k in 0 until 9) {
            veins.moveTo(x + r * 0.17f * cos(pad.phi * D), y + r * 0.17f * sin(pad.phi * D))
            val a = (pad.phi + 40f + k * 35f) * D
            veins.lineTo(x + r * 0.86f * cos(a), y + r * 0.86f * sin(a))
        }
        canvas.drawPath(veins, stroke(1.6f, alpha(mix(pa0, paper, 0.5f), 0.5f)))
        // Light on the rim turned towards the upper left.
        val arc = Path().apply { arcTo(RectF(x - r + 2.5f, y - r + 2.5f, x + r - 2.5f, y + r - 2.5f), 200f, 80f, true) }
        canvas.drawPath(arc, stroke(2.5f, alpha(sun, if (l) 0.6f else if (night) 0.3f else 0.4f)))

        if (pad.lotus > 0f) {
            val fx = x - r * 0.12f
            val fy = y - r * 0.1f
            val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = alpha(Color.BLACK, (Look.wallShadow * 1.3f).coerceIn(0f, 1f))
                maskFilter = BlurMaskFilter(8f, BlurMaskFilter.Blur.NORMAL)
            }
            canvas.drawCircle(fx + 8f, fy + 11f, 46f * pad.lotus, shade)
            // Three rings of petals, each a gradient from its foot to its tip, the inner ones paler.
            val rings = listOf(
                Triple(9, 1f, 0f) to (mix(w2, w1, 0.5f) to w1),
                Triple(8, 0.76f, 20f) to (w1 to mix(w1, paper, 0.5f)),
                Triple(6, 0.5f, 8f) to (mix(w1, paper, 0.4f) to paper),
            )
            for ((ring, colors) in rings) {
                val (count, size, offset) = ring
                p.shader = LinearGradient(0f, 4f, 0f, -56f, colors.first, colors.second, Shader.TileMode.CLAMP)
                for (k in 0 until count) {
                    canvas.save()
                    canvas.translate(fx, fy)
                    canvas.rotate(offset + k * 360f / count)
                    canvas.scale(size * pad.lotus, size * pad.lotus)
                    canvas.drawPath(PETAL, p)
                    canvas.restore()
                }
            }
            p.shader = null
            p.color = mix(Look.wall4, w2, 0.5f)
            canvas.drawCircle(fx, fy, 8f * pad.lotus, p)
        }
    }

    // ----- the pieces -----

    override fun pieces(): List<Piece> {
        val out = ArrayList<Piece>()
        // From the deepest koi up to the one just under the surface.
        for (i in fishes.indices.sortedBy { fishes[it].z }) {
            val fish = fishes[i]
            // The body with its shadow first, then the tail over that shadow, as the design has them.
            out.add(Sheet(place(fish, RectF(-152f, -78f, 150f, 78f), true), move = { t, m -> m.setRotate(fish.turned(t), fish.cx, fish.cy) }) { fishBody(it, i) })
            out.add(
                Sheet(place(fish, RectF(-152f, -46f, -66f, 46f), false), move = { t, m ->
                    m.setRotate(Scene.swing(t, fish.beat, 12f), fish.tailX, fish.tailY)
                    m.postRotate(fish.turned(t), fish.cx, fish.cy)
                }) { fishTail(it, i) },
            )
        }
        // The first ring starts where it has grown to its drawn size, so the still picture shows it as the design does.
        out.add(ripple(1250f, 596f, 40f, 62f, 13f, 3.46f))
        out.add(ripple(1492f, 318f, 34f, 54f, 19f, 7f))
        for (cluster in clusters) {
            val at = RectF()
            val middle = RectF()
            for (i in cluster.members) {
                val pad = pads[i]
                middle.union(pad.x - pad.r, pad.y - pad.r, pad.x + pad.r, pad.y + pad.r)
                at.union(pad.x - pad.r - 4f, pad.y - pad.r - 4f, pad.x + pad.r + 30f + 28f, pad.y + pad.r + 38f + 28f)
            }
            val px = middle.centerX()
            val py = middle.centerY()
            out.add(
                Sheet(at, move = { t, m ->
                    m.setRotate(Scene.swing(t, cluster.seconds, cluster.turn), px, py)
                    m.postTranslate(Scene.swing(t, cluster.seconds, cluster.dx), Scene.swing(t, cluster.seconds, cluster.dy))
                }) { canvas ->
                    // The pads on a layer of their own, so the calm towards the shelf lies only on them and their shadows.
                    canvas.saveLayer(at, null)
                    for (i in cluster.members) pad(canvas, pads[i])
                    if (at.bottom > 770f) calm(canvas, paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) })
                    canvas.restore()
                },
            )
        }
        if (!Look.light) out.add(fireflies())
        return out
    }

    /**
     * Two rings that grow from a point on the surface and fade, once every [seconds], [ahead]
     * seconds into that at the start. They are drawn at their largest and only ever shrunk, so
     * they stay sharp; the line is thinner while they are small, as a ripple's is.
     */
    private fun ripple(x: Float, y: Float, inner: Float, outer: Float, seconds: Float, ahead: Float): Sheet {
        val largest = 2.5f
        val room = outer * largest + 4f
        return Sheet(
            RectF(x - room, y - room, x + room, y + room),
            move = { t, m ->
                val way = ((t + ahead) / seconds) % 1f
                val size = if (way < 0.72f) 0.12f + 2.38f * way / 0.72f else largest
                m.setScale(size / largest, size / largest, x, y)
            },
            shine = { t ->
                val way = ((t + ahead) / seconds) % 1f
                when {
                    way < 0.09f -> 0.6f * way / 0.09f
                    way < 0.72f -> 0.6f * (1 - (way - 0.09f) / 0.63f)
                    else -> 0f
                }
            },
        ) { canvas ->
            val line = stroke(2.5f, sun)
            canvas.drawCircle(x, y, inner * largest, line)
            canvas.drawCircle(x, y, outer * largest, line)
        }
    }

    /** Fireflies over the water in the dark: two swarms that drift slowly, each fly glowing and fading in its own time. */
    private fun fireflies(): Live {
        class Fly(val x: Float, val y: Float, val r: Float, val seconds: Float, val ahead: Float, val swarm: Int)
        val dice = Dice(23)
        val times = listOf(4f to 0f, 6.5f to 2f, 9f to 5f)
        val all = List(16) { i ->
            val r = 1.8f + dice.next() * 1.6f
            val x = 700f + dice.next() * 1180f
            val y = 150f + dice.next() * 630f
            Fly(x, y, r, times[i % 3].first, times[i % 3].second, i % 2)
        }
        val sun = sun
        // The glow is one small gradient around nought, moved and sized per fly: nothing is made anew per frame.
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(0f, 0f, 1f, alpha(sun, 0.5f), alpha(sun, 0f), Shader.TileMode.CLAMP)
        }
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        return Live { canvas, t ->
            val dx0 = Scene.breath(t, 41f, 18f)
            val dy0 = Scene.breath(t, 41f, -10f)
            val dx1 = Scene.breath(t, 53f, -14f)
            val dy1 = Scene.breath(t, 53f, 12f)
            for (fly in all) {
                val shown = 0.575f + 0.425f * cos(TURN * (t + fly.ahead) / fly.seconds)
                val x = fly.x + if (fly.swarm == 0) dx0 else dx1
                val y = fly.y + if (fly.swarm == 0) dy0 else dy1
                glow.alpha = (shown * 255).toInt()
                canvas.save()
                canvas.translate(x, y)
                canvas.scale(fly.r * 5f, fly.r * 5f)
                canvas.drawCircle(0f, 0f, 1f, glow)
                canvas.restore()
                dot.color = alpha(sun, shown)
                canvas.drawCircle(x, y, fly.r, dot)
            }
        }
    }
}
