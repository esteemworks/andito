package io.github.esteemworks.andito

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Contour: a relief model of two hills, cut from paper one level at a time, each level a sheet
 * that casts its shadow to the lower right and catches light on its upper left edge. The ground
 * with its contour hairlines, a wide soft light, the pale terrace, the foot and the two lowest
 * levels above it stand still. The upper five levels shift together in one direction and back, the
 * higher a level lies the further, so the model seems to tilt a little under the eye.
 *
 * Paper with depth (06.12.2026, artboard ContourPaper): seen from above, the low levels lie
 * farthest. The depth comes first from the relief itself: each level stands higher over the one
 * below, so it throws a longer and softer shadow and shows a thicker cut edge, and the low levels
 * lie under a breath of the ground's air. Blur stays subtle: the hairlines and the two lowest
 * levels 1.6, sharper level by level up to the tops. The light on the ground is wider and falls
 * off fast, and under the shelf the ground settles over the feet of the relief.
 *
 * Drawn first in Claude Design (artboard Contour). There seven levels shift and the light wanders
 * across the ground; here five shift and the light stands where the artboard begins with it.
 */
object Contour : Picture("contour", "Contour") {

    private val night get() = Look.phase == Phase.NIGHT
    private val warm get() = mix(Look.wall1, Look.wall4, 0.6f)

    /** The color of the light, as the other pictures have it for sun and moon. It falls from the upper left. */
    private val sunc get() = when (Look.phase) {
        Phase.NIGHT -> 0xFFE9ECFF.toInt()
        Phase.DAY -> mix(Color.WHITE, 0xFFFFE2A0.toInt(), 0.55f)
        Phase.MORNING -> mix(Color.WHITE, 0xFFFFC27A.toInt(), 0.40f)
        Phase.EVENING -> mix(Color.WHITE, warm, 0.42f)
    }

    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    // ----- the model -----

    /** One hill: its top, its size and turn, its height, and the sine terms that bend its outlines (how often, how much, where, how it turns with distance). */
    private class Hill(val x: Float, val y: Float, val rx: Float, val ry: Float, rot: Float, val height: Float, val terms: Array<FloatArray>) {
        val c = cos(rot)
        val s = sin(rot)
    }

    private val hills = listOf(
        Hill(1350f, 430f, 320f, 205f, -0.12f, 1f, arrayOf(floatArrayOf(2f, 0.08f, 0.4f, 0.5f), floatArrayOf(3f, 0.06f, 1.9f, -0.6f), floatArrayOf(5f, 0.03f, 3.3f, 0.8f))),
        Hill(930f, 670f, 190f, 138f, 0.35f, 0.85f, arrayOf(floatArrayOf(2f, 0.07f, 2.2f, 0.4f), floatArrayOf(3f, 0.06f, 0.3f, 0.7f), floatArrayOf(4f, 0.03f, 4.1f, -0.5f))),
    )

    private fun bump(h: Hill, x: Float, y: Float): Float {
        val dx = x - h.x
        val dy = y - h.y
        val u = (dx * h.c + dy * h.s) / h.rx
        val v = (dy * h.c - dx * h.s) / h.ry
        val rho = sqrt(u * u + v * v)
        if (rho > 3.4f) return 0f
        val phi = atan2(v, u)
        var k = 1f
        for (t in h.terms) k += t[1] * sin(t[0] * phi + t[2] + t[3] * rho)
        val q = rho / k
        return h.height * exp(-q * q)
    }

    private fun field(x: Float, y: Float) = bump(hills[0], x, y) + bump(hills[1], x, y)

    /** One outline of the model at a height: where each ray from a middle leaves the land that lies above that height. */
    private fun ring(cx: Float, cy: Float, level: Float, inward: Boolean, n: Int): List<PointF> = List(n) { i ->
        val a = i / n.toFloat() * 2 * PI.toFloat()
        val ux = cos(a)
        val uy = sin(a)
        var lo: Float
        var hi: Float
        if (inward) {
            var r = 1300f
            while (r > 0 && field(cx + r * ux, cy + r * uy) < level) r -= 8
            lo = max(0f, r)
            hi = r + 8
        } else {
            var r = 0f
            while (r < 1300 && field(cx + r * ux, cy + r * uy) >= level) r += 6
            hi = r
            lo = max(0f, r - 6)
        }
        repeat(9) {
            val m = (lo + hi) / 2
            if (field(cx + m * ux, cy + m * uy) >= level) lo = m else hi = m
        }
        PointF(cx + lo * ux, cy + lo * uy)
    }

    private fun smooth(p: List<PointF>, into: Path) {
        val n = p.size
        into.moveTo(p[0].x, p[0].y)
        for (i in 0 until n) {
            val a = p[(i + n - 1) % n]
            val b = p[i]
            val c = p[(i + 1) % n]
            val e = p[(i + 2) % n]
            into.cubicTo(b.x + (c.x - a.x) / 6, b.y + (c.y - a.y) / 6, c.x - (e.x - b.x) / 6, c.y - (e.y - b.y) / 6, c.x, c.y)
        }
        into.close()
    }

    /** The lowest point of the ridge between the two tops, and its height: below it one outline runs around both hills, above it each hill has its own. */
    private val saddle: Triple<Float, Float, Float> by lazy {
        var sx = hills[0].x
        var sy = hills[0].y
        var low = 9f
        for (i in 0..200) {
            val x = hills[0].x + (hills[1].x - hills[0].x) * i / 200f
            val y = hills[0].y + (hills[1].y - hills[0].y) * i / 200f
            val h = field(x, y)
            if (h < low) {
                low = h
                sx = x
                sy = y
            }
        }
        Triple(sx, sy, low)
    }

    private fun outline(height: Float): Path {
        val (sx, sy, low) = saddle
        var level = height
        // Keep clear of the height of the ridge itself, where an outline would pinch to a point.
        if (level > low - 0.07f && level < low + 0.06f) level = low - 0.07f
        val path = Path()
        if (level < low) smooth(ring(sx, sy, level, true, 150), path)
        else for (h in hills) if (field(h.x, h.y) > level + 0.02f) smooth(ring(h.x, h.y, level, false, 90), path)
        return path
    }

    /**
     * The nine levels from the lowest up, as the distance from a top at which each is cut. The
     * lowest is a wide pale terrace close to the ground color. Working them out takes a moment, and
     * they do not change with the hour, so they are worked out once.
     */
    private val rho = floatArrayOf(1.76f, 1.5f, 1.31f, 1.12f, 0.93f, 0.74f, 0.55f, 0.36f, 0.17f)
    private val levels: List<Path> by lazy { rho.map { outline(exp(-it * it)) } }

    /** The levels from this one up are sheets that shift; those below stand still in the ground. */
    private const val FIRST_MOVING = 4

    /** Hairlines on the ground: the next lower heights of the same model, and a shallow dip at the left, each with its strength. */
    private val hairlines: List<Pair<Path, Float>> by lazy {
        val out = ArrayList<Pair<Path, Float>>()
        floatArrayOf(2.02f, 2.3f, 2.62f).forEachIndexed { i, r -> out.add(outline(exp(-r * r)) to floatArrayOf(0.3f, 0.22f, 0.15f)[i]) }
        floatArrayOf(0.34f, 0.66f, 1f).forEachIndexed { i, s ->
            val pts = List(48) { j ->
                val a = j / 48f * 2 * PI.toFloat()
                val k = 1 + 0.1f * sin(2 * a + 1.1f) + 0.07f * sin(3 * a + 4.2f + s)
                PointF(236 + 200 * s * k * cos(a), 572 + 128 * s * k * sin(a))
            }
            val path = Path()
            smooth(pts, path)
            out.add(path to floatArrayOf(0.26f, 0.2f, 0.14f)[i])
        }
        out
    }

    // ----- colors -----

    private val foot get() = if (Look.light) mix(Look.wall3, Color.BLACK, 0.86f) else mix(Look.wall3, Look.wall2, 0.8f)

    /** Colors by height: deep at the foot, the middle tone halfway, light and warm at the top. */
    private fun tone(t: Float): Int {
        val f = foot
        val at = floatArrayOf(0f, 0.34f, 0.6f, 0.84f, 1f)
        val colors = intArrayOf(f, mix(Look.wall2, f, 0.55f), Look.wall2, mix(warm, Look.wall1, 0.5f), mix(sunc, warm, 0.62f))
        var i = 0
        while (i < at.size - 2 && t > at[i + 1]) i++
        return mix(colors[i + 1], colors[i], ((t - at[i]) / (at[i + 1] - at[i])).coerceIn(0f, 1f))
    }

    private fun levelColor(i: Int) = if (i > 0) tone((i - 1) / (rho.size - 2).toFloat()) else mix(foot, Look.wallBase, if (Look.light) 0.3f else 0.45f)

    // ----- drawing -----

    /** The ground sheet's own gradient, corner to corner, light where the light comes from. */
    private fun groundShader(): Shader {
        val light = Look.light
        val base = Look.wallBase
        return LinearGradient(
            0f, 0f, 1920f, 1080f,
            intArrayOf(mix(base, sunc, if (light) 0.9f else 0.97f), base, mix(if (light) Look.wall4 else Look.wall3, base, if (light) 0.34f else 0.3f)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
    }

    /**
     * The wide soft light on the ground sheet, an ellipse wider than high, bright in its middle and
     * falling off fast. In the artboard it wanders; here it stays where it begins.
     */
    private fun glowShader(): Shader {
        val glow = if (Look.light) 0.75f else if (night) 0.1f else 0.16f
        val sun = sunc
        return RadialGradient(
            430f, 720f, 1000f,
            intArrayOf(alpha(sun, glow * 1.27f), alpha(sun, glow * 0.73f), alpha(sun, glow * 0.16f), alpha(sun, 0f)),
            floatArrayOf(0f, 0.08f, 0.4f, 1f), Shader.TileMode.CLAMP,
        ).apply { setLocalMatrix(Matrix().apply { setScale(1f, 650f / 1000f, 430f, 720f) }) }
    }

    /** How high each level stands over the one below it: 0.45 at the foot to 1.6 at the top. */
    private fun height(i: Int) = 0.45f + 1.15f * i / (rho.size - 1)

    /**
     * How soft each level is as a whole: seen from above the low ones lie farthest (artboard
     * ContourPaper). The artboard softens the fifth level by 0.35 too, less than a pixel can show.
     */
    private val softness = floatArrayOf(1.6f, 1.6f, 1.1f, 0.7f, 0f, 0f, 0f, 0f, 0f)

    /** The breath of the ground's air laid over everything below each level, so the low levels sit deeper. */
    private val haze = floatArrayOf(0f, 0.07f, 0.06f, 0.05f, 0.03f, 0f, 0f, 0f, 0f)

    private fun haze(canvas: Canvas, i: Int) {
        if (haze[i] <= 0f) return
        val p = paint()
        p.shader = groundShader()
        p.alpha = (haze[i] * 255).toInt()
        canvas.drawRect(-40f, -40f, 1960f, 1120f, p)
    }

    /**
     * Under the shelf the ground settles over the feet of the relief: its gradient and its light laid
     * over all from y 790 down, fading in. With [paint] set to draw only where something lies, it
     * calms a sheet as it would be calmed under a calm laid over the whole picture.
     */
    private fun calm(canvas: Canvas, paint: Paint = paint()) {
        val fade = LinearGradient(0f, 790f, 0f, 1120f, intArrayOf(0x00FFFFFF, alpha(Color.WHITE, 0.7f), alpha(Color.WHITE, 0.85f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        for (shader in listOf(groundShader(), glowShader())) {
            paint.shader = ComposeShader(shader, fade, PorterDuff.Mode.DST_IN)
            canvas.drawRect(-40f, 790f, 1960f, 1120f, paint)
        }
    }

    override fun ground(canvas: Canvas) {
        val light = Look.light
        val p = paint()
        p.shader = groundShader()
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = glowShader()
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null

        // The hairlines lie on the ground as far down as the lowest level, as soft as it.
        val hair = Depth.soft(Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }, 1.6f)
        val lineColor = if (light) mix(Look.wall3, Color.BLACK, 0.42f) else mix(Look.wall1, Look.wallBase, 0.6f)
        for ((path, strength) in hairlines) {
            hair.color = alpha(lineColor, strength)
            canvas.drawPath(path, hair)
        }

        for (i in 0 until FIRST_MOVING) {
            haze(canvas, i)
            level(canvas, levels[i], levelColor(i), i)
        }
        // The air before the first level that moves stands still with what it lies on.
        haze(canvas, FIRST_MOVING)
        calm(canvas)
    }

    override fun pieces(): List<Piece> = (FIRST_MOVING until levels.size).map { i ->
        val path = levels[i]
        val b = RectF()
        path.computeBounds(b, true)
        // How far this level shifts: the artboard's measure, more the higher it lies, all in one direction.
        val dx = -1.6f * (i - 1)
        val dy = -1.2f * (i - 1)
        val color = levelColor(i)
        // Room for the wide shadow: up to 22 and 32 to the lower right on the top level, and its blur runs out about 40 to every side.
        val at = RectF(b.left - 20f, b.top - 16f, b.right + 62f, b.bottom + 72f)
        Sheet(at, move = { t, m -> m.setTranslate(Scene.swing(t, 40f, dx), Scene.swing(t, 40f, dy)) }, soft = softness[i]) {
            if (at.bottom > 790f) {
                // A level that reaches down under the shelf is calmed only where it lies, its
                // shadow included, in a layer of its own.
                it.saveLayer(at, null)
                level(it, path, color, i)
                calm(it, paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) })
                it.restore()
            } else {
                level(it, path, color, i)
            }
        }
    }

    /**
     * One level: a wide soft shadow and a close sharp one to the lower right, a rim of light, and
     * the sheet with its gradient set a little below it. The higher it stands ([height]), the
     * longer and softer its shadows and the thicker its cut edge. The still ones are made soft
     * here, shape by shape; those that move are soft as a whole sheet.
     */
    private fun level(canvas: Canvas, path: Path, color: Int, i: Int) {
        val light = Look.light
        val sun = sunc
        val k = height(i)
        val wide = if (k < 0.7f) 8f else if (k < 1f) 12f else if (k < 1.3f) 16f else 22f
        val close = if (k < 0.8f) 2.2f else if (k < 1.25f) 4f else 6f
        Wallpaper.shadow(canvas, path, 14f * k, 20f * k, wide, Look.wallShadow * (if (light) 1.3f else 0.95f))
        Wallpaper.shadow(canvas, path, 4f * k, 6f * k, close, Look.wallShadow * (if (light) 1.7f else 1.15f))
        val p = paint()
        if (i < FIRST_MOVING) Depth.soft(p, softness[i])
        p.color = mix(color, sun, 0.4f)
        canvas.drawPath(path, p)
        val b = RectF()
        path.computeBounds(b, true)
        p.shader = LinearGradient(b.left, b.top, b.right, b.bottom, intArrayOf(mix(color, sun, 0.8f), color, mix(color, Color.BLACK, 0.84f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.save()
        canvas.translate(0.9f + 1.2f * k, 1.2f + 1.7f * k)
        canvas.drawPath(path, p)
        canvas.restore()
    }
}
