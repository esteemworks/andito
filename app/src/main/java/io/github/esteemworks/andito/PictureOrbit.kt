package io.github.esteemworks.andito

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Orbit: a ringed planet of paper, banded and lit from the upper left, with two moons that
 * travel around it on long ellipses. Nebulae of cut paper, a small far planet and the hairlines of
 * the two paths stand still in the ground. The planet with its rings floats a few pixels up and
 * down. The large moon passes behind the planet and in front of it again, the small one stays
 * outside the rings. Stars and a few sparkles flicker.
 *
 * Drawn first in Claude Design (artboard Orbit). There the nebulae drift a little and the rings
 * tilt by a degree; here the nebulae stand still and the rings keep their middle tilt of 18
 * degrees. The artboard's 260 stars are about 150 here.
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

    /** The thin edge of light on the side of a disc that faces the light. */
    private fun limb(cx: Float, cy: Float, r: Float) = Path().apply {
        val from = 2.88f
        val to = 4.97f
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
        val base = Look.wallBase
        val p = paint()
        p.shader = LinearGradient(
            0f, 0f, 1920f, 1080f,
            intArrayOf(base, mix(Look.wall4, base, if (light) 0.26f else 0.12f), mix(Look.wall3, base, if (light) 0.22f else 0.3f)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null

        nebulae(canvas)

        // The paths of the two moons as hairlines.
        val hair = line(alpha(if (light) ink else mix(Look.wall1, Color.WHITE, 0.6f), if (light) 0.22f else 0.16f), 1.5f)
        for ((rx, ry, turn) in listOf(Triple(760f, 273.6f, 14f), Triple(860f, 378.4f, 6f))) {
            canvas.save()
            canvas.translate(CX, CY)
            canvas.rotate(turn)
            canvas.drawOval(-rx, -ry, rx, ry, hair)
            canvas.restore()
        }

        farPlanet(canvas)
    }

    /** The nebulae: cut sheets laid over each other, the far ones close to the ground color, each with its shadow and a soft rim of light. */
    private fun nebulae(canvas: Canvas) {
        val base = Look.wallBase
        val tones = if (Look.light) listOf(
            mix(Look.wall2, base, 0.4f), mix(mix(Look.wall2, Look.wall4, 0.6f), base, 0.64f), mix(mix(Look.wall3, Look.wall4, 0.5f), base, 0.8f),
        ) else listOf(
            mix(Look.wall2, base, 0.24f), mix(mix(Look.wall2, Look.wall4, 0.5f), base, 0.4f), mix(mix(Look.wall1, Look.wall4, 0.5f), base, 0.56f),
        )
        val one = arrayOf(floatArrayOf(2f, 0.1f, 0.6f), floatArrayOf(3f, 0.12f, 2.1f), floatArrayOf(5f, 0.07f, 4.0f), floatArrayOf(7f, 0.04f, 1.2f))
        val two = arrayOf(floatArrayOf(2f, 0.12f, 3.4f), floatArrayOf(3f, 0.1f, 0.4f), floatArrayOf(4f, 0.06f, 2.2f), floatArrayOf(6f, 0.04f, 5.0f))
        class Nebula(val x: Float, val y: Float, val rx: Float, val ry: Float, val rot: Float, val size: Float, val terms: Array<FloatArray>, val tone: Int)
        val all = listOf(
            Nebula(1290f, 320f, 600f, 210f, -0.26f, 1f, one, 0), Nebula(1312f, 318f, 600f, 210f, -0.26f, 0.72f, one, 1), Nebula(1338f, 312f, 600f, 210f, -0.26f, 0.44f, one, 2),
            Nebula(470f, 812f, 480f, 190f, 0.12f, 1f, two, 0), Nebula(452f, 820f, 480f, 190f, 0.12f, 0.64f, two, 1),
        )
        val sun = sunc
        val soft = blurred(0, 2.5f)
        for (n in all) {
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
        return out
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
     * 150 that are not hidden by the planet or the far planet are kept, so this stays cheap.
     */
    private fun stars(): Live {
        class Star(val x: Float, val y: Float, val r: Float, val light: Float, val seconds: Float, val ahead: Float)
        val twinkles = listOf(8f to 0f, 11f to 3f, 14f to 6f)
        val light = Look.light
        val dice = Dice(17)
        val all = ArrayList<Star>()
        for (i in 0 until 260) {
            val x = dice.next() * 1920f
            val y = dice.next() * 1080f
            val r = 0.8f + dice.next() * dice.next() * 2.2f
            val o = 0.3f + dice.next() * 0.55f
            val skip = dice.next()
            // The upper left stays calm for the clock.
            if (x < 700 && y < 360 && skip < 0.7f) continue
            if (all.size >= 150) continue
            if (hypot(x - CX, y - CY) < PR - 8 || hypot(x - 330f, y - 640f) < 46f) continue
            val (seconds, ahead) = twinkles[i % 3]
            all.add(Star(x, y, r, if (light) o * 0.75f else o, seconds, ahead))
        }
        class Spark(val shape: Path, val seconds: Float, val ahead: Float)
        val sparks = List(11) { i ->
            val x = floor(720 + dice.next() * 1180 + 0.5f)
            val y = floor(40 + dice.next() * 740 + 0.5f)
            val s = floor(6 + dice.next() * 7 + 0.5f)
            val shape = Path().apply {
                moveTo(x, y - s)
                quadTo(x, y, x + s, y)
                quadTo(x, y, x, y + s)
                quadTo(x, y, x - s, y)
                quadTo(x, y, x, y - s)
                close()
            }
            val (seconds, ahead) = twinkles[i % 3]
            Spark(shape, seconds, ahead)
        }
        val color = if (light) ink else Color.WHITE
        val sparkLight = if (light) 0.6f else 0.9f
        val point = Paint(Paint.ANTI_ALIAS_FLAG)
        val turn = 2 * PI.toFloat()
        return Live { canvas, t ->
            for (star in all) {
                point.color = alpha(color, star.light * (1f - 0.7f * (1 - cos(turn * (t + star.ahead) / star.seconds)) / 2))
                canvas.drawCircle(star.x, star.y, star.r, point)
            }
            for (spark in sparks) {
                point.color = alpha(color, sparkLight * (1f - 0.7f * (1 - cos(turn * (t + spark.ahead) / spark.seconds)) / 2))
                canvas.drawPath(spark.shape, point)
            }
        }
    }
}
