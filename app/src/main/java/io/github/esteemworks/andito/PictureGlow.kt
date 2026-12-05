package io.github.esteemworks.andito

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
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
 * The light and the three deepest sheets stand still. The three sheets nearest the eye drift a
 * little to the lower left and back, the nearest one furthest, which is what lets the eye read
 * their depth. Motes of light float up and fade, some deep in the well, some in front of the
 * paper. Nothing pulses.
 *
 * The first Glow was soft fields of color without a single edge. This one was drawn first in
 * Claude Design. There the light core wanders a little too; that is left out here.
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

    /** The light itself: nearly white, with the tone of the hour in it. */
    private val core get() = mix(Color.WHITE, Look.wall1, if (Look.light) 0.82f else 0.74f)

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
        for (i in 0 until FIRST_MOVING) sheet(canvas, i)
    }

    override fun pieces(): List<Piece> {
        // One run of numbers for both swarms, the deep one first, as the design draws them.
        val dice = Dice(23)
        val deep = motes(dice, 26, 190f)
        val front = motes(dice, 18, 520f)
        val out = ArrayList<Piece>()
        // The deep motes float behind every sheet. The deepest sheets are part of the ground, so
        // a mote is shown only while it is inside the smallest opening.
        out.add(swarm(deep, 53f, openings[0]))
        for (i in FIRST_MOVING until openings.size) {
            val o = openings[i]
            out.add(Sheet(room(i), move = { t, m -> m.setTranslate(Scene.breath(t, DRIFT, o.dx), Scene.breath(t, DRIFT, o.dy)) }) { sheet(it, i) })
        }
        out.add(swarm(front, 38f, null))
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

    /** One sheet of paper with its opening: its shadow on the sheet behind, its own gradient, and the light on the rim. */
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
        val paper = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(-200f, -200f, 2120f, 1280f, Path.Direction.CW)
            addPath(hole)
        }
        // Two shadows, a wide soft one and a close one, both falling inward and away from the eye's upper right.
        Wallpaper.shadow(canvas, paper, -16f, 12f, 34f, Look.wallShadow * 0.75f)
        Wallpaper.shadow(canvas, paper, -5f, 4f, 10f, Look.wallShadow * 0.6f)
        val p = Wallpaper.fill()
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

    private fun motes(dice: Dice, count: Int, spread: Float) = Array(count) { i ->
        val a = dice.next() * TURN
        val far = 40f + dice.next() * spread
        val (seconds, ahead) = fades[i % 3]
        Mote(CX + cos(a) * far * 1.2f, CY + sin(a) * far * 0.9f, 1.2f + dice.next() * 2.6f, 0.3f + dice.next() * 0.6f, seconds, ahead)
    }

    /** Motes that rise a little to the right and sink back, once every [seconds]. With a [window] they show only inside it. */
    private fun swarm(all: Array<Mote>, seconds: Float, window: Opening?): Live {
        val color = core
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        return Live { canvas, t ->
            val dx = Scene.breath(t, seconds, 26f)
            val dy = Scene.breath(t, seconds, -58f)
            for (mote in all) {
                val x = mote.x + dx
                val y = mote.y + dy
                var shown = mote.light * (0.625f + 0.375f * cos(TURN * (t + mote.ahead) / mote.seconds))
                if (window != null) shown *= window.shows(x, y, mote.r)
                if (shown > 0.01f) {
                    dot.color = alpha(color, shown)
                    canvas.drawCircle(x, y, mote.r, dot)
                }
            }
        }
    }
}
