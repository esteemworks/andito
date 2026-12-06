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
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Glow: a well of light behind six sheets of paper. Each sheet has an opening cut into it, the
 * deepest sheet the smallest one, so the eye looks through six rims towards the light. Every
 * sheet throws its shadow inward onto the one behind it and catches the light on the rim of its
 * opening.
 *
 * Paper with depth (06.12.2026, artboard GlowPaper): depth comes first from the sheets
 * themselves. The deeper a sheet, the paler and closer to the light it is, the thinner its cut
 * edge and the shorter and tighter the shadow it throws; towards the eye the gap between two
 * sheets grows, and so do the shadows and the lit edge of each cut. A breath of the light's own
 * warmth lies over the deep sheets, and the light glows out over the third. Blur only adds a
 * breath: 2 on the deepest sheet, 1 and 0.6 on the next two, the three near sheets sharp; the far
 * motes are as soft as the deepest sheet. Under the shelf the paper darkens and calms down.
 *
 * The light and the three deepest sheets stand still. The three sheets nearest the eye drift a
 * little to the lower left and back, the nearest one furthest, which is what lets the eye read
 * their depth. Motes of light float up and fade, some deep in the well, some in front of the
 * paper. Nothing pulses.
 *
 * The first Glow was soft fields of color without a single edge. This one was drawn first in
 * Claude Design (artboards Glow, then GlowPaper). There the light core wanders a little too;
 * that is left out here.
 */
object Glow : Picture("glow", "Glow") {

    /** Where the light lies. Every opening is cut around this point. */
    private const val CX = 1300f
    private const val CY = 440f
    private const val TURN = 6.2831855f

    /** The seconds of one drift of the sheets, there and back. They all share them, only the reach differs. */
    private const val DRIFT = 64f

    /**
     * The opening of one sheet: a closed outline from a few waves around a circle, a little wider
     * than high. [dx] and [dy] say how far its sheet drifts.
     */
    private class Opening(val radius: Float, val squash: Float, val wobble: Float, val phase: Float, val dx: Float, val dy: Float) {
        /** How far the outline lies from the middle in the direction [a], before it is widened and flattened. */
        fun reach(a: Float) =
            radius * (1 + wobble * sin(3 * a + phase) + wobble * 0.6f * sin(5 * a + phase * 1.7f) + wobble * 0.35f * sin(8 * a + phase * 0.6f))

        fun outline() = Path().apply {
            for (i in 0..96) {
                val a = i / 96f * TURN
                val r = reach(a)
                val x = CX + r * cos(a) * 1.1f
                val y = CY + r * sin(a) * squash
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }

        /** How much of a dot of radius [r] at ([x], [y]) shows through the opening: all of it well inside, nothing once its middle is behind the paper. */
        fun shows(x: Float, y: Float, r: Float): Float {
            val u = (x - CX) / 1.1f
            val v = (y - CY) / squash
            return ((reach(atan2(v, u)) - hypot(u, v)) / (2 * r)).coerceIn(0f, 1f)
        }
    }

    /** From the deepest sheet to the one nearest the eye. */
    private val openings = listOf(
        Opening(140f, 0.96f, 0.050f, 0.4f, -5f, 3f), Opening(215f, 0.95f, 0.060f, 1.9f, -10f, 6f), Opening(300f, 0.94f, 0.066f, 3.3f, -16f, 9f),
        Opening(395f, 0.93f, 0.070f, 5.1f, -23f, 13f), Opening(505f, 0.92f, 0.072f, 0.9f, -31f, 18f), Opening(640f, 0.90f, 0.070f, 2.6f, -40f, 23f),
    )

    /** The TV affords three sheets of this size that move. The deeper ones would drift by a few pixels only, so they stand still in the ground. */
    private const val FIRST_MOVING = 3

    /** How soft each sheet is, from the deepest: only the three deep ones, mildly. */
    private val softness = floatArrayOf(Depth.FAR, 1f, 0.6f, 0f, 0f, 0f)

    /** How strong the breath of warmth is that lies over the sheets behind each one. */
    private val warmth = floatArrayOf(0f, 0.12f, 0.12f, 0.14f, 0f, 0f)

    /** The light itself: nearly white, with the tone of the hour in it. */
    private val core get() = mix(Color.WHITE, Look.wall1, if (Look.light) 0.82f else 0.74f)

    /** The warm light tone the deep sheets take on. */
    private val hot get() = mix(Look.wall1, core, 0.55f)

    /** How strongly the light glows out over the third sheet. */
    private val glare get() = when (Look.phase) {
        Phase.MORNING -> 0.38f
        Phase.DAY -> 0.34f
        Phase.EVENING -> 0.42f
        Phase.NIGHT -> 0.32f
    }

    override fun ground(canvas: Canvas) {
        val core = core
        val p = Wallpaper.fill()
        // The well: the light, the world's light tone around it, and far out the ground.
        p.shader = RadialGradient(
            CX, CY, 620f,
            intArrayOf(core, mix(Look.wall1, core, 0.55f), mix(Look.wall1, Look.wall2, 0.5f), mix(Look.wall2, Look.wallBase, if (Look.light) 0.45f else 0.60f)),
            floatArrayOf(0f, 0.13f, 0.34f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = RadialGradient(CX, CY, 300f, intArrayOf(core, alpha(core, 0.55f), alpha(core, 0f)), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(CX, CY, 300f, p)
        p.shader = null
        p.color = core
        p.maskFilter = BlurMaskFilter(10f, BlurMaskFilter.Blur.NORMAL)
        canvas.drawCircle(CX, CY, 64f, p)
        // The deep sheets, each soft as a whole. Only what the next sheet's opening shows of
        // each is ever seen, so its soft copy reaches no further.
        for (i in 0 until FIRST_MOVING) Depth.softly(canvas, room(i), softness[i]) { sheet(it, i) }
        calm(canvas)
    }

    /**
     * Towards the bottom, where the shelf lies, the paper darkens a little and calms down: the
     * color the nearest sheet has down there. Drawn over the ground and into each moving sheet,
     * clipped to its paper, instead of as a sheet of its own.
     */
    private fun calm(canvas: Canvas) {
        val near = mix(mix(Look.wall2, Look.wall3, 0.2f), if (Look.light) mix(Look.wallBase, Look.wall3, 0.82f) else mix(Look.wallBase, Look.wall3, 0.55f), 0.38f)
        val c = mix(near, if (Look.light) Look.wall3 else Color.BLACK, if (Look.light) 0.93f else 0.85f)
        val p = Wallpaper.fill()
        p.shader = LinearGradient(0f, 780f, 0f, 1080f, intArrayOf(alpha(c, 0f), alpha(c, 0.32f), alpha(c, 0.58f)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-200f, 760f, 2120f, 1280f, p)
    }

    override fun pieces(): List<Piece> {
        // One run of numbers for both swarms, the deep one first, as the design draws them.
        val dice = Dice(23)
        val deep = motes(dice, 26, 190f, 1f)
        val front = motes(dice, 18, 520f, 0f)
        val out = ArrayList<Piece>()
        // The deep motes float behind every sheet, as soft as the deepest. The deepest sheets are
        // part of the ground, so a mote is shown only while it is inside the smallest opening.
        out.add(swarm(deep, 53f, openings[0], Depth.FAR + 0.2f))
        for (i in FIRST_MOVING until openings.size) {
            val o = openings[i]
            out.add(
                Sheet(room(i), move = { t, m -> m.setTranslate(Scene.breath(t, DRIFT, o.dx), Scene.breath(t, DRIFT, o.dy)) }) {
                    sheet(it, i)
                    it.save()
                    it.clipPath(paper(o.outline()))
                    calm(it)
                    it.restore()
                },
            )
        }
        out.add(swarm(front, 38f, null, 0f))
        return out
    }

    /**
     * The place a moving sheet has to cover. Only the nearest one covers the whole screen. Every
     * other one is hidden by the next nearer sheet wherever that one is paper, so it needs to
     * reach no further than that sheet's opening, with room for the drift of the two against
     * each other and for the soft edge the glass makes of the nearer sheet.
     */
    private fun room(i: Int): RectF {
        val o = openings[i]
        // What the screen can show of this sheet while it drifts: it moves to the left and down, so it needs more at the right and above.
        val seen = RectF(-2f, -2f - o.dy, 1922f - o.dx, 1082f)
        if (i == openings.lastIndex) return seen
        val next = openings[i + 1]
        val at = RectF()
        next.outline().computeBounds(at, true)
        at.inset(-(-next.dx + 40f), -(next.dy + 40f))
        at.intersect(seen)
        return at
    }

    /** The paper of a sheet: everything but its opening. */
    private fun paper(hole: Path) = Path().apply {
        fillType = Path.FillType.EVEN_ODD
        addRect(-200f, -200f, 2120f, 1280f, Path.Direction.CW)
        addPath(hole)
    }

    /**
     * One sheet of paper with its opening: what lies over the sheets behind it (the light's glow,
     * a breath of warmth), its shadow on the sheet behind, the lit cut edge, its own gradient,
     * and the light on the rim.
     */
    private fun sheet(canvas: Canvas, i: Int) {
        val o = openings[i]
        val near = i / (openings.size - 1f)
        val core = core
        // Deep sheets stand in the light and take its color; the ones near the eye fall back into the ground.
        val lit = mix(mix(Look.wall1, core, 0.60f), Look.wall2, 1 - near * 0.55f)
        val ground = if (Look.light) mix(Look.wallBase, Look.wall3, 0.82f) else mix(Look.wallBase, Look.wall3, 0.55f)
        val body = mix(mix(Look.wall2, Look.wall3, 1 - near * 0.8f), ground, 1 - near * 0.62f)
        val rim = mix(core, lit, 0.65f)

        val hole = o.outline()
        val paper = paper(hole)
        val p = Wallpaper.fill()
        // The light glows out over the third sheet.
        if (i == 2) {
            p.shader = RadialGradient(
                CX, CY, 640f,
                intArrayOf(alpha(core, 0.95f * glare), alpha(core, 0.55f * glare), alpha(core, 0.12f * glare), alpha(core, 0f)),
                floatArrayOf(0f, 0.08f, 0.4f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(CX, CY, 640f, p)
        }
        // A breath of warmth over the sheets behind, clear inside the opening behind and full at this one's rim.
        if (warmth[i] > 0f) {
            val r = o.radius * 1.06f
            val clear = openings[i - 1].radius * 0.92f / r
            p.shader = RadialGradient(CX, CY, r, intArrayOf(alpha(hot, 0f), alpha(hot, warmth[i])), floatArrayOf(clear, 1f), Shader.TileMode.CLAMP).apply {
                setLocalMatrix(android.graphics.Matrix().apply { setScale(1.1f, 0.93f, CX, CY) })
            }
            canvas.drawRect(-200f, -200f, 2120f, 1280f, p)
        }
        // Two shadows, a wide soft one and a close one, both falling inward and away from the eye's
        // upper right. The gap between two sheets grows towards the eye, so the shadow grows too:
        // short and tight deep inside, long and wide in front.
        val wide = if (near < 0.3f) 18f else if (near < 0.7f) 26f else 34f
        Wallpaper.shadow(canvas, paper, -(5f + near * 19f), 4f + near * 14f, wide, Look.wallShadow * (0.55f + near * (if (Look.light) 0.8f else 0.45f)))
        Wallpaper.shadow(canvas, paper, -(2f + near * 5f), 1.5f + near * 4f, if (near < 0.5f) 3f else 10f, Look.wallShadow * 0.6f)
        // The cut edge of the paper, lit by the light in the opening: a hair deep inside, a clear band on the near sheets.
        p.shader = null
        p.color = mix(rim, body, 0.62f - near * 0.3f)
        canvas.save()
        canvas.translate(near * 2f, 1.5f + near * 8f)
        canvas.drawPath(paper, p)
        canvas.restore()
        p.shader = RadialGradient(
            CX, CY, o.radius * 2.3f,
            intArrayOf(mix(lit, body, 0.9f - near * 0.3f), body, mix(body, if (Look.light) Look.wall3 else Color.BLACK, if (Look.light) 0.86f else 0.70f)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawPath(paper, p)
        // The cut edge catches the light: a soft band of it, and a fine line on the edge itself.
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 14f - near * 6f
            color = alpha(rim, 0.34f - near * 0.2f)
            maskFilter = BlurMaskFilter(5f, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawPath(hole, edge)
        edge.maskFilter = null
        edge.strokeWidth = 2f
        edge.color = alpha(rim, 0.5f - near * 0.3f)
        canvas.drawPath(hole, edge)
    }

    private class Mote(val x: Float, val y: Float, val r: Float, val light: Float, val seconds: Float, val ahead: Float)

    /** The seconds in which a mote fades and comes back, and how far into that it starts: three kinds, so they never fade together. */
    private val fades = listOf(6f to 0f, 9f to 4f, 13f to 7f)

    private fun motes(dice: Dice, count: Int, spread: Float, grow: Float) = Array(count) { i ->
        val a = dice.next() * TURN
        val far = 40f + dice.next() * spread
        val (seconds, ahead) = fades[i % 3]
        Mote(CX + cos(a) * far * 1.2f, CY + sin(a) * far * 0.9f, 1.2f + grow + dice.next() * 2.6f, 0.3f + dice.next() * 0.6f, seconds, ahead)
    }

    /**
     * Motes that rise a little to the right and sink back, once every [seconds]. With a [window]
     * they show only inside it. Soft motes ([softness] above 0) are small gradients made once,
     * as a blur would cost too much in every frame.
     */
    private fun swarm(all: Array<Mote>, seconds: Float, window: Opening?, softness: Float): Live {
        val color = core
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        // A soft dot: its middle as bright as a blurred disc of its size, its edge half that, gone two deviations further out.
        val soft = if (softness <= 0f) null else all.map { mote ->
            val reach = mote.r + 2 * softness
            val peak = 1 - kotlin.math.exp(-mote.r * mote.r / (2 * softness * softness))
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(0f, 0f, reach, intArrayOf(alpha(color, peak), alpha(color, peak * 0.5f), alpha(color, 0f)), floatArrayOf(0f, mote.r / reach, 1f), Shader.TileMode.CLAMP)
            } to reach
        }
        return Live { canvas, t ->
            val dx = Scene.breath(t, seconds, 26f)
            val dy = Scene.breath(t, seconds, -58f)
            all.forEachIndexed { k, mote ->
                val x = mote.x + dx
                val y = mote.y + dy
                var shown = mote.light * (0.625f + 0.375f * cos(TURN * (t + mote.ahead) / mote.seconds))
                if (window != null) shown *= window.shows(x, y, mote.r)
                if (shown > 0.01f) {
                    if (soft == null) {
                        dot.color = alpha(color, shown)
                        canvas.drawCircle(x, y, mote.r, dot)
                    } else {
                        val (paint, reach) = soft[k]
                        paint.alpha = (shown * 255).toInt().coerceIn(0, 255)
                        canvas.save()
                        canvas.translate(x, y)
                        canvas.drawCircle(0f, 0f, reach, paint)
                        canvas.restore()
                    }
                }
            }
        }
    }
}
