package io.github.esteemworks.andito

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Orbit: a ringed planet of paper, banded and lit from the upper left, with two moons that
 * travel around it on long ellipses. Nebulae of cut paper, a small far planet and the hairlines of
 * the two paths stand still in the ground. The planet with its rings floats a few pixels up and
 * down. The large moon passes behind the planet and in front of it again, the small one stays
 * outside the rings. Stars and a few sparkles flicker.
 *
 * Paper with depth (06.12.2026, artboard OrbitPaper), in four steps carried by size, tone and
 * overlap more than by blur. Farthest the stars, behind the nebulae and as soft as they are; the
 * nebulae pale under a breath of the ground; then the small planet, a little soft; then the ringed
 * planet and its moons, sharp. Nearest of all a large moon half out of the picture at the left,
 * turned away from the light, dark with a lit rim, its shadow the longest; it sways a few pixels.
 * The light stands outside the frame, upper left, and glows into the corner. Towards the shelf the
 * ground settles over stars, hairlines and the lower nebula.
 *
 * Drawn first in Claude Design (artboards Orbit, OrbitPaper). There the nebulae drift a little and
 * the rings tilt by a degree; here the nebulae stand still and the rings keep their middle tilt of
 * 18 degrees. The artboard's 260 stars are about 150 here. They lie behind the nebulae: those that
 * a nebula would hide are left out, the rest are drawn soft from small pictures made once.
 */
object Orbit : Picture("orbit", "Orbit") {

    private const val CX = 1390f
    private const val CY = 620f
    private const val PR = 325f

    /** How far the rings are seen from above: their height over their width. */
    private const val E = 0.3f

    /** The tilt of the rings around the planet's middle. */
    private const val TILT = 18f

    private val night get() = Look.phase == Phase.NIGHT
    private val warm get() = mix(Look.wall1, Look.wall4, 0.6f)

    /** The color of the light, as the other pictures have it for sun and moon. The light itself stands outside the frame, upper left. */
    private val sunc get() = when (Look.phase) {
        Phase.NIGHT -> 0xFFE9ECFF.toInt()
        Phase.DAY -> mix(Color.WHITE, 0xFFFFE2A0.toInt(), 0.55f)
        Phase.MORNING -> mix(Color.WHITE, 0xFFFFC27A.toInt(), 0.40f)
        Phase.EVENING -> mix(Color.WHITE, warm, 0.42f)
    }
    private val deep get() = mix(Look.wall3, Color.BLACK, if (Look.light) 0.8f else 0.5f)
    private val ink get() = mix(Look.wall3, Color.BLACK, if (Look.light) 0.42f else 0.30f)
    private val shade get() = if (Look.light) 0.34f else 0.5f
    private val shade2 get() = if (Look.light) 0.22f else 0.4f
    private val rimLight get() = if (Look.light) 0.6f else 0.4f
    private val cast get() = if (Look.light) 0.3f else 0.62f

    // Rings and moons: bright against the dark ground, a tone deeper on the cream one so the paper model keeps its edges.
    private val ringA get() = if (Look.light) mix(Look.wall2, Look.wall4, 0.6f) else warm
    private val ringB get() = if (Look.light) mix(Look.wall2, Look.wall3, 0.6f) else mix(Look.wall2, Look.wall1, 0.55f)
    private val ringC get() = if (Look.light) mix(Look.wall3, Color.BLACK, 0.85f) else mix(Look.wall3, Look.wall2, 0.45f)
    private val far get() = if (Look.light) mix(Look.wall2, Look.wall3, 0.5f) else mix(Look.wall2, Look.wall4, 0.5f)

    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    /** The ground's own gradient, from the upper left to the lower right. */
    private fun sky() = LinearGradient(
        0f, 0f, 1920f, 1080f,
        intArrayOf(
            Look.wallBase,
            mix(Look.wall4, Look.wallBase, if (Look.light) 0.26f else 0.12f),
            mix(Look.wall3, Look.wallBase, if (Look.light) 0.22f else 0.3f),
        ),
        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
    )

    /** How strongly the light outside the frame glows into the corner. */
    private val glow get() = if (Look.light) 1f else if (night) 0.4f else 0.65f

    /** How soft the farthest plane is, the stars and nebulae; the small planet comes next. */
    private const val NEBULA_SOFT = 1.8f
    private const val STAR_SOFT = 1.6f
    private const val FAR_PLANET_SOFT = 1.1f

    private fun blurred(color: Int, radius: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
    }

    private fun line(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        this.color = color
    }

    // ----- shapes -----

    /** A sheet with a round hole: what is left is the side of a disc that lies away from the light. */
    private fun lune(cx: Float, cy: Float, r: Float, ox: Float, oy: Float, r2: Float) = Path().apply {
        fillType = Path.FillType.EVEN_ODD
        addRect(cx - r * 1.6f, cy - r * 1.6f, cx + r * 1.6f, cy + r * 1.6f, Path.Direction.CW)
        addCircle(cx + ox, cy + oy, r2, Path.Direction.CW)
    }

    /** The thin edge of light on the side of a disc that faces the light, from angle [from] to [to]. */
    private fun limb(cx: Float, cy: Float, r: Float, from: Float = 2.88f, to: Float = 4.97f) = Path().apply {
        arcTo(RectF(cx - r, cy - r, cx + r, cy + r), Math.toDegrees(from.toDouble()).toFloat(), Math.toDegrees((to - from).toDouble()).toFloat(), true)
    }

    /** A closed smooth line through the points. */
    private fun smooth(p: List<PointF>): Path {
        val path = Path()
        val n = p.size
        path.moveTo(p[0].x, p[0].y)
        for (i in 0 until n) {
            val a = p[(i + n - 1) % n]
            val b = p[i]
            val c = p[(i + 1) % n]
            val e = p[(i + 2) % n]
            path.cubicTo(b.x + (c.x - a.x) / 6, b.y + (c.y - a.y) / 6, c.x - (e.x - b.x) / 6, c.y - (e.y - b.y) / 6, c.x, c.y)
        }
        path.close()
        return path
    }

    /** A closed outline from a few sine terms around a middle: each term is how often, how much, where it begins. */
    private fun blob(cx: Float, cy: Float, rx: Float, ry: Float, rot: Float, terms: Array<FloatArray>): Path {
        val cr = cos(rot)
        val sr = sin(rot)
        val pts = List(72) { i ->
            val a = i / 72f * 2 * PI.toFloat()
            var r = 1f
            for (t in terms) r += t[1] * sin(t[0] * a + t[2])
            val x = rx * r * cos(a)
            val y = ry * r * sin(a)
            PointF(cx + x * cr - y * sr, cy + x * sr + y * cr)
        }
        return smooth(pts)
    }

    /** The four rings, flat sheets in the plane of the equator seen from a little above: inner and outer edge as parts of the size of the planet. */
    private val ringSizes = listOf(1.24f to 1.36f, 1.4f to 1.68f, 1.72f to 1.99f, 2.03f to 2.1f)

    private fun ringPath(inner: Float, outer: Float) = Path().apply {
        fillType = Path.FillType.EVEN_ODD
        addOval(CX - outer * PR, CY - outer * PR * E, CX + outer * PR, CY + outer * PR * E, Path.Direction.CW)
        addOval(CX - inner * PR, CY - inner * PR * E, CX + inner * PR, CY + inner * PR * E, Path.Direction.CW)
    }

    private fun allRings() = Path().apply {
        fillType = Path.FillType.EVEN_ODD
        for ((inner, outer) in ringSizes) addPath(ringPath(inner, outer))
    }

    // ----- the ground -----

    override fun ground(canvas: Canvas) {
        val light = Look.light
        val p = paint()
        p.shader = sky()
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null

        nebulae(canvas)
        // A faint haze of the ground over the nebulae, so they sit far behind the planet.
        p.shader = sky()
        p.alpha = (0.2f * 255).toInt()
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.alpha = 255
        // The light outside the frame, upper left, glowing into the corner.
        val sun = sunc
        val g = glow
        p.shader = RadialGradient(
            -200f, -240f, 1300f,
            intArrayOf(alpha(sun, g * 0.95f), alpha(sun, g * 0.55f), alpha(sun, g * 0.12f), alpha(sun, 0f)),
            floatArrayOf(0f, 0.08f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(-200f, -240f, 1300f, p)
        p.shader = null

        // The paths of the two moons as hairlines.
        val hair = line(alpha(if (light) ink else mix(Look.wall1, Color.WHITE, 0.6f), if (light) 0.22f else 0.16f), 1.5f)
        for ((rx, ry, turn) in listOf(Triple(760f, 273.6f, 14f), Triple(860f, 378.4f, 6f))) {
            canvas.save()
            canvas.translate(CX, CY)
            canvas.rotate(turn)
            canvas.drawOval(-rx, -ry, rx, ry, hair)
            canvas.restore()
        }

        Depth.softly(canvas, RectF(282f, 592f, 392f, 702f), FAR_PLANET_SOFT) { farPlanet(it) }

        // Towards the shelf the ground itself settles over what lies far: stars, hairlines, the lower nebula.
        p.shader = ComposeShader(
            sky(),
            LinearGradient(0f, 790f, 0f, 1080f, intArrayOf(alpha(Color.WHITE, 0f), alpha(Color.WHITE, 0.85f), alpha(Color.WHITE, 0.92f)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP),
            PorterDuff.Mode.DST_IN,
        )
        canvas.drawRect(0f, 790f, 1920f, 1080f, p)
        p.shader = null
    }

    /** How much of the calm towards the shelf lies over a point at [y]: what is far fades there. */
    private fun calmAt(y: Float): Float = when {
        y <= 790f -> 0f
        y <= 906f -> 0.85f * (y - 790f) / 116f
        else -> 0.85f + 0.07f * ((y - 906f) / 174f).coerceAtMost(1f)
    }

    /** Where the nebulae lie: the stars behind them do not show. */
    private fun nebulaShapes(): List<Path> = nebulaList().map { n -> blob(n.x, n.y, n.rx * n.size, n.ry * n.size, n.rot, n.terms) }

    private class Nebula(val x: Float, val y: Float, val rx: Float, val ry: Float, val rot: Float, val size: Float, val terms: Array<FloatArray>, val tone: Int)

    private fun nebulaList(): List<Nebula> {
        val one = arrayOf(floatArrayOf(2f, 0.1f, 0.6f), floatArrayOf(3f, 0.12f, 2.1f), floatArrayOf(5f, 0.07f, 4.0f), floatArrayOf(7f, 0.04f, 1.2f))
        val two = arrayOf(floatArrayOf(2f, 0.12f, 3.4f), floatArrayOf(3f, 0.1f, 0.4f), floatArrayOf(4f, 0.06f, 2.2f), floatArrayOf(6f, 0.04f, 5.0f))
        return listOf(
            Nebula(1290f, 320f, 600f, 210f, -0.26f, 1f, one, 0), Nebula(1312f, 318f, 600f, 210f, -0.26f, 0.72f, one, 1), Nebula(1338f, 312f, 600f, 210f, -0.26f, 0.44f, one, 2),
            Nebula(470f, 812f, 480f, 190f, 0.12f, 1f, two, 0), Nebula(452f, 820f, 480f, 190f, 0.12f, 0.64f, two, 1),
        )
    }

    /** The nebulae: cut sheets laid over each other, the far ones close to the ground color, each with its shadow and a soft rim of light. */
    private fun nebulae(canvas: Canvas) {
        val base = Look.wallBase
        val tones = if (Look.light) listOf(
            mix(Look.wall2, base, 0.4f), mix(mix(Look.wall2, Look.wall4, 0.6f), base, 0.64f), mix(mix(Look.wall3, Look.wall4, 0.5f), base, 0.8f),
        ) else listOf(
            mix(Look.wall2, base, 0.24f), mix(mix(Look.wall2, Look.wall4, 0.5f), base, 0.4f), mix(mix(Look.wall1, Look.wall4, 0.5f), base, 0.56f),
        )
        val sun = sunc
        val soft = Depth.soft(paint(), NEBULA_SOFT)
        for (n in nebulaList()) {
            val c = tones[n.tone]
            val shape = blob(n.x, n.y, n.rx * n.size, n.ry * n.size, n.rot, n.terms)
            Wallpaper.shadow(canvas, shape, 10f, 14f, 12f, Look.wallShadow * 0.5f)
            soft.shader = null
            soft.color = mix(c, sun, 0.72f)
            canvas.drawPath(shape, soft)
            val b = RectF()
            shape.computeBounds(b, true)
            soft.color = Color.BLACK
            soft.shader = LinearGradient(b.left, b.top, b.right, b.bottom, mix(c, sun, 0.9f), mix(c, base, 0.6f), Shader.TileMode.CLAMP)
            canvas.save()
            canvas.translate(2f, 3f)
            canvas.drawPath(shape, soft)
            canvas.restore()
        }
    }

    /** A small banded planet far away, with its shadow, its dark side and its edge of light. */
    private fun farPlanet(canvas: Canvas) {
        val base = Look.wallBase
        val f = far
        canvas.drawCircle(338f, 650f, 42f, blurred(alpha(Color.BLACK, (Look.wallShadow * 0.7f).coerceIn(0f, 1f)), 6f))
        val p = paint()
        p.shader = LinearGradient(288f, 598f, 372f, 682f, mix(f, base, 0.62f), mix(mix(f, deep, 0.6f), base, 0.62f), Shader.TileMode.CLAMP)
        canvas.drawCircle(330f, 640f, 42f, p)
        p.shader = null
        canvas.save()
        canvas.clipPath(Path().apply { addCircle(330f, 640f, 42f, Path.Direction.CW) })
        canvas.save()
        canvas.rotate(-20f, 330f, 640f)
        p.color = alpha(mix(mix(Look.wall1, Look.wall4, 0.5f), base, 0.6f), 0.75f)
        canvas.drawRect(270f, 618f, 390f, 627f, p)
        canvas.drawRect(270f, 641f, 390f, 656f, p)
        canvas.drawRect(270f, 667f, 390f, 672f, p)
        canvas.restore()
        p.color = alpha(deep, shade)
        canvas.drawPath(lune(330f, 640f, 42f, -11f, -11f, 44f), p)
        canvas.restore()
        canvas.drawPath(limb(330f, 640f, 41f), line(alpha(sunc, rimLight), 2f))
    }

    // ----- the pieces -----

    // Where a moon stands on its path: the path is an ellipse turned around the planet's middle.
    private val cos14 = cos(Math.toRadians(14.0).toFloat())
    private val sin14 = sin(Math.toRadians(14.0).toFloat())
    private val cos6 = cos(Math.toRadians(6.0).toFloat())
    private val sin6 = sin(Math.toRadians(6.0).toFloat())

    private fun pathX(angle: Float, rx: Float, ry: Float, c: Float, s: Float) = CX + c * rx * cos(angle) - s * ry * sin(angle)
    private fun pathY(angle: Float, rx: Float, ry: Float, c: Float, s: Float) = CY + s * rx * cos(angle) + c * ry * sin(angle)

    /** The angle of the large moon on its path: once around in 86 seconds, starting where the artboard starts. */
    private fun bigAngle(t: Float) = ((222f + 360f * t / 86f) * PI / 180.0).toFloat()

    /** The angle of the small moon: once around in 108 seconds. */
    private fun smallAngle(t: Float) = ((250f + 360f * t / 108f) * PI / 180.0).toFloat()

    override fun pieces(): List<Piece> {
        val out = ArrayList<Piece>()
        out.add(stars())

        // The large moon twice: one copy behind the planet, shown on the far half of its path, one in front of it on the near half.
        // They change places at the two ends of the path, where the moon stands clear of planet and rings.
        val bigX = pathX(bigAngle(0f), 760f, 273.6f, cos14, sin14)
        val bigY = pathY(bigAngle(0f), 760f, 273.6f, cos14, sin14)
        val bigAt = RectF(bigX - 36f, bigY - 36f, bigX + 52f, bigY + 56f)
        val bigMove = { t: Float, m: android.graphics.Matrix ->
            val a = bigAngle(t)
            m.setTranslate(pathX(a, 760f, 273.6f, cos14, sin14) - bigX, pathY(a, 760f, 273.6f, cos14, sin14) - bigY)
        }
        out.add(Sheet(bigAt, move = bigMove, shine = { t -> if (sin(bigAngle(t)) < 0f) 1f else 0f }) { bigMoon(it, bigX, bigY) })

        // The planet with both halves of its rings: one sheet that floats a few pixels up and down.
        out.add(Sheet(RectF(680f, 240f, 1920f, 1085f), move = { t, m -> m.setTranslate(0f, -Scene.swing(t, 34f, 5f)) }) { planet(it) })

        out.add(Sheet(bigAt, move = bigMove, shine = { t -> if (sin(bigAngle(t)) < 0f) 0f else 1f }) { bigMoon(it, bigX, bigY) })

        // The small moon on the wider path, always clear of planet and rings.
        val smallX = pathX(smallAngle(0f), 860f, 378.4f, cos6, sin6)
        val smallY = pathY(smallAngle(0f), 860f, 378.4f, cos6, sin6)
        out.add(
            Sheet(RectF(smallX - 22f, smallY - 22f, smallX + 34f, smallY + 38f), move = { t, m ->
                val a = smallAngle(t)
                m.setTranslate(pathX(a, 860f, 378.4f, cos6, sin6) - smallX, pathY(a, 860f, 378.4f, cos6, sin6) - smallY)
            }) { smallMoon(it, smallX, smallY) },
        )

        // The near moon, in front of everything, sways a few pixels on a slow path of its own.
        out.add(
            Sheet(RectF(-12f, 360f, 380f, 1090f), move = { t, m ->
                val way = (1 - cos(2 * PI.toFloat() * (t + 18f) / 71f)) / 2
                m.setTranslate(-4f + 9f * way, 6f - 12f * way)
            }) { nearMoon(it) },
        )
        return out
    }

    /**
     * The near moon: half out of the picture at the left, the largest disc of all, sharp and full,
     * turned mostly away from the light so it stands dark against the far plane with a lit rim.
     * It stands highest over what lies behind, so its shadow falls farthest.
     */
    private fun nearMoon(canvas: Canvas) {
        val x = -30f
        val y = 700f
        val r = 215f
        canvas.drawCircle(18f, 760f, r, blurred(alpha(Color.BLACK, (Look.wallShadow * 0.9f).coerceIn(0f, 1f)), 40f))
        val p = paint()
        p.shader = LinearGradient(
            x - r + 0.15f * 2 * r, y - r + 0.1f * 2 * r, x - r + 0.85f * 2 * r, y - r + 0.9f * 2 * r,
            if (Look.light) mix(Look.wall2, Look.wall3, 0.5f) else mix(Look.wall2, Look.wall3, 0.55f),
            if (Look.light) mix(Look.wall3, Color.BLACK, 0.8f) else mix(Look.wall3, Look.wallBase, 0.6f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(x, y, r, p)
        p.shader = null
        canvas.save()
        canvas.clipPath(Path().apply { addCircle(x, y, r, Path.Direction.CW) })
        p.color = alpha(deep, 0.18f)
        canvas.drawCircle(60f, 596f, 24f, p)
        canvas.drawCircle(120f, 706f, 16f, p)
        canvas.drawCircle(41f, 806f, 13f, p)
        canvas.drawCircle(150f, 636f, 7f, p)
        canvas.drawPath(lune(x, y, r, -0.4f * r, -0.36f * r, r), blurred(alpha(deep, if (Look.light) 0.4f else 0.6f), 12f))
        canvas.restore()
        canvas.drawPath(limb(x, y, 213f, 3.9f, 5.75f), line(alpha(sunc, rimLight), 3f))
    }

    /** The planet: rings behind, the banded disc with its shadow and dark side, rings in front. */
    private fun planet(canvas: Canvas) {
        val sun = sunc
        val dark = deep
        val rings = allRings()
        val ringTones = listOf(ringC, ringB, ringA, ringB)
        val ringRim = mix(sun, ringA, 0.7f)
        val ringFills = ringSizes.mapIndexed { i, (inner, outer) ->
            val tone = ringTones[i]
            ringPath(inner, outer) to LinearGradient(
                708f, 0f, 2072f, 0f, intArrayOf(mix(tone, sun, 0.7f), tone, mix(tone, dark, 0.62f)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP,
            )
        }
        val p = paint()
        fun ringSheets() {
            p.shader = null
            p.color = ringRim
            canvas.drawPath(rings, p)
            canvas.save()
            canvas.translate(1.5f, 2.2f)
            for ((path, gradient) in ringFills) {
                p.shader = gradient
                canvas.drawPath(path, p)
            }
            canvas.restore()
            p.shader = null
        }

        // The rings behind the planet, with the planet's shadow falling across them away from the light.
        canvas.save()
        canvas.rotate(TILT, CX, CY)
        Wallpaper.shadow(canvas, rings, 10f, 18f, 12f, Look.wallShadow * 0.6f)
        ringSheets()
        canvas.save()
        canvas.clipPath(rings)
        val strip = Path().apply {
            moveTo(CX + 314, CY + 25); lineTo(CX + 547, CY - 236); lineTo(CX - 81, CY - 286); lineTo(CX - 314, CY - 25); close()
        }
        canvas.drawPath(strip, blurred(alpha(Color.BLACK, cast), 6f))
        canvas.restore()
        canvas.restore()

        // The disc casts its shadow on the rings behind it.
        canvas.drawCircle(CX + 22f, CY + 28f, PR, blurred(alpha(Color.BLACK, (Look.wallShadow * 0.85f).coerceIn(0f, 1f)), 30f))

        canvas.save()
        canvas.clipPath(Path().apply { addCircle(CX, CY, PR, Path.Direction.CW) })
        val pA = mix(Look.wall1, sun, 0.7f)
        val pB = mix(Look.wall1, Look.wall2, 0.5f)
        val pC = Look.wall2
        val pD = mix(Look.wall2, Look.wall3, 0.5f)
        val pE = if (Look.light) mix(Look.wall3, Color.BLACK, 0.9f) else mix(Look.wall3, Look.wall2, 0.75f)
        val pF = mix(Look.wall4, Look.wall2, 0.55f)
        p.color = pD
        canvas.drawCircle(CX, CY, PR + 1, p)

        // The bands: stripes across the disc, bent as the equator is, every second one a sheet laid on top with its shadow and its edge of light.
        val seq = listOf(pD, pC, pB, pF, pC, pA, pB, pD, pC, pF, pE, pD)
        val cuts = floatArrayOf(-1.06f, -0.84f, -0.66f, -0.52f, -0.36f, -0.24f, -0.06f, 0.08f, 0.26f, 0.4f, 0.58f, 0.76f, 1.06f)
        val x = PR + 30
        val cb = cos(asin(E))
        fun cutY(z: Float) = CY + z * PR * cb
        fun cutBend(z: Float) = cutY(z) + 2 * E * PR * sqrt(max(0f, 1 - z * z))
        val edge = line(alpha(sun, rimLight), 2f)
        val bandShadow = blurred(alpha(Color.BLACK, (Look.wallShadow * 0.7f).coerceIn(0f, 1f)), 6f)
        canvas.save()
        canvas.rotate(TILT, CX, CY)
        seq.forEachIndexed { i, tone ->
            val a = cuts[i]
            val b = cuts[i + 1]
            val top = Path().apply {
                moveTo(CX - x, cutY(a))
                quadTo(CX, cutBend(a), CX + x, cutY(a))
            }
            val band = Path(top).apply {
                lineTo(CX + x, cutY(b))
                quadTo(CX, cutBend(b), CX - x, cutY(b))
                close()
            }
            val up = i % 2 == 1
            if (up) {
                canvas.save()
                canvas.translate(2f, 7f)
                canvas.drawPath(band, bandShadow)
                canvas.restore()
            }
            p.shader = LinearGradient(1065f, 0f, 1715f, 0f, intArrayOf(mix(tone, sun, 0.8f), tone, mix(tone, dark, 0.6f)), floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP)
            canvas.drawPath(band, p)
            p.shader = null
            if (up) canvas.drawPath(top, edge)
        }
        canvas.restore()

        // The near half of the rings throws its shadow on the disc.
        canvas.save()
        canvas.rotate(TILT, CX, CY)
        canvas.clipRect(590f, 620f, 2190f, 1080f)
        Wallpaper.shadow(canvas, rings, 4f, 22f, 12f, Look.wallShadow * 0.9f)
        canvas.restore()

        // The side away from the light, in two soft steps.
        canvas.drawPath(lune(CX, CY, PR, -0.45f * PR, -0.4f * PR, 1.12f * PR), blurred(alpha(dark, shade2), 30f))
        canvas.drawPath(lune(CX, CY, PR, -0.2f * PR, -0.18f * PR, 1.02f * PR), blurred(alpha(dark, shade), 12f))
        canvas.restore()
        canvas.drawPath(limb(CX, CY, PR - 1.5f), line(alpha(sun, rimLight), 3f))

        // The rings in front of the planet.
        canvas.save()
        canvas.rotate(TILT, CX, CY)
        canvas.clipRect(590f, 620f, 2190f, 1080f)
        ringSheets()
        canvas.restore()
    }

    /** The large moon with its shadow, a few craters, its dark side and its edge of light. */
    private fun bigMoon(canvas: Canvas, x: Float, y: Float) {
        val light = Look.light
        val sun = sunc
        canvas.drawCircle(x + 6f, y + 9f, 26f, blurred(alpha(Color.BLACK, (Look.wallShadow * 0.8f).coerceIn(0f, 1f)), 6f))
        val p = paint()
        p.shader = LinearGradient(
            x - 26f, y - 26f, x + 26f, y + 26f,
            if (light) mix(Look.wall2, Look.wall4, 0.7f) else mix(Look.wall4, sun, 0.5f),
            if (light) mix(Look.wall3, Look.wall2, 0.6f) else mix(Look.wall4, Look.wall2, 0.55f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(x, y, 26f, p)
        p.shader = null
        p.color = alpha(deep, 0.2f)
        canvas.drawCircle(x - 7f, y - 6f, 5f, p)
        canvas.drawCircle(x + 7.5f, y + 8f, 3.5f, p)
        canvas.drawCircle(x + 8.5f, y - 12f, 2.5f, p)
        canvas.save()
        canvas.clipPath(Path().apply { addCircle(x, y, 26f, Path.Direction.CW) })
        p.color = alpha(deep, shade)
        canvas.drawPath(lune(x, y, 26f, -7f, -7f, 27f), p)
        canvas.restore()
        canvas.drawPath(limb(x, y, 25f), line(alpha(sun, rimLight), 2f))
    }

    private fun smallMoon(canvas: Canvas, x: Float, y: Float) {
        val light = Look.light
        val sun = sunc
        canvas.drawCircle(x + 4f, y + 6f, 15f, blurred(alpha(Color.BLACK, (Look.wallShadow * 0.8f).coerceIn(0f, 1f)), 6f))
        val p = paint()
        p.shader = LinearGradient(
            x - 15f, y - 15f, x + 15f, y + 15f,
            if (light) mix(Look.wall3, Look.wall4, 0.5f) else mix(Look.wall1, sun, 0.6f),
            if (light) mix(Look.wall3, Color.BLACK, 0.85f) else mix(Look.wall2, Look.wall1, 0.5f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(x, y, 15f, p)
        p.shader = null
        canvas.save()
        canvas.clipPath(Path().apply { addCircle(x, y, 15f, Path.Direction.CW) })
        p.color = alpha(deep, shade)
        canvas.drawPath(lune(x, y, 15f, -4f, -4f, 15.5f), p)
        canvas.restore()
        canvas.drawPath(limb(x, y, 14.2f), line(alpha(sun, rimLight), 1.6f))
    }

    /**
     * Stars and sparkles: white points on the dark ground, small dark dots on the cream one. The
     * dice are asked in the artboard's order, so they stand where it has them; but only the first
     * 150 that are not hidden by the planet, the far planet or a nebula are kept, so this stays
     * cheap. They are the farthest plane, as soft as the nebulae, so each is drawn from a small
     * picture of itself, blurred once, and only faded per frame. They lie under the haze of the
     * ground and fade into the calm towards the shelf.
     */
    private fun stars(): Live {
        class Star(val x: Float, val y: Float, val r: Float, val light: Float, val seconds: Float, val ahead: Float)
        val twinkles = listOf(8f to 0f, 11f to 3f, 14f to 6f)
        val light = Look.light
        val color = if (light) ink else Color.WHITE
        val hidden = Region().apply {
            val screen = Region(0, 0, 1920, 1080)
            for (shape in nebulaShapes()) op(Region().apply { setPath(shape, screen) }, Region.Op.UNION)
        }
        // A star a little larger than a pixel, so it keeps its light under the softness of the far plane.
        val pictures = HashMap<Int, Pair<Bitmap, Float>>()
        fun picture(r: Float): Pair<Bitmap, Float> = pictures.getOrPut((r * 4).roundToInt()) {
            val rr = (r * 4).roundToInt() / 4f
            softPicture(Path().apply { addCircle(0f, 0f, rr, Path.Direction.CW) }, rr, color)
        }
        val veil = 1f - 0.2f
        val dice = Dice(17)
        val all = ArrayList<Star>()
        val starPictures = ArrayList<Pair<Bitmap, Float>>()
        for (i in 0 until 260) {
            val x = dice.next() * 1920f
            val y = dice.next() * 1080f
            val r = 1.5f + dice.next() * dice.next() * 2.4f
            val o = 0.3f + dice.next() * 0.55f
            val skip = dice.next()
            // The upper left stays calm for the clock.
            if (x < 700 && y < 360 && skip < 0.7f) continue
            if (all.size >= 150) continue
            if (hypot(x - CX, y - CY) < PR - 8 || hypot(x - 330f, y - 640f) < 46f) continue
            if (hidden.contains(x.toInt(), y.toInt())) continue
            val shown = minOf(1f, (if (light) o * 0.8f else o) * 1.25f) * veil * (1 - calmAt(y))
            if (shown < 0.03f) continue
            val (seconds, ahead) = twinkles[i % 3]
            all.add(Star(x, y, r, shown, seconds, ahead))
            starPictures.add(picture(r))
        }
        class Spark(val x: Float, val y: Float, val picture: Pair<Bitmap, Float>, val light: Float, val seconds: Float, val ahead: Float)
        val sparkLight = (if (light) 0.6f else 0.9f) * veil
        val sparks = ArrayList<Spark>()
        for (i in 0 until 11) {
            val x = floor(720 + dice.next() * 1180 + 0.5f)
            val y = floor(40 + dice.next() * 740 + 0.5f)
            val s = floor(6 + dice.next() * 7 + 0.5f)
            if (hidden.contains(x.toInt(), y.toInt())) continue
            val shape = Path().apply {
                moveTo(0f, -s)
                quadTo(0f, 0f, s, 0f)
                quadTo(0f, 0f, 0f, s)
                quadTo(0f, 0f, -s, 0f)
                quadTo(0f, 0f, 0f, -s)
                close()
            }
            val (seconds, ahead) = twinkles[i % 3]
            sparks.add(Spark(x, y, softPicture(shape, s, color), sparkLight * (1 - calmAt(y)), seconds, ahead))
        }
        val point = Paint(Paint.FILTER_BITMAP_FLAG)
        val turn = 2 * PI.toFloat()
        val to = RectF()
        return Live { canvas, t ->
            all.forEachIndexed { i, star ->
                point.alpha = (255 * star.light * (1f - 0.7f * (1 - cos(turn * (t + star.ahead) / star.seconds)) / 2)).toInt()
                val (bitmap, half) = starPictures[i]
                to.set(star.x - half, star.y - half, star.x + half, star.y + half)
                canvas.drawBitmap(bitmap, null, to, point)
            }
            for (spark in sparks) {
                point.alpha = (255 * spark.light * (1f - 0.7f * (1 - cos(turn * (t + spark.ahead) / spark.seconds)) / 2)).toInt()
                val (bitmap, half) = spark.picture
                to.set(spark.x - half, spark.y - half, spark.x + half, spark.y + half)
                canvas.drawBitmap(bitmap, null, to, point)
            }
        }
    }

    /**
     * A small picture of [shape], which lies around the point 0, 0 and reaches [reach] out, in
     * [color] and [STAR_SOFT] soft: drawn and blurred once, then only put down and faded. Drawn at
     * twice the design's size, so it stays fine on a large screen. Says how far it reaches out
     * with its blur, in the design's measure.
     */
    private fun softPicture(shape: Path, reach: Float, color: Int): Pair<Bitmap, Float> {
        val half = reach + Depth.room(STAR_SOFT) + 1f
        val scale = 2f
        val size = ceil(2 * half * scale).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        c.scale(scale, scale)
        c.translate(half, half)
        c.drawPath(shape, Depth.soft(Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }, STAR_SOFT))
        return bitmap to half
    }
}
