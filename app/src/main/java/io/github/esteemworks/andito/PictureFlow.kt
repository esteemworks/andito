package io.github.esteemworks.andito

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Flow: five ribbons of paper that cross the screen from the lower left to the upper right, one
 * lying over the other. Two thin, pale ones run far behind and leave the picture at the top; in
 * front of them lie the three wide ones. Each ribbon has a strip folded over along its upper
 * edge, fine lines pressed in along its run, a wide shadow and a close one on what lies behind,
 * and a line of light on its upper edge. Between the ribbons float five small discs of paper,
 * each folded once across.
 *
 * Paper with depth (06.12.2026, artboard FlowPaper): the farther a ribbon, the paler, thinner and
 * plainer it is. The ribbons lie farther apart towards the eye, so the shadow each throws on the
 * one behind grows from ribbon to ribbon, longer and wider. The discs shrink with distance: small
 * between the far ribbons, with short soft shadows, the largest before the nearest ribbon, high
 * above it. Blur only adds a breath: 2 at the outline of the farthest ribbon, 1.1 at that of the
 * other far one, 0.8 on the small discs; the wide ribbons are sharp. A light glows
 * high in the middle, bands of the air of the hour lie at the foot of the far ribbons, and towards
 * the shelf the picture calms down.
 *
 * The two far ribbons stand still. The three wide ones drift against each other, a few pixels
 * to and fro and up and down, each in its own time. Every disc goes round a small loop of its
 * own, and two of them turn a little while they do.
 */
object Flow : Picture("flow", "Flow") {

    /** Into how many straight pieces an edge is cut for the strip and the lines that follow it. */
    private const val STEPS = 80

    // The design gives its blurs as a spread, Android wants a radius, about 1.7 times as much.
    private const val CLOSE_BLUR = 16.5f

    /**
     * A ribbon is two edges, the upper and the lower, each a run of curves from left to right.
     * A curve is eight numbers: start, two points that pull it, end. [fold] says how far across
     * the ribbon the folded strip reaches, [lines] where the fine lines run, both from 0 at the
     * upper edge to 1 at the lower. A [far] ribbon lies close to the ground and casts a fainter
     * shadow. Its wide shadow lies [down] below it and is [blur] soft, its close one [upward] above;
     * the ribbon itself is [soft] (see [Depth]). Before it lies a band of air at [band], [mist] strong.
     */
    private class Ribbon(
        val up: List<FloatArray>, val low: List<FloatArray>,
        val colors: IntArray, val stops: FloatArray,
        val fold: Float, val lines: FloatArray, val far: Boolean,
        val down: Float, val upward: Float, val blur: Float, val soft: Float,
        val band: Float = 0f, val mist: Float = 0f,
    )

    private fun curve(vararg points: Float) = points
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


    private fun ribbons(): List<Ribbon> {
        // The far ones keep less than half of their own tones; the rest is the ground.
        fun pale(share: Float, vararg colors: Int) = IntArray(colors.size) { mix(colors[it], Look.wallBase, share) }
        return listOf(
            // Far behind, steep: from under the first wide ribbon up and out at the top, right of the clock.
            Ribbon(
                listOf(curve(180f, 640f, 480f, 560f, 700f, 470f, 800f, 330f), curve(800f, 330f, 880f, 218f, 930f, 80f, 950f, -80f)),
                listOf(curve(240f, 720f, 520f, 640f, 760f, 540f, 870f, 385f), curve(870f, 385f, 960f, 258f, 1010f, 110f, 1040f, -80f)),
                pale(if (Look.light) 0.34f else 0.28f, Look.wall2, Look.wall3, Look.wall2, Look.wall1), floatArrayOf(0.1f, 0.25f, 0.4f, 0.55f),
                0.42f, floatArrayOf(0.74f), true, 10f, -5f, 42f, Depth.FAR,
            ),
            // Far behind, gentle: it lies over the steep one where they part and leaves at the top before the bar.
            Ribbon(
                listOf(curve(-100f, 640f, 300f, 560f, 520f, 420f, 800f, 380f), curve(800f, 380f, 1080f, 340f, 1250f, 230f, 1420f, -80f)),
                listOf(curve(-100f, 730f, 330f, 640f, 540f, 510f, 830f, 465f), curve(830f, 465f, 1120f, 420f, 1370f, 290f, 1530f, -80f)),
                pale(if (Look.light) 0.48f else 0.40f, Look.wall3, Look.wall2, Look.wall1, Look.wall4), floatArrayOf(0f, 0.35f, 0.6f, 0.8f),
                0.40f, floatArrayOf(0.72f), true, 15f, -7f, 42f, 1.1f, 340f, 0.16f,
            ),
            Ribbon(
                listOf(curve(-100f, 600f, 500f, 380f, 900f, 760f, 1350f, 400f), curve(1350f, 400f, 1800f, 40f, 1900f, 60f, 2100f, 120f)),
                listOf(curve(-100f, 860f, 300f, 720f, 500f, 900f, 1000f, 800f), curve(1000f, 800f, 1500f, 700f, 1800f, 280f, 2100f, 330f)),
                intArrayOf(Look.wall3, Look.wall2, Look.wall1, Look.wall4), floatArrayOf(0f, 0.4f, 0.75f, 1f),
                0.34f, floatArrayOf(0.52f, 0.66f, 0.8f), false, 24f, -10f, 70f, 0f, 460f, 0.16f,
            ),
            Ribbon(
                listOf(curve(-100f, 780f, 400f, 540f, 900f, 920f, 1400f, 540f), curve(1400f, 540f, 1900f, 160f, 2000f, 200f, 2100f, 260f)),
                listOf(curve(-100f, 1060f, 300f, 900f, 500f, 1120f, 1000f, 1020f), curve(1000f, 1020f, 1500f, 920f, 1800f, 440f, 2100f, 580f)),
                intArrayOf(Look.wall2, Look.wall1, Look.wall4, Look.wall2), floatArrayOf(0f, 0.35f, 0.7f, 1f),
                0.30f, floatArrayOf(0.48f, 0.62f, 0.76f), false, 30f, -12f, 70f, 0f,
            ),
            Ribbon(
                listOf(curve(500f, 1180f, 900f, 900f, 1300f, 1000f, 1600f, 640f), curve(1600f, 640f, 1900f, 280f, 1950f, 300f, 2100f, 380f)),
                listOf(curve(1300f, 1180f, 1700f, 1000f, 1900f, 640f, 2100f, 700f)),
                intArrayOf(Look.wall3, Look.wall2, Look.wall1), floatArrayOf(0f, 0.5f, 1f),
                0.36f, floatArrayOf(0.54f, 0.68f, 0.82f), false, 40f, -15f, 91f, 0f,
            ),
        )
    }

    /** How each wide ribbon drifts: the seconds of one swing to either side, and how far it goes sideways and up and down. */
    private val drifts = listOf(Triple(23f, 26f, 14f), Triple(31f, -22f, 18f), Triple(19f, 18f, -12f))

    /**
     * A paper disc: where its loop has its middle, how large it is and at which angle it is
     * folded. Then its loop: the seconds of one round, how far into the round it starts, and how
     * far the loop reaches sideways and up and down. [height] is how high it floats over the
     * ribbon behind, which sets how far off and how soft its shadow lies. Then, for the two that
     * turn, the same as for the loop, for the turning, in degrees to either side.
     */
    private class Disc(
        val x: Float, val y: Float, val r: Float, val fold: Float,
        val seconds: Float, val ahead: Float, val reachX: Float, val reachY: Float, val height: Float,
        val turnSeconds: Float = 0f, val turnAhead: Float = 0f, val turnReach: Float = 0f,
    ) {
        /** The far discs, between the far ribbons, are a breath soft. */
        val soft get() = if (height < 0.8f) 0.8f else 0f

        /** How soft the wide shadow is: the design's 6, 10 or 14 as a radius. */
        val blur get() = if (height < 0.8f) 10f else if (height > 1.2f) 23f else CLOSE_BLUR
    }

    // Sizes fall with distance: the discs between the far ribbons are small, the one before the nearest ribbon the largest.
    private val discs = listOf(
        Disc(1100f, 200f, 21f, 200f, 29f, 0f, 18f, 12f, 0.55f),
        Disc(1480f, 180f, 13f, 160f, 37f, 11f, -12f, 16f, 0.55f),
        Disc(900f, 630f, 38f, 190f, 43f, 30f, 14f, 9f, 1f, 61f, 14f, 16f),
        Disc(1330f, 690f, 30f, 215f, 33f, 9f, -16f, 12f, 1f),
        Disc(1765f, 565f, 46f, 170f, 47f, 21f, 12f, 15f, 1.4f, 83f, 50f, -20f),
    )

    private val night get() = Look.phase == Phase.NIGHT

    /** The light of the picture, high in the middle. */
    private val glow get() = mix(Color.WHITE, Look.wall4, if (Look.light) 0.70f else if (night) 0.60f else 0.50f)

    private val glare
        get() = when (Look.phase) {
            Phase.MORNING -> 0.55f
            Phase.DAY -> 0.50f
            Phase.EVENING -> 0.45f
            Phase.NIGHT -> 0.30f
        }

    /** The air of the hour, in the bands at the foot of the far ribbons. */
    private val mist get() = if (Look.light) mix(Color.WHITE, Look.wall4, 0.60f) else mix(Look.wall4, Look.wallBase, if (night) 0.35f else 0.45f)

    override fun ground(canvas: Canvas) {
        canvas.drawColor(Look.wallBase)
        // A breath of the picture's own colors, so the ground is never flat.
        Wallpaper.field(canvas, 0.80f, 0.20f, 1400f, Look.wall2, if (Look.light) 0.20f else 0.16f)
        Wallpaper.field(canvas, 0.05f, 1.0f, 1100f, Look.wall3, if (Look.light) 0.14f else 0.12f)
        val p = Wallpaper.fill()
        p.shader = RadialGradient(
            1300f, 190f, 900f,
            intArrayOf(alpha(glow, glare * 0.95f), alpha(glow, glare * 0.55f), alpha(glow, glare * 0.12f), alpha(glow, 0f)),
            floatArrayOf(0f, 0.08f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        // The two far ribbons. In the design they drift by a few pixels as well. Here they stand
        // still: they are pale and far, and the TV has sheets of that size only for what is near.
        // Each is soft at its outline, the farthest the softest.
        for (it in ribbons()) {
            band(canvas, it)
            if (it.far) ribbon(canvas, it)
        }
        // The calm towards the shelf on the ground; each wide ribbon carries its own share.
        calm(canvas)
    }

    /** A band of the air of the hour across the picture, 160 high, before a ribbon. */
    private fun band(canvas: Canvas, it: Ribbon) {
        if (it.mist <= 0f) return
        val c = mist
        val p = Wallpaper.fill()
        p.shader = LinearGradient(0f, it.band, 0f, it.band + 160f, intArrayOf(alpha(c, 0f), alpha(c, it.mist), alpha(c, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-40f, it.band, 1960f, it.band + 160f, p)
    }

    /** Towards the shelf the picture fades a little into its ground and calms down. */
    private fun calm(canvas: Canvas, paint: Paint = Wallpaper.fill()) {
        val c = Look.wallBase
        paint.shader = LinearGradient(0f, 780f, 0f, 1080f, intArrayOf(alpha(c, 0f), alpha(c, 0.32f), alpha(c, 0.6f)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-200f, 760f, 2200f, 1300f, paint)
    }

    override fun pieces(): List<Piece> {
        val out = ArrayList<Piece>()
        // The discs are of the picture's colors with white in them: paper a shade lighter than the ribbons.
        val own = if (Look.light) 0.55f else if (Look.phase == Phase.NIGHT) 0.86f else 0.72f
        fun paper(color: Int) = mix(color, Color.WHITE, own)
        // After a ribbon come the discs that float in front of it and behind the next.
        out.add(disc(discs[0], paper(Look.wall4)))
        out.add(disc(discs[1], paper(Look.wall2)))
        val after = listOf(paper(mix(Look.wall4, Look.wall1, 0.5f)), paper(Look.wall1), paper(Look.wall4))
        ribbons().filter { !it.far }.forEachIndexed { i, wide ->
            val (seconds, reachX, reachY) = drifts[i]
            // The band of air before the first wide ribbon lies on the ground, where it stands still.
            val at = room(wide, abs(reachX), abs(reachY))
            out.add(
                Sheet(
                    at,
                    move = { t, m -> m.setTranslate(Scene.swing(t, seconds, reachX), Scene.swing(t, seconds * 1.37f, reachY)) },
                ) {
                    // The ribbon and its shadows on a layer of their own, so the calm towards the
                    // shelf lies only on what the ribbon holds, as much as it holds there.
                    it.saveLayer(at, null)
                    ribbon(it, wide)
                    calm(it, Wallpaper.fill().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) })
                    it.restore()
                },
            )
            out.add(disc(discs[i + 2], after[i]))
        }
        return out
    }

    // ----- ribbons -----

    /** Points along a run of curves, as x and y in turn, the same number whatever the run is made of. */
    private fun sample(curves: List<FloatArray>): FloatArray {
        val out = FloatArray((STEPS + 1) * 2)
        for (i in 0..STEPS) {
            val along = i.toFloat() / STEPS * curves.size
            val k = along.toInt().coerceAtMost(curves.size - 1)
            val c = curves[k]
            val t = along - k
            val u = 1 - t
            out[2 * i] = u * u * u * c[0] + 3 * u * u * t * c[2] + 3 * u * t * t * c[4] + t * t * t * c[6]
            out[2 * i + 1] = u * u * u * c[1] + 3 * u * u * t * c[3] + 3 * u * t * t * c[5] + t * t * t * c[7]
        }
        return out
    }

    /** The line that runs [share] of the way from one edge to the other; below 0 it lies beyond the first. */
    private fun between(a: FloatArray, b: FloatArray, share: Float) = FloatArray(a.size) { a[it] + (b[it] - a[it]) * share }

    private fun trace(points: FloatArray, into: Path = Path()): Path {
        into.moveTo(points[0], points[1])
        for (i in 1..STEPS) into.lineTo(points[2 * i], points[2 * i + 1])
        return into
    }

    private fun outline(it: Ribbon) = Path().apply {
        moveTo(it.up[0][0], it.up[0][1])
        for (c in it.up) cubicTo(c[2], c[3], c[4], c[5], c[6], c[7])
        val end = it.low.last()
        lineTo(end[6], end[7])
        for (c in it.low.asReversed()) cubicTo(c[4], c[5], c[2], c[3], c[0], c[1])
        close()
    }

    /**
     * The place a wide ribbon needs as a sheet: the ribbon with its shadows, and no further out
     * than a ribbon that drifts by [reachX] and [reachY] can ever show on the screen.
     */
    private fun room(it: Ribbon, reachX: Float, reachY: Float): RectF {
        val at = RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (edge in listOf(sample(it.up), sample(it.low))) for (i in 0..STEPS) {
            at.left = minOf(at.left, edge[2 * i])
            at.right = maxOf(at.right, edge[2 * i])
            at.top = minOf(at.top, edge[2 * i + 1])
            at.bottom = maxOf(at.bottom, edge[2 * i + 1])
        }
        // The wide shadow falls downwards, so it needs more room below than above.
        val spread = 3 * (0.58f * it.blur + 0.5f)
        return RectF(
            maxOf(at.left - spread, -reachX - 3f), maxOf(at.top - maxOf(spread - it.down, 50f), -reachY - 3f),
            minOf(at.right + spread, 1920f + reachX + 3f), minOf(at.bottom + it.down + spread, 1080f + reachY + 3f),
        )
    }

    /** One ribbon with its two shadows, its folded strip, its fine lines, its light from above and the bright line along its upper edge. */
    private fun ribbon(canvas: Canvas, it: Ribbon) {
        val shape = outline(it)
        val up = sample(it.up)
        val low = sample(it.low)
        val inner = between(up, low, it.fold)
        val crease = trace(inner)
        // The strip: from beyond the upper edge down to the crease. The outline of the ribbon cuts it.
        val strip = trace(between(up, low, -0.3f)).apply {
            for (i in STEPS downTo 0) lineTo(inner[2 * i], inner[2 * i + 1])
            close()
        }
        val lines = Path()
        for (share in it.lines) trace(between(up, low, share), lines)
        val light = alpha(Color.WHITE, if (Look.light) 0.26f else 0.12f)
        val dark = alpha(Color.BLACK, if (Look.light) 0.07f else 0.18f)

        // A wide shadow below, which says how far the ribbon stands off, and a close one that
        // shows above its upper edge and draws that edge on the ribbon behind.
        // Both grow from the farthest ribbon to the nearest, which stands highest over what lies behind.
        Wallpaper.shadow(canvas, shape, 0f, it.down, it.blur, Look.wallShadow * (if (it.far) 0.6f else 1.05f))
        Wallpaper.shadow(canvas, shape, 0f, it.upward, CLOSE_BLUR, Look.wallShadow * (if (it.far) 0.5f else 0.8f))
        val bounds = RectF()
        shape.computeBounds(bounds, true)
        bounds.inset(-4f, -4f)
        softEdged(canvas, bounds, it.soft, { c, p -> c.drawPath(shape, p) }) { ribbonBody(canvas, it, shape, crease, strip, lines, light, dark) }
    }

    private fun ribbonBody(canvas: Canvas, it: Ribbon, shape: Path, crease: Path, strip: Path, lines: Path, light: Int, dark: Int) {
        val paint = Wallpaper.fill()
        paint.shader = LinearGradient(0f, 0f, 1920f, 340f, it.colors, it.stops, Shader.TileMode.CLAMP)
        canvas.drawPath(shape, paint)

        canvas.save()
        canvas.clipPath(shape)
        // The folded strip lies on the ribbon: first the shadow it throws below its crease, then
        // the strip in the ribbon's own colors over the upper half of that shadow, a little
        // lighter because it is turned to the light, and a hair of light on the crease.
        val soft = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 16f
            color = alpha(Color.BLACK, (Look.wallShadow * 0.9f).coerceIn(0f, 1f))
            maskFilter = BlurMaskFilter(13f, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.save()
        canvas.translate(0f, 9f)
        canvas.drawPath(crease, soft)
        canvas.restore()
        canvas.drawPath(strip, paint)
        val flat = Wallpaper.fill()
        flat.color = alpha(Color.WHITE, if (Look.light) 0.16f else 0.10f)
        canvas.drawPath(strip, flat)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        line.color = light
        canvas.save()
        canvas.translate(0f, -1f)
        canvas.drawPath(crease, line)
        canvas.restore()
        // The fine lines are pressed into the paper: a line of shade, and above it one of light.
        line.color = dark
        canvas.save()
        canvas.translate(0f, 2.5f)
        canvas.drawPath(lines, line)
        canvas.restore()
        line.color = light
        canvas.drawPath(lines, line)

        // Light from above along the whole ribbon, shade towards its lower edge.
        paint.shader = LinearGradient(
            0f, 0f, 0f, 1080f,
            intArrayOf(alpha(Color.WHITE, if (Look.light) 0.26f else 0.16f), alpha(Color.WHITE, 0f), alpha(Color.BLACK, 0f), alpha(Color.BLACK, Look.wallShadow * 0.5f)),
            floatArrayOf(0f, 0.5f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(-200f, -200f, 2200f, 1300f, paint)
        // Only the upper edge catches light: the stroke is moved down by half its width and cut by the ribbon.
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5f
            color = alpha(Color.WHITE, if (Look.light) 0.55f else 0.26f)
        }
        canvas.translate(0f, 2.5f)
        canvas.drawPath(shape, rim)
        canvas.restore()
    }

    // ----- discs -----

    /** A disc as a small sheet that goes round its loop, and turns where it is one of the two that do. */
    private fun disc(it: Disc, color: Int): Sheet {
        // A quarter of a round lies between the swing sideways and the one up and down: that
        // makes a loop of the two. The disc starts where the design has it at its first second.
        val quarter = it.seconds / 4
        val turns = it.turnReach != 0f
        val turnQuarter = it.turnSeconds / 4
        // The shadows fall to the lower right, so the sheet has more room there.
        val spread = 3 * (0.58f * it.blur + 0.5f)
        return Sheet(
            RectF(
                it.x - it.r - maxOf(12f, spread - 8f * it.height), it.y - it.r - maxOf(12f, spread - 18f * it.height),
                it.x + it.r + 8f * it.height + spread, it.y + it.r + 18f * it.height + spread,
            ),
            move = { t, m ->
                if (turns) m.setRotate(Scene.swing(t + it.turnAhead - turnQuarter, it.turnSeconds, it.turnReach), it.x, it.y) else m.reset()
                m.postTranslate(Scene.swing(t + it.ahead - quarter, it.seconds, it.reachX), Scene.swing(t + it.ahead, it.seconds, it.reachY))
            },
            soft = it.soft,
        ) { canvas -> disc(canvas, it, color) }
    }

    private fun disc(canvas: Canvas, it: Disc, color: Int) {
        val x = it.x
        val y = it.y
        val r = it.r
        fun onRim(degrees: Float, radius: Float, into: FloatArray) {
            into[0] = x + radius * cos(degrees * PI.toFloat() / 180f)
            into[1] = y + radius * sin(degrees * PI.toFloat() / 180f)
        }
        // It floats in front of the ribbon: a wide shadow off, and a close one. The higher it
        // floats, the farther off and softer its shadow.
        val k = it.height
        val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        shade.maskFilter = BlurMaskFilter(it.blur, BlurMaskFilter.Blur.NORMAL)
        shade.color = alpha(Color.BLACK, (Look.wallShadow * 0.9f).coerceIn(0f, 1f))
        canvas.drawCircle(x + 8f * k, y + 18f * k, r, shade)
        shade.maskFilter = BlurMaskFilter(6f, BlurMaskFilter.Blur.NORMAL)
        shade.color = alpha(Color.BLACK, (Look.wallShadow * 0.8f).coerceIn(0f, 1f))
        canvas.drawCircle(x + 2f * k, y + 6f * k, r, shade)

        val paint = Wallpaper.fill()
        paint.color = color
        canvas.drawCircle(x, y, r, paint)
        // Folded once across: one half is turned to the light, and the fold shows as a fine line of shade.
        val round = RectF(x - r, y - r, x + r, y + r)
        paint.color = alpha(Color.WHITE, if (Look.light) 0.16f else 0.10f)
        canvas.drawPath(Path().apply {
            arcTo(round, it.fold, 180f)
            close()
        }, paint)
        val from = FloatArray(2)
        val to = FloatArray(2)
        onRim(it.fold, r, from)
        onRim(it.fold + 180f, r, to)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            this.color = alpha(Color.BLACK, if (Look.light) 0.07f else 0.18f)
        }
        canvas.drawLine(from[0], from[1] + 1.5f, to[0], to[1] + 1.5f, line)
        // Light from the upper left over the whole disc, shade towards the lower right.
        paint.shader = LinearGradient(
            x - 0.6f * r, y - 0.84f * r, x + 0.6f * r, y + 0.9f * r,
            intArrayOf(alpha(Color.WHITE, if (Look.light) 0.26f else 0.16f), alpha(Color.WHITE, 0f), alpha(Color.BLACK, 0f), alpha(Color.BLACK, Look.wallShadow * 0.4f)),
            floatArrayOf(0f, 0.5f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(x, y, r, paint)
        // A line of light on the rim where it faces up and to the left.
        line.strokeWidth = 2.5f
        line.strokeCap = Paint.Cap.ROUND
        line.color = alpha(Color.WHITE, if (Look.light) 0.55f else 0.26f)
        val inside = r - 1.5f
        canvas.drawArc(x - inside, y - inside, x + inside, y + inside, 190f, 110f, false, line)
    }
}
