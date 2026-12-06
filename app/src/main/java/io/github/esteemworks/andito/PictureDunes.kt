package io.github.esteemworks.andito

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Dunes: six ridges of paper, one behind the other, under a sun or a moon that is a disc of
 * paper in front of three larger sheets. Nothing pulses. The ridges drift sideways, each by its
 * own measure and the near ones furthest, which is what lets the eye read their depth. Two veils
 * of mist pass between them, birds cross the sky by day, stars flicker at night.
 *
 * Paper with depth (06.12.2026, artboard MainPaper): the farther a ridge, the paler and, mildly,
 * the softer it is, the three far ones 2, 1.3 and 0.7 soft. The sun stands behind the farthest
 * ridge and is as soft as it, in a wider glow; in the morning it rises low on the left. A band of
 * air lies at the foot of each far ridge. Wind ripples run along the sand, fine and few far away,
 * wide and bold near. Cacti stand on four ridges and shrink with distance, each on its shadow,
 * and two big ones in the bottom corners frame it all. Under the shelf the sand darkens and calms.
 *
 * The first Dunes had a glow around the sun that grew and shrank; it looked badly animated
 * (17.11.2026). This one was drawn first in Claude Design (artboards Main, then MainPaper).
 */
object Dunes : Picture("dunes", "Dunes") {

    private class Light(val x: Float, val y: Float, val r: Float, val color: Int, val rim: Int)

    /** Where the light stands at this hour, how large it looks and its colors: low left, high, low right, the moon. */
    private fun light(): Light {
        val (x, y, r) = when (Look.phase) {
            Phase.MORNING -> Triple(760f, 404f, 92f)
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
    private val air get() = Depth.air
    private val skyAir get() = mix(Look.wall4, Look.wallBase, if (Look.light) 0.55f else 0.42f)
    private val horizon get() = mix(Look.wall1, Look.wallBase, if (Look.light) 0.6f else 0.5f)
    private val ink get() = mix(Look.wall3, Color.BLACK, if (Look.light) 0.42f else 0.30f)

    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    override fun ground(canvas: Canvas) {
        val sun = light()
        val p = paint()
        p.shader = LinearGradient(0f, 0f, 0f, 760f, intArrayOf(Look.wallBase, skyAir, horizon), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        // A wide glow around where the sun stands, bright close to it and long in running out.
        val glare = if (night) 0.30f else if (Look.light) 0.95f else 0.80f
        p.shader = RadialGradient(
            sun.x, sun.y, sun.r * (if (night) 7f else 10f),
            intArrayOf(alpha(sun.color, glare), alpha(sun.color, glare * 0.58f), alpha(sun.color, glare * 0.13f), alpha(sun.color, 0f)),
            floatArrayOf(0f, 0.08f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null

        // Three sheets behind the disc, each casting its shadow on the one behind it. Sheets and
        // disc are as soft as the farthest ridge in front of them: a sharp sun over a soft
        // distance jumps forward (06.12.2026).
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

    /** How soft each ridge is, from the farthest: only the three far ones, mildly. */
    private val softness = floatArrayOf(Depth.FAR, 1.3f, 0.7f, 0f, 0f, 0f)

    /** How strong the band of air at the foot of each ridge is: between the far ridges, none in front. */
    private val bands get() = if (Look.light) floatArrayOf(0f, 0.12f, 0.12f, 0.10f) else floatArrayOf(0f, 0.16f, 0.16f, 0.12f)

    /** The cacti on each ridge, where they stand and how large: smaller the farther, two big ones in the near corners. */
    private val cacti = mapOf(
        1 to listOf(1470f to 0.13f, 1506f to 0.1f),
        2 to listOf(980f to 0.2f, 430f to 0.16f),
        3 to listOf(1608f to 0.62f, 1672f to 0.44f, 1236f to 0.36f),
        5 to listOf(1840f to 1.9f, 70f to 1.3f),
    )

    /**
     * The wind ripples of each ridge: dashes that follow the crest a little below it. Spacing,
     * width and count grow with nearness; the far two have none. Thrown from one die in the
     * artboard's order, so the ripples are the artboard's.
     */
    private fun ripples(): List<Path> {
        val dice = Dice(5)
        return ridges.mapIndexed { i, ridge ->
            val path = Path()
            if (i >= 2) {
                val n = (2 + ridge.near * 3).roundToInt()
                val gap = 8 + ridge.near * 20
                for (k in 1..n) {
                    val off = gap * k * (1 + k * 0.25f)
                    var x = -140 + dice.next() * 120
                    while (x < 2060) {
                        val x1 = minOf(2060f, x + 90 + dice.next() * (140 + ridge.near * 220))
                        var xx = x
                        var first = true
                        while (xx <= x1) {
                            val px = xx.roundToInt().toFloat()
                            val py = ridge.height(xx) + off + 3 * sin(xx / 60 + k)
                            if (first) path.moveTo(px, py) else path.lineTo(px, py)
                            first = false
                            xx += 22
                        }
                        x = x1 + 60 + dice.next() * 200
                    }
                }
            }
            path
        }
    }

    override fun pieces(): List<Piece> {
        val sun = light()
        val out = ArrayList<Piece>()
        if (night) out.add(stars())
        val ripples = ripples()
        val bands = bands
        ridges.forEachIndexed { i, ridge ->
            if (i == 2) out.add(mist(700f, ridge.base - 40f, 83f, 300f, sun.color))
            if (i == 4) out.add(mist(1350f, ridge.base - 40f, 109f, -260f, sun.color))
            val (far, seconds) = drifts[i]
            // The sheet begins at the crest's shadow, or higher where a band of air or a cactus stands above it.
            var top = ridge.base - ridge.swing * 1.4f - 50f
            if ((bands.getOrNull(i) ?: 0f) > 0f) top = minOf(top, ridge.base - 70f)
            for ((at, size) in cacti[i].orEmpty()) top = minOf(top, ridge.height(at) + 4f + size * 6f - 120f * size - 4f)
            // Below the lowest crest of the next ridge nothing of this one is ever seen. The sheet
            // ends a good way below that, so its end stays hidden through glass too, and the
            // three soft ones are blurred in half the time (06.12.2026).
            val next = ridges.getOrNull(i + 1)
            val bottom = if (next == null) 1100f else minOf(1100f, next.base + next.swing * 1.35f + 160f)
            out.add(
                Sheet(RectF(-60f, top, 1980f, bottom), move = { t, m -> m.setTranslate(Scene.swing(t, seconds, far), 0f) }, soft = softness[i]) {
                    ridge(it, i, ridge, sun, ripples[i], bands.getOrNull(i) ?: 0f)
                },
            )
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

    private fun ridge(canvas: Canvas, index: Int, ridge: Ridge, sun: Light, ripple: Path, band: Float) {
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
        // A band of air at the foot of this ridge, over the one behind, so the two part.
        if (band > 0f) {
            val top = ridge.base - 70f
            val mist = mistColor(sun.color)
            canvas.drawRect(-320f, top, 2240f, top + 160f, paint().apply {
                shader = LinearGradient(0f, top, 0f, top + 160f, intArrayOf(alpha(mist, 0f), alpha(mist, band), alpha(mist, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            })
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
        val rimLight = if (Look.light) 0.55f else 0.30f
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            strokeCap = Paint.Cap.ROUND
            color = alpha(sun.color, rimLight)
        }
        canvas.drawPath(crestLine, rim)
        // Wind ripples: a dark line and a lit one just above it, fainter the farther.
        if (!ripple.isEmpty) {
            val shown = 0.45f + ridge.near * 0.55f
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.2f + ridge.near * 2.6f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            stroke.color = alpha(mix(body, Color.BLACK, 0.7f), 0.3f * shown)
            canvas.save()
            canvas.translate(0f, 1f + ridge.near * 2f)
            canvas.drawPath(ripple, stroke)
            canvas.restore()
            stroke.color = alpha(sun.color, rimLight * 0.6f * shown)
            canvas.drawPath(ripple, stroke)
        }
        val plants = Path()
        for ((at, size) in cacti[index].orEmpty()) {
            cactus(canvas, plants, at, ridge.height(at) + 4f + size * 6f, size, mix(ink, air, 0.3f + ridge.near * 0.7f))
        }
        // Below the shelf the sand darkens and calms down, on the ridge and on what stands on it.
        if (index >= 3) {
            canvas.save()
            canvas.clipPath(if (plants.isEmpty) shape else Path(shape).apply { op(plants, Path.Op.UNION) })
            calm(canvas)
            canvas.restore()
        }
    }

    /** Towards the bottom, where the shelf lies, the picture darkens a little and calms down. */
    private fun calm(canvas: Canvas) {
        val c = mix(mix(Look.wall3, Color.BLACK, if (Look.light) 0.86f else 0.62f), Color.BLACK, 0.8f)
        canvas.drawRect(-200f, 760f, 2120f, 1140f, paint().apply {
            shader = LinearGradient(0f, 780f, 0f, 1080f, intArrayOf(alpha(c, 0f), alpha(c, 0.34f), alpha(c, 0.62f)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        })
    }

    /** A cactus on its shadow at ([x], [y]), [size] times its own measure; its outline is added to [outline]. */
    private fun cactus(canvas: Canvas, outline: Path, x: Float, y: Float, size: Float, color: Int) {
        val shape = Path().apply {
            addRoundRect(-9f, -120f, 9f, 6f, 9f, 9f, Path.Direction.CW)
            moveTo(-9f, -52f); rLineTo(-22f, 0f); rQuadTo(-9f, 0f, -9f, -9f); rLineTo(0f, -30f)
            rQuadTo(7f, -8f, 14f, 0f); rLineTo(0f, 25f); rLineTo(17f, 0f); close()
            moveTo(9f, -34f); rLineTo(24f, 0f); rQuadTo(9f, 0f, 9f, -9f); rLineTo(0f, -42f)
            rQuadTo(-7f, -8f, -14f, 0f); rLineTo(0f, 37f); rLineTo(-19f, 0f); close()
        }
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(size, size)
        // Where it stands its shadow is darkest, so it stands rather than floats.
        canvas.drawOval(6f - 46f, 4f - 7f, 6f + 46f, 4f + 7f, paint().apply { this.color = alpha(Color.BLACK, (Look.wallShadow * 1.2f).coerceAtMost(1f)) })
        canvas.drawPath(shape, paint().apply { this.color = color })
        canvas.restore()
        shape.transform(Matrix().apply { setScale(size, size); postTranslate(x, y) })
        outline.op(shape, Path.Op.UNION)
    }

    private fun mistColor(lightColor: Int) = mix(lightColor, air, 0.40f)

    /** A veil of mist between two ridges. It comes up out of nothing in the first seconds, so that starting to move is no jump. */
    private fun mist(x: Float, y: Float, seconds: Float, far: Float, lightColor: Int): Sheet {
        val color = alpha(mistColor(lightColor), if (Look.light) 0.5f else 0.3f)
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
