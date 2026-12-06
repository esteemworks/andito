package io.github.esteemworks.andito

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Tide: a sea of cut paper under a sun or a moon that is half sunk behind the horizon, a disc of
 * paper in front of three larger sheets, with long flat clouds across it. On the left a headland
 * with a lighthouse, on the right a small island, and towards the viewer seven rows of waves,
 * each one larger, with a pale rim along its crest and stripes of light lying on it.
 *
 * Paper with depth (06.12.2026, artboard TidePaper): depth comes mostly from the air and from the
 * waves growing towards the viewer. The blur is mild: the light, the far land and the clouds 2,
 * the near headland with its lighthouse 1.2, the two far rows of waves, their stripes of light
 * and a second, small sail far out near the horizon 0.6; the boat, a buoy and the near rows stay
 * sharp. A band of air lies along the horizon in front of the far land, another over the far
 * rows. The light rises low on the left in the morning and sets low on the right, in a wider
 * glow. A red buoy rides on the fifth row, nearer and larger than the boat, on its own shadow.
 * Under the shelf the deep tone of the sea settles over the near rows.
 *
 * What moves: six rows of waves slide sideways and rise and fall a little, each by its own
 * measure and the near ones most; a sailing boat between the second and third row heaves and
 * rocks, the buoy rides its row and rocks too; gulls cross the sky by day; at night stars
 * flicker and the lighthouse lamp breathes. The sky, the light, the clouds, the land, the far
 * sail and the farthest row of waves stand still. In the design the clouds slid too and every
 * row was two sheets; one sheet per row, with the pale rim and the body together, is what the
 * TV can afford.
 */
object Tide : Picture("tide", "Tide") {

    /** The line where sea and sky meet. */
    private const val HY = 470f

    private class Light(val x: Float, val y: Float, val r: Float, val color: Int, val rim: Int)

    private fun light(): Light {
        val (x, y, r) = when (Look.phase) {
            Phase.MORNING -> Triple(820f, 474f, 136f)
            Phase.DAY -> Triple(1340f, 436f, 112f)
            Phase.EVENING -> Triple(1420f, 480f, 150f)
            Phase.NIGHT -> Triple(1230f, 440f, 104f)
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
    private val sail get() = if (Look.light) mix(Color.WHITE, Look.wall1, 0.6f) else mix(Look.wall1, light().color, 0.6f)

    // The sea runs from the tone of the air at the horizon through the middle tone to the deep one at the viewer's feet.
    private val deep get() = mix(Look.wall3, Color.BLACK, if (Look.light) 0.86f else 0.62f)
    private val middle get() = mix(Look.wall2, deep, if (Look.light) 0.6f else 0.45f)
    private val far get() = mix(mix(Look.wall1, Look.wall2, 0.5f), air, if (Look.light) 0.45f else 0.35f)
    private fun tone(n: Float) = if (n < 0.5f) mix(middle, far, n * 2) else mix(deep, middle, (n - 0.5f) * 2)

    /** A stripe of light on the water. */
    private fun glint(body: Int, sun: Light) = mix(sun.color, body, if (Look.light) 0.86f else 0.72f)

    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    private fun line(width: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }

    // ----- the rows of waves -----

    /** One row of waves: its trough line, the width and the height of one crest. Rows grow towards the viewer. */
    private val rowDefs = listOf(
        Triple(496f, 62f, 13f), Triple(524f, 86f, 19f), Triple(560f, 118f, 27f), Triple(606f, 158f, 37f),
        Triple(664f, 208f, 49f), Triple(736f, 268f, 63f), Triple(826f, 340f, 80f),
    )

    /** How far each row slides to either side and in how many seconds; the outline reaches that far beyond the edges. */
    private val slides = listOf(6f to 58f, -9f to 51f, 13f to 46f, -18f to 41f, 25f to 36f, -33f to 32f, 44f to 28f)

    /** How far each row rises and falls and in how many seconds. */
    private val heaves = listOf(1.5f to 13f, 2f to 11f, 3f to 12.5f, 4f to 10f, 5f to 11.5f, 7f to 9f, 9f to 10.5f)

    /** How soft each row is: the two far ones mildly, the near ones sharp. */
    private val softness = floatArrayOf(0.6f, 0.6f, 0f, 0f, 0f, 0f, 0f)

    /** The stripes of light on each row: where they lie, how wide they are against the light and how far beside it. */
    private val glintDefs = listOf(
        listOf(floatArrayOf(503f, 0.66f, 0.1f)),
        listOf(floatArrayOf(531f, 0.56f, -0.12f), floatArrayOf(541f, 0.34f, 0.16f)),
        listOf(floatArrayOf(568f, 0.5f, 0.1f), floatArrayOf(580f, 0.3f, -0.2f), floatArrayOf(591f, 0.16f, 0.3f)),
        listOf(floatArrayOf(616f, 0.42f, -0.08f), floatArrayOf(631f, 0.25f, 0.22f), floatArrayOf(645f, 0.13f, -0.3f)),
        listOf(floatArrayOf(678f, 0.32f, 0.12f), floatArrayOf(697f, 0.19f, -0.25f), floatArrayOf(714f, 0.09f, 0.2f)),
        listOf(floatArrayOf(752f, 0.2f, -0.1f), floatArrayOf(776f, 0.1f, 0.2f)),
        emptyList(),
    )

    private class Row(val k: Int, val y: Float, val crest: Float, val highest: Float, val top: Path, val shape: Path)

    /**
     * All seven rows. They share one run of numbers, in the order the design draws them, so the
     * crests come out as designed; that is why they are always cut together.
     */
    private fun rows(): List<Row> {
        val dice = Dice(23)
        return rowDefs.mapIndexed { k, (y, wide, high) ->
            val beyond = abs(slides[k].first)
            var x = -150f - beyond - dice.next() * wide
            val x0 = x
            val top = Path().apply { moveTo(x0, y) }
            var highest = 0f
            while (x < 2070f + beyond) {
                val ww = wide * (0.88f + dice.next() * 0.24f)
                val hh = high * (0.8f + dice.next() * 0.36f)
                highest = max(highest, hh)
                val xx = x
                fun px(a: Float) = xx + ww * a
                fun py(b: Float) = y - hh * b
                // The back of the wave swells up, tips over into a small curl and falls back into the trough.
                top.cubicTo(px(0.22f), py(0f), px(0.38f), py(1f), px(0.62f), py(1f))
                top.cubicTo(px(0.74f), py(1f), px(0.82f), py(0.84f), px(0.84f), py(0.62f))
                top.cubicTo(px(0.77f), py(0.6f), px(0.7f), py(0.38f), px(0.8f), py(0.18f))
                top.cubicTo(px(0.86f), py(0.06f), px(0.94f), py(0f), px(1f), py(0f))
                x += ww
            }
            val shape = Path(top).apply {
                lineTo(x, 1170f)
                lineTo(x0, 1170f)
                close()
            }
            Row(k, y, high, highest, top, shape)
        }
    }

    /** A lens of paper: pointed at both ends, [thick] at its middle. */
    private fun lens(x: Float, y: Float, half: Float, thick: Float) = Path().apply {
        moveTo(x - half, y)
        quadTo(x, y - thick, x + half, y)
        quadTo(x, y + thick, x - half, y)
        close()
    }

    /** One row: its shadow on the row behind, the pale rim, the body a little lower, the line of light and its stripes of light. */
    private fun row(canvas: Canvas, row: Row, sun: Light) {
        val near = row.k / 6f
        val body = tone(near)
        val foam = mix(mix(Look.wall1, sun.color, 0.45f), body, if (Look.light) 0.6f else 0.42f)
        Wallpaper.shadow(canvas, row.shape, 0f, -(4f + near * 10f), if (row.k < 2) 5f else 12f, Look.wallShadow * 0.62f)
        val p = paint()
        p.color = foam
        canvas.drawPath(row.shape, p)
        // The body lies lower than the rim, so a strip of the rim stays above it.
        canvas.save()
        canvas.translate(0f, row.crest * 0.3f)
        p.shader = LinearGradient(
            0f, row.y - row.crest, 0f, row.y + 240f,
            intArrayOf(mix(foam, body, 0.3f), body, mix(body, Color.BLACK, 0.72f)), floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawPath(row.shape, p)
        // The water nearest the light is brighter.
        p.shader = RadialGradient(sun.x, row.y, 520f + near * 260f, alpha(sun.color, if (night) 0.10f else 0.22f), alpha(sun.color, 0f), Shader.TileMode.CLAMP)
        canvas.drawPath(row.shape, p)
        canvas.restore()
        p.shader = null
        canvas.drawPath(row.top, line(1.6f + near * 1.6f, alpha(sun.color, rimLight)))
        p.color = glint(body, sun)
        for (g in glintDefs[row.k]) canvas.drawPath(lens(sun.x + sun.r * g[2], g[0], sun.r * g[1], 3f + row.k * 1.5f), p)
    }

    // ----- land, clouds, boat -----

    private const val HOUSE_X = 590f
    private const val NEAR_TIP = 730f
    private const val NEAR_HIGH = 86f
    private const val NEAR_TURN = 1.2f

    /** The profile of a headland: it falls from the left edge to its tip. */
    private fun headY(x: Float, x0: Float, tip: Float, high: Float, turn: Float): Float {
        val t = (tip - x) / (tip - x0)
        return HY - high * t.coerceAtLeast(0f).pow(0.55f) * (0.72f + 0.2f * sin(t * 8 + turn) + 0.08f * sin(t * 21 + turn * 2))
    }

    /** The profile of the island: a low hump. */
    private fun humpY(x: Float, x0: Float, x1: Float, high: Float, turn: Float): Float {
        val t = (x - x0) / (x1 - x0)
        return HY - high * sin(PI.toFloat() * t).coerceAtLeast(0f).pow(0.7f) * (0.74f + 0.26f * sin(t * 7 + turn))
    }

    private class Land(val from: Float, val to: Float, val share: Float, val top: Path, val shape: Path, val height: (Float) -> Float)

    private fun land(from: Int, to: Int, step: Int, share: Float, height: (Float) -> Float): Land {
        val top = Path()
        var x = from
        while (x <= to) {
            if (x == from) top.moveTo(x.toFloat(), height(x.toFloat())) else top.lineTo(x.toFloat(), height(x.toFloat()))
            x += step
        }
        val shape = Path(top).apply {
            lineTo(to.toFloat(), HY + 14f)
            lineTo(from.toFloat(), HY + 14f)
            close()
        }
        return Land(from.toFloat(), to.toFloat(), share, top, shape, height)
    }

    /** How soft each land is: the far headland and the island as soft as the light, the near headland less. */
    private val landSoftness = floatArrayOf(Depth.FAR, Depth.FAR, 1.2f)

    /** A far headland, the island, and the near headland with the lighthouse, in that order. */
    private fun lands() = listOf(
        land(-160, 980, 10, 0.2f) { headY(it, -160f, 980f, 60f, 0.4f) },
        land(1590, 1838, 8, 0.26f) { humpY(it, 1590f, 1838f, 40f, 0.8f) },
        land(-160, NEAR_TIP.toInt(), 10, 0.38f) { headY(it, -160f, NEAR_TIP, NEAR_HIGH, NEAR_TURN) },
    )

    /** Where the lighthouse stands: on the near headland, a little sunk into it. */
    private val houseY get() = headY(HOUSE_X, -160f, NEAR_TIP, NEAR_HIGH, NEAR_TURN) + 3f

    /** A long flat cloud, two humps over a flat belly. A negative [w] mirrors it. */
    private fun bar(cx: Float, cy: Float, w: Float, h: Float) = Path().apply {
        fun x(a: Float) = cx + w * a
        fun y(b: Float) = cy - h * b
        moveTo(x(-0.5f), y(0f))
        cubicTo(x(-0.3f), y(0.2f), x(-0.28f), y(1f), x(-0.1f), y(1f))
        cubicTo(x(0.02f), y(1f), x(0.04f), y(0.55f), x(0.14f), y(0.6f))
        cubicTo(x(0.28f), y(0.66f), x(0.3f), y(0.1f), x(0.5f), y(0f))
        quadTo(x(0f), y(-0.3f), x(-0.5f), y(0f))
        close()
    }

    /** One of them across the light, one to its left and one to its right. */
    private fun clouds(sun: Light) = listOf(
        bar(sun.x + sun.r * 0.5f, sun.y - sun.r * 0.42f, sun.r * 2.7f, 24f),
        bar(sun.x - sun.r * 2.5f, sun.y - sun.r * 1.15f, -300f, 22f),
        bar(sun.x + sun.r * 2.4f, sun.y - sun.r * 0.85f, 360f, 26f),
    )

    override fun ground(canvas: Canvas) {
        val sun = light()
        val p = paint()
        p.shader = LinearGradient(0f, 0f, 0f, HY, intArrayOf(Look.wallBase, skyAir, horizon), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        // A wide glow around the light, bright close to it and long in running out.
        val glare = if (night) 0.16f else if (Look.light) 0.55f else 0.34f
        p.shader = RadialGradient(
            sun.x, sun.y, sun.r * (if (night) 5f else 6.5f),
            intArrayOf(alpha(sun.color, glare * 1.7f), alpha(sun.color, glare), alpha(sun.color, glare * 0.22f), alpha(sun.color, 0f)),
            floatArrayOf(0f, 0.08f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null

        // Three sheets behind the disc, each casting its shadow on the one behind it. The sea in
        // front of them does the moving. Sheets and disc are as soft as the far land (06.12.2026).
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
        sheet(sun.r * 2.9f, 0.38f, 0.5f)
        sheet(sun.r * 2.15f, 0.5f, 0.55f)
        sheet(sun.r * 1.5f, 0.7f, 0.6f)
        shade.maskFilter = BlurMaskFilter(12f, BlurMaskFilter.Blur.NORMAL)
        shade.color = alpha(Color.BLACK, (Look.wallShadow * 0.9f).coerceIn(0f, 1f))
        canvas.drawCircle(sun.x, sun.y + 8f, sun.r, shade)
        p.shader = RadialGradient(sun.x - sun.r * 0.25f, sun.y - sun.r * 0.25f, sun.r * 1.3f, sun.color, sun.rim, Shader.TileMode.CLAMP)
        canvas.drawCircle(sun.x, sun.y, sun.r, Depth.soft(p, Depth.FAR))
        p.maskFilter = null
        p.shader = null

        // Long flat clouds, as soft as the far land: a lighter rim along the top, because the
        // darker underside lies a little lower.
        val cloud = mix(mix(Look.wall1, sun.color, 0.5f), skyAir, if (Look.light) 0.6f else 0.36f)
        for (c in clouds(sun)) {
            Wallpaper.shadow(canvas, c, 0f, 9f, 5f, Look.wallShadow * 0.7f)
            p.color = mix(sun.color, cloud, 0.5f)
            canvas.drawPath(c, Depth.soft(p, Depth.FAR))
            canvas.save()
            canvas.translate(0f, 5f)
            p.color = cloud
            canvas.drawPath(c, p)
            canvas.restore()
            p.maskFilter = null
        }

        // Land on the horizon, each sheet with its shadow on the sky and a line of light along its
        // top; a band of air along the horizon parts the near headland from the far land.
        lands().forEachIndexed { i, l ->
            if (i == 2) air(canvas, 375f, 1f)
            val soft = landSoftness[i]
            Wallpaper.shadow(canvas, l.shape, 0f, -6f, 5f, Look.wallShadow * 0.5f)
            p.color = mix(deep, mix(horizon, air, 0.5f), l.share)
            canvas.drawPath(l.shape, Depth.soft(p, soft))
            canvas.drawPath(l.top, Depth.soft(line(2f, alpha(sun.color, rimLight)), soft))
            p.maskFilter = null
        }
        // The lighthouse is as soft as its headland.
        Depth.softly(canvas, RectF(HOUSE_X - 12f, houseY - 76f, HOUSE_X + 12f, houseY + 2f), landSoftness[2]) { lighthouse(it, sun) }

        // The sea, with two stripes of light far out, a small sail far away, and the farthest row of waves.
        p.shader = LinearGradient(0f, HY, 0f, 620f, mix(far, horizon, 0.55f), tone(0.15f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, HY, 1920f, 1080f, p)
        p.shader = null
        p.color = glint(far, sun)
        Depth.soft(p, softness[0])
        canvas.drawPath(lens(sun.x, 477f, sun.r * 0.84f, 2.6f), p)
        canvas.drawPath(lens(sun.x + sun.r * 0.08f, 487f, sun.r * 0.66f, 2.6f), p)
        p.maskFilter = null
        Depth.softly(canvas, RectF(1464f, 446f, 1510f, 503f), softness[0]) { farBoat(it) }
        // Below the trough of the next row nothing of the farthest one is ever seen.
        Depth.softly(canvas, RectF(-20f, 460f, 1940f, 600f), softness[0]) { row(it, rows()[0], sun) }
    }

    /** A breath of the horizon's own color across the picture, at [top] and 160 high, so two planes part. */
    private fun air(canvas: Canvas, top: Float, strength: Float) {
        val c = horizon
        val p = paint()
        p.shader = LinearGradient(0f, top, 0f, top + 160f, intArrayOf(alpha(c, 0f), alpha(c, 0.16f * strength), alpha(c, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-200f, top, 2120f, top + 160f, p)
    }

    /** Towards the bottom, where the shelf lies, the deep tone of the sea settles over the picture. */
    private fun calm(canvas: Canvas) {
        val c = deep
        val p = paint()
        p.shader = LinearGradient(0f, 780f, 0f, 1080f, intArrayOf(alpha(c, 0f), alpha(c, 0.5f), alpha(c, 0.7f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-200f, 780f, 2120f, 1180f, p)
    }

    /** A second sail far out near the horizon, small and pale in the air. */
    private fun farBoat(canvas: Canvas) {
        val p = paint()
        canvas.save()
        canvas.translate(1486f, 494f)
        canvas.scale(0.34f, 0.34f)
        p.color = mix(ink, air, 0.4f)
        canvas.drawRect(-1.5f, -138f, 1.5f, 0f, p)
        canvas.drawPath(Path().apply { moveTo(-56f, -4f); lineTo(64f, -4f); lineTo(46f, 22f); lineTo(-40f, 22f); close() }, p)
        p.color = mix(sail, air, 0.55f)
        canvas.drawPath(Path().apply { moveTo(5f, -122f); quadTo(46f, -70f, 62f, -12f); lineTo(5f, -12f); close() }, p)
        canvas.drawPath(Path().apply { moveTo(-5f, -106f); quadTo(-30f, -58f, -46f, -14f); lineTo(-5f, -14f); close() }, p)
        canvas.restore()
    }

    private fun lighthouse(canvas: Canvas, sun: Light) {
        val p = paint()
        canvas.save()
        canvas.translate(HOUSE_X, houseY)
        canvas.scale(1.2f, 1.2f)
        p.color = if (Look.light) mix(Color.WHITE, horizon, 0.6f) else mix(sun.color, skyAir, 0.5f)
        canvas.drawPath(Path().apply { moveTo(-8f, 0f); lineTo(-5f, -40f); lineTo(5f, -40f); lineTo(8f, 0f); close() }, p)
        p.color = Look.wall2
        canvas.drawPath(Path().apply { moveTo(-6.7f, -17f); lineTo(-5.9f, -27f); lineTo(5.9f, -27f); lineTo(6.7f, -17f); close() }, p)
        p.color = ink
        canvas.drawRect(-8f, -43f, 8f, -40f, p)
        canvas.drawPath(Path().apply { moveTo(-6.5f, -51f); lineTo(0f, -60f); lineTo(6.5f, -51f); close() }, p)
        p.color = sun.color
        canvas.drawRect(-4f, -51f, 4f, -43f, p)
        canvas.restore()
    }

    override fun pieces(): List<Piece> {
        val sun = light()
        val rows = rows()
        val out = ArrayList<Piece>()
        if (night) {
            out.add(stars(sun))
            out.add(lamp())
        }
        for (k in 1..6) {
            if (k == 2) out.add(boat(sun))
            val row = rows[k]
            val near = k / 6f
            val (slide, slideSeconds) = slides[k]
            val (heave, heaveSeconds) = heaves[k]
            // Above the crests lies the shadow, moved up and blurred. Below the trough of the next
            // row, which may rise and fall as well, nothing of this one is ever seen; the sheet
            // ends a good way below it, so that its end stays hidden through glass too.
            val top = row.y - row.highest - (4f + near * 10f) - (if (k < 2) 12f else 24f) - 4f
            val bottom = if (k < 6) rowDefs[k + 1].first + heaves[k + 1].first + heave + 150f else 1100f
            // Over the far rows lies a band of air, drawn into the second row, which it covers whole.
            val ride = { t: Float, m: android.graphics.Matrix -> m.setTranslate(Scene.swing(t, slideSeconds, slide), Scene.swing(t, heaveSeconds, heave)) }
            out.add(
                Sheet(RectF(-abs(slide) - 8f, if (k == 1) minOf(top, 450f) else top, 1928f + abs(slide), bottom), move = ride, soft = softness[k]) {
                    row(it, row, sun)
                    if (k == 1) air(it, 450f, 0.9f)
                    // Under the shelf the near rows settle darker.
                    if (k >= 5) {
                        it.save()
                        it.clipPath(row.shape)
                        calm(it)
                        it.restore()
                    }
                },
            )
            if (k == 5) out.add(buoy(sun, ride))
        }
        // The birds come last: they fly in front of every sheet. As the first piece they flew
        // behind the hills wherever their way dipped below a crest (17.11.2026).
        if (!night) out.add(
            // The design had a second, smaller flock flying the other way; one is enough, and all birds go one way.
            flock(
                listOf(
                    Bird(1010f, 250f, 18f, 1.25f, 5.3f), Bird(1062f, 222f, 14.5f, 1.05f, 4.1f), Bird(1100f, 266f, 15.5f, 1.45f, 6.2f),
                    Bird(958f, 284f, 12f, 1.25f, 4.1f), Bird(1150f, 236f, 10.5f, 1.05f, 5.3f),
                ),
                alpha(ink, 0.8f), seconds = 130f, ahead = 52f, fromX = 1020f, fromY = 40f, toX = -250f, toY = -340f,
            ),
        )

        return out
    }

    /**
     * A red buoy on the fifth row, nearer and larger than the boat. It rides with its row as
     * [ride] moves it, heaves a little more on its own and rocks around its foot.
     */
    private fun buoy(sun: Light, ride: (Float, android.graphics.Matrix) -> Unit): Sheet {
        val x = 1560f
        val y = rowDefs[5].first - 6f
        val red = Color.rgb(214, 64, 52)
        return Sheet(
            RectF(x - 64f, y - 104f, x + 70f, y + 34f),
            move = { t, m ->
                ride(t, m)
                m.preTranslate(0f, Scene.swing(t, 7f, 4f))
                m.preRotate(Scene.swing(t, 6f, 3.25f), x + 4f, y + 14f)
            },
        ) { canvas ->
            val p = paint()
            canvas.save()
            canvas.translate(x, y)
            val shade = Paint(Paint.ANTI_ALIAS_FLAG)
            shade.color = alpha(Color.BLACK, (Look.wallShadow * 1.1f).coerceIn(0f, 1f))
            shade.maskFilter = BlurMaskFilter(5f, BlurMaskFilter.Blur.NORMAL)
            canvas.drawOval(4f - 44f, 8f - 6f, 4f + 44f, 8f + 6f, shade)
            p.color = mix(red, deep, 0.82f)
            canvas.drawPath(Path().apply { moveTo(-30f, 0f); lineTo(-16f, -60f); lineTo(16f, -60f); lineTo(30f, 0f); close() }, p)
            p.color = mix(Color.WHITE, sail, 0.5f)
            canvas.drawPath(Path().apply { moveTo(-24f, -24f); lineTo(-20f, -40f); lineTo(20f, -40f); lineTo(24f, -24f); close() }, p)
            p.color = alpha(Color.BLACK, 0.16f)
            canvas.drawPath(Path().apply { moveTo(4f, -60f); lineTo(16f, -60f); lineTo(30f, 0f); lineTo(14f, 0f); close() }, p)
            p.color = ink
            canvas.drawPath(Path().apply { moveTo(-34f, 0f); lineTo(34f, 0f); lineTo(28f, 10f); lineTo(-28f, 10f); close() }, p)
            canvas.drawRect(-2f, -84f, 2f, -60f, p)
            p.color = if (night) Color.rgb(255, 214, 120) else mix(red, Color.WHITE, 0.6f)
            canvas.drawCircle(0f, -88f, 6f, p)
            canvas.drawLine(-16f, -60f, -30f, 0f, line(2.5f, alpha(sun.color, rimLight)))
            canvas.restore()
        }
    }

    /** The boat rides between the second and the third row. It heaves and rocks around the middle of its hull. */
    private fun boat(sun: Light): Sheet {
        val sail = sail
        return Sheet(
            RectF(780f, 368f, 946f, 572f),
            move = { t, m ->
                m.setRotate(Scene.swing(t, 8f, 3.25f), 860f, 542f)
                m.postTranslate(0f, Scene.swing(t, 9.5f, 3f))
            },
        ) { canvas ->
            val p = paint()
            canvas.save()
            canvas.translate(860f, 527f)
            canvas.scale(1.1f, 1.1f)
            val shade = Paint(Paint.ANTI_ALIAS_FLAG)
            shade.color = alpha(Color.BLACK, (Look.wallShadow * 0.9f).coerceIn(0f, 1f))
            shade.maskFilter = BlurMaskFilter(5f, BlurMaskFilter.Blur.NORMAL)
            canvas.drawOval(-58f, 15f, 62f, 25f, shade)
            p.color = ink
            canvas.drawRect(-1.5f, -138f, 1.5f, 0f, p)
            p.color = Look.wall2
            canvas.drawPath(Path().apply { moveTo(1.5f, -138f); lineTo(18f, -133f); lineTo(1.5f, -128f); close() }, p)
            p.color = sail
            canvas.drawPath(Path().apply { moveTo(5f, -122f); quadTo(46f, -70f, 62f, -12f); lineTo(5f, -12f); close() }, p)
            p.color = mix(sail, Look.wall2, 0.8f)
            canvas.drawPath(Path().apply { moveTo(5f, -122f); quadTo(26f, -66f, 30f, -12f); lineTo(5f, -12f); close() }, p)
            p.color = Look.wall2
            canvas.drawPath(Path().apply { moveTo(-5f, -106f); quadTo(-30f, -58f, -46f, -14f); lineTo(-5f, -14f); close() }, p)
            p.color = ink
            canvas.drawPath(Path().apply { moveTo(-56f, -4f); lineTo(64f, -4f); lineTo(46f, 22f); lineTo(-40f, 22f); close() }, p)
            p.color = sail
            canvas.drawPath(Path().apply { moveTo(-55f, -4f); lineTo(63f, -4f); lineTo(59f, 2f); lineTo(-52f, 2f); close() }, p)
            canvas.restore()
        }
    }

    /** The lamp of the lighthouse at night, breathing slowly in its own time, as soft at its edge as the lighthouse. */
    private fun lamp(): Live {
        val x = HOUSE_X
        val y = houseY - 47f * 1.2f
        // A small gradient instead of a blur, which would cost too much in every frame.
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(x, y, 12f, intArrayOf(Color.WHITE, Color.WHITE, alpha(Color.WHITE, 0f)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        }
        return Live { canvas, t ->
            glow.alpha = (255 * 0.8f * (0.675f + 0.325f * kotlin.math.cos(2 * PI.toFloat() * (t + 3f) / 7f))).toInt()
            canvas.drawCircle(x, y, 12f, glow)
        }
    }

    /**
     * The stars. In the design they lie behind the moon, its sheets, the clouds and the land,
     * which are all in the ground here, and the stars are drawn over it. So a star behind the
     * moon, a cloud or the land is left out, and one behind a sheet is dimmed by what it covers.
     */
    private fun stars(sun: Light): Live {
        class Star(val x: Float, val y: Float, val r: Float, val light: Float, val seconds: Float, val start: Float)
        val clip = Region(-200, -200, 2200, 1300)
        val clouds = clouds(sun).map { Region().apply { setPath(it, clip) } }
        val lands = lands()
        val places = Dice(11)
        val times = Dice(12)
        val all = ArrayList<Star>()
        for (i in 0 until 120) {
            val x = 420f + places.next() * 1500f
            val y = places.next() * 450f
            val r = 0.9f + places.next() * 1.5f
            val light = 0.25f + places.next() * 0.55f
            val start = times.next() * 6.28f
            val away = sqrt((x - sun.x) * (x - sun.x) + (y - sun.y) * (y - sun.y))
            if (away < sun.r + 2f) continue
            // The cloud's darker underside lies 5 lower than its outline.
            if (clouds.any { it.contains(x.toInt(), y.toInt()) || it.contains(x.toInt(), (y - 5f).toInt()) }) continue
            if (lands.any { x >= it.from && x <= it.to && y > it.height(x) - 2f }) continue
            var veil = 1f
            if (away < sun.r * 2.9f) veil *= 0.62f
            if (away < sun.r * 2.15f) veil *= 0.5f
            if (away < sun.r * 1.5f) veil *= 0.3f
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
