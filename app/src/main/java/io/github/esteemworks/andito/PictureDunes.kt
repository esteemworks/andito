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
import kotlin.math.sin

/**
 * Dunes: six ridges of paper, one behind the other, under a sun or a moon that is a disc of
 * paper in front of three larger sheets. Nothing pulses. The ridges drift sideways, each by its
 * own measure and the near ones furthest, which is what lets the eye read their depth. Two veils
 * of mist pass between them, birds cross the sky by day, stars flicker at night.
 *
 * The first Dunes had a glow around the sun that grew and shrank; it looked badly animated
 * (17.11.2026). This one was drawn first in Claude Design.
 */
object Dunes : Picture("dunes", "Dunes") {

    private class Light(val x: Float, val y: Float, val r: Float, val color: Int, val rim: Int)

    /** Where the light stands at this hour, how large it looks and its colors. */
    private fun light(): Light {
        val (x, y, r) = when (Look.phase) {
            Phase.MORNING -> Triple(1180f, 400f, 92f)
            Phase.DAY -> Triple(1420f, 170f, 64f)
            Phase.EVENING -> Triple(1560f, 380f, 104f)
            Phase.NIGHT -> Triple(1380f, 190f, 54f)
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

    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    override fun ground(canvas: Canvas) {
        val sun = light()
        val p = paint()
        p.shader = LinearGradient(0f, 0f, 0f, 760f, intArrayOf(Look.wallBase, skyAir, horizon), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        // A breath of light around where the sun stands, far weaker than the sheets in front of it.
        val glare = if (night) 0.16f else if (Look.light) 0.55f else 0.34f
        p.shader = RadialGradient(
            sun.x, sun.y, sun.r * (if (night) 5f else 7f),
            intArrayOf(alpha(sun.color, glare), alpha(sun.color, glare * 0.28f), alpha(sun.color, 0f)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null

        // Three sheets behind the disc, each casting its shadow on the one behind it.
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
        p.shader = RadialGradient(sun.x - sun.r * 0.25f, sun.y - sun.r * 0.25f, sun.r * 1.3f, sun.color, sun.rim, Shader.TileMode.CLAMP)
        canvas.drawCircle(sun.x, sun.y, sun.r, p)
    }

    /** One ridge: where its middle lies, how far it swings, how many waves, where they begin, how near it is. */
    private class Ridge(val base: Float, val swing: Float, val waves: Float, val shift: Float, val near: Float) {
        fun height(x: Float): Float {
            val t = x / 1920f
            return base + swing * sin(t * waves * 2 * PI.toFloat() + shift) + swing * 0.35f * sin(t * waves * 5.3f * PI.toFloat() + shift * 2f)
        }
    }

    private val ridges = listOf(
        Ridge(425f, 24f, 1.7f, 5.2f, 0.0f), Ridge(468f, 36f, 1.1f, 0.6f, 0.12f), Ridge(532f, 52f, 0.8f, 2.4f, 0.3f),
        Ridge(618f, 70f, 1.3f, 4.1f, 0.5f), Ridge(735f, 90f, 0.9f, 1.3f, 0.75f), Ridge(884f, 110f, 1.2f, 3.3f, 1.0f),
    )

    /** How far each ridge drifts to either side, and in how many seconds: far ones little and slowly, near ones more. */
    private val drifts = listOf(5f to 96f, -9f to 84f, 14f to 72f, -20f to 62f, 28f to 54f, -38f to 46f)

    override fun pieces(): List<Piece> {
        val sun = light()
        val out = ArrayList<Piece>()
        if (night) out.add(stars())
        ridges.forEachIndexed { i, ridge ->
            if (i == 2) out.add(mist(700f, ridge.base - 40f, 83f, 300f, sun.color))
            if (i == 4) out.add(mist(1350f, ridge.base - 40f, 109f, -260f, sun.color))
            val (far, seconds) = drifts[i]
            val top = ridge.base - ridge.swing * 1.4f
            out.add(Sheet(RectF(-60f, top - 50f, 1980f, 1100f), move = { t, m -> m.setTranslate(Scene.swing(t, seconds, far), 0f) }) { ridge(it, i, ridge, sun) })
        }
        // The birds come last: they fly in front of every sheet. As the first piece they flew
        // behind the hills wherever their way dipped below a crest (17.11.2026).
        if (!night) out.add(
            flock(
                listOf(
                    Bird(820f, 372f, 18f, 0.92f, 5.3f), Bird(884f, 340f, 14f, 0.78f, 4.1f), Bird(912f, 392f, 16f, 1.06f, 6.2f),
                    Bird(966f, 358f, 12f, 0.92f, 4.1f), Bird(774f, 410f, 12f, 0.78f, 5.3f), Bird(700f, 362f, 11f, 1.06f, 6.2f),
                ),
                alpha(ink, 0.75f), seconds = 110f, ahead = 50f, fromX = 1300f, fromY = -30f, toX = 100f, toY = -470f,
            ),
        )

        return out
    }

    private fun ridge(canvas: Canvas, index: Int, ridge: Ridge, sun: Light) {
        val crestLine = Path()
        var x = -140f
        while (x <= 2060f) {
            if (crestLine.isEmpty) crestLine.moveTo(x, ridge.height(x)) else crestLine.lineTo(x, ridge.height(x))
            x += 12f
        }
        val shape = Path(crestLine).apply {
            lineTo(2060f, 1140f)
            lineTo(-140f, 1140f)
            close()
        }
        // The shadow lies above the crest, on the ridge behind: that is what parts the sheets.
        Wallpaper.shadow(canvas, shape, 0f, -14f, 12f, Look.wallShadow * 0.62f)
        val body = mix(mix(Look.wall3, Color.BLACK, if (Look.light) 0.86f else 0.62f), air, 0.25f + ridge.near * 0.75f)
        val crest = mix(mix(Look.wall2, sun.color, 0.7f), air, 0.2f + ridge.near * 0.6f)
        val p = paint()
        p.shader = LinearGradient(
            0f, ridge.base - ridge.swing * 1.4f, 0f, ridge.base + 300f,
            intArrayOf(crest, mix(crest, body, 0.45f), body, mix(body, Color.BLACK, 0.74f)), floatArrayOf(0f, 0.22f, 0.58f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawPath(shape, p)
        // The side turned to the light is brighter.
        p.shader = RadialGradient(sun.x, ridge.base, 900f, alpha(sun.color, if (night) 0.10f else 0.22f), alpha(sun.color, 0f), Shader.TileMode.CLAMP)
        canvas.drawPath(shape, p)
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            strokeCap = Paint.Cap.ROUND
            color = alpha(sun.color, if (Look.light) 0.55f else 0.30f)
        }
        canvas.drawPath(crestLine, rim)
        if (index == 3) for ((at, size) in listOf(1608f to 0.62f, 1672f to 0.44f, 1236f to 0.36f)) cactus(canvas, at, ridge.height(at) + 4f, size)
    }

    private fun cactus(canvas: Canvas, x: Float, y: Float, size: Float) {
        val p = paint().apply { color = ink }
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(size, size)
        canvas.drawRoundRect(-9f, -120f, 9f, 6f, 9f, 9f, p)
        canvas.drawPath(Path().apply {
            moveTo(-9f, -52f); rLineTo(-22f, 0f); rQuadTo(-9f, 0f, -9f, -9f); rLineTo(0f, -30f)
            rQuadTo(7f, -8f, 14f, 0f); rLineTo(0f, 25f); rLineTo(17f, 0f); close()
        }, p)
        canvas.drawPath(Path().apply {
            moveTo(9f, -34f); rLineTo(24f, 0f); rQuadTo(9f, 0f, 9f, -9f); rLineTo(0f, -42f)
            rQuadTo(-7f, -8f, -14f, 0f); rLineTo(0f, 37f); rLineTo(-19f, 0f); close()
        }, p)
        canvas.restore()
    }

    /** A veil of mist between two ridges. It comes up out of nothing in the first seconds, so that starting to move is no jump. */
    private fun mist(x: Float, y: Float, seconds: Float, far: Float, lightColor: Int): Sheet {
        val color = alpha(mix(lightColor, mix(Look.wall4, Look.wallBase, 0.5f), 0.40f), if (Look.light) 0.5f else 0.3f)
        return Sheet(
            RectF(x - 800f, y - 220f, x + 800f, y + 220f),
            move = { t, m -> m.setTranslate(Scene.breath(t, seconds, far), 0f) },
            shine = { t -> (t / 6f).coerceAtMost(1f) },
        ) { canvas ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = color
            p.maskFilter = BlurMaskFilter(46f, BlurMaskFilter.Blur.NORMAL)
            canvas.drawOval(x - 640f, y - 64f, x + 640f, y + 64f, p)
        }
    }

    private fun stars(): Live {
        class Star(val x: Float, val y: Float, val r: Float, val light: Float, val seconds: Float, val start: Float)
        val dice = Dice(11)
        val all = List(110) { Star(420f + dice.next() * 1500f, dice.next() * 410f, 0.9f + dice.next() * 1.5f, 0.25f + dice.next() * 0.55f, 3f + dice.next() * 6f, dice.next() * 6.28f) }
        val point = Paint(Paint.ANTI_ALIAS_FLAG)
        return Live { canvas, t ->
            for (star in all) {
                point.color = alpha(Color.WHITE, star.light * (0.62f + 0.38f * sin(2 * PI.toFloat() * t / star.seconds + star.start)))
                canvas.drawCircle(star.x, star.y, star.r, point)
            }
        }
    }
}
