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
import kotlin.math.roundToInt

/**
 * Plain: the plain surface of the mode, almost white by day and almost black in the dark, as a
 * stack of five very large sheets of nearly the same grey, each a step nearer to the eye. Of a
 * sheet only its one long edge shows: by the soft shadow it throws on the sheet below, and by a
 * hair of light on the edge itself. A breath of the accent lies over all of them, so the glass
 * has something to hold.
 *
 * Paper with depth (06.12.2026, artboard PlainPaper): the depth comes from the stack itself. Each
 * sheet lies a little higher over the one below than the last, so its shadow falls longer, wider
 * and darker and the light on its edge is brighter. The two deepest sheets lie under a breath of
 * blur (2 and 0.9), the two upper ones stay sharp. Under the shelf the tone of the nearest sheet
 * settles over everything and calms it.
 *
 * The deepest sheet, on which the clock stands, and the first bow around the clock stand still.
 * The second bow and the nearest sheet shift by a few pixels along a slant, each in its own
 * time of more than a minute, so their shadows wander a little on the sheets below. The sheet
 * from the upper right corner stands still as well, but it lies on the second bow, so it is a
 * sheet of its own and not part of the ground.
 */
object Plain : Picture("plain", "Plain") {

    /**
     * One sheet: its one long edge, its whole outline, where its wide and its close shadow fall,
     * from where to where its own faint gradient runs, and how much of the hair of light its
     * edge gets.
     */
    private class Paper(
        val edge: Path, val rest: FloatArray,
        val wideX: Float, val wideY: Float, val closeX: Float, val closeY: Float,
        val run: FloatArray, val hair: Float,
    ) {
        /** The edge, and from its end on along the borders of the picture, well outside of what is seen. */
        val shape = Path(edge).apply {
            for (i in rest.indices step 2) lineTo(rest[i], rest[i + 1])
            close()
        }
    }

    private fun papers(): List<Paper> {
        val belowAndRight = floatArrayOf(-60f, 1140f, 1980f, 1140f, 1980f, -60f)
        return listOf(
            // Around the clock: from the top, right of it, in a wide bow down to the left edge below it.
            Paper(
                Path().apply {
                    moveTo(960f, -60f)
                    cubicTo(930f, 300f, 640f, 520f, -60f, 600f)
                },
                belowAndRight, -18f, -14f, -5f, -4f, floatArrayOf(300f, 300f, 1920f, 1080f), 1f,
            ),
            // The same bow again, further out, across the middle of the screen.
            Paper(
                Path().apply {
                    moveTo(1560f, -60f)
                    cubicTo(1420f, 380f, 900f, 640f, -60f, 850f)
                },
                belowAndRight, -18f, -14f, -5f, -4f, floatArrayOf(700f, 400f, 1920f, 1080f), 1f,
            ),
            // A sheet from the upper right corner. Its edge runs the other way and crosses the bow before it.
            Paper(
                Path().apply {
                    moveTo(1180f, -60f)
                    cubicTo(1300f, 180f, 1640f, 400f, 1980f, 470f)
                },
                floatArrayOf(1980f, -60f), -14f, 16f, -4f, 5f, floatArrayOf(1920f, 0f, 1300f, 300f), 0.6f,
            ),
            // The nearest sheet, from the right edge down to the left under the shelf. It lies over the corner sheet.
            Paper(
                Path().apply {
                    moveTo(1980f, 330f)
                    cubicTo(1650f, 520f, 1250f, 700f, 1050f, 780f)
                    cubicTo(850f, 860f, 600f, 1000f, 420f, 1140f)
                },
                floatArrayOf(1980f, 1140f), -16f, -16f, -4f, -5f, floatArrayOf(1200f, 600f, 1920f, 1080f), 1f,
            ),
        )
    }

    // The sheets step around the plain surface of the mode, [Look.PLAIN], by about one percent
    // of the way from black to white each. The deepest lies a little below it, the nearest above.
    private val step get() = if (Look.light) 0.0072f else 0.012f
    private val deepest get() = if (Look.light) -0.0115f else -0.0135f

    /** [Look.PLAIN], lighter or darker by this share of the way from black to white. */
    private fun grey(shift: Float): Int {
        fun part(value: Int) = (value + shift * 255f).roundToInt().coerceIn(0, 255)
        return Color.rgb(part(Color.red(Look.PLAIN)), part(Color.green(Look.PLAIN)), part(Color.blue(Look.PLAIN)))
    }

    /**
     * The breath of the accent: the light tone from the upper left, the deep tone from the right.
     * It fills whatever the canvas is cut to, also past the borders of the picture, because a
     * sheet that shifts shows a few pixels of what lies beyond them.
     */
    private fun breath(canvas: Canvas) {
        val paint = Wallpaper.fill()
        fun field(x: Float, y: Float, radius: Float, color: Int, strength: Float) {
            paint.shader = RadialGradient(
                1920f * x, 1080f * y, radius,
                intArrayOf(alpha(color, strength), alpha(color, strength * 0.5f), alpha(color, 0f)),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawPaint(paint)
        }
        field(0.12f, 0.08f, 1100f, Look.wall1, 0.22f)
        field(0.92f, 0.38f, 1200f, Look.wall3, 0.20f)
    }

    /**
     * How high each sheet lies over the one below it, from the bow around the clock to the
     * nearest: its shadows fall that much further, and the wide one wider and darker.
     */
    private val lift = floatArrayOf(0.55f, 0.8f, 1f, 1.4f)

    /** How soft each sheet's wide and close shadow is, as the artboard gives it (a spread, see [paper]). */
    private val wideBlur = floatArrayOf(20f, 36f, 36f, 50f)
    private val closeBlur = floatArrayOf(4f, 4f, 7f, 10f)

    /** How much of the hair of light each edge gets: the deeper the sheet, the less. */
    private val hairs = floatArrayOf(0.6f, 0.8f, 1f, 1f)

    /** Under the shelf, from y 780 down, the tone of the nearest sheet settles over everything. */
    private fun calm(canvas: Canvas, paint: Paint = Wallpaper.fill()) {
        val c = grey(deepest + 4 * step)
        paint.shader = LinearGradient(0f, 780f, 0f, 1080f, intArrayOf(alpha(c, 0f), alpha(c, 0.5f), alpha(c, 0.7f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-60f, 780f, 1980f, 1140f, paint)
    }

    override fun ground(canvas: Canvas) {
        val first = papers()[0]
        fun below(it: Canvas) {
            // The deepest sheet. The clock stands on it.
            it.drawColor(grey(deepest))
            breath(it)
            // The first bow never moves and nothing that moves lies behind it.
            paper(it, first, 0)
        }
        below(canvas)
        // The first bow lies under a breath of blur, the softest of the stack. Only along its
        // edge is there anything to soften, so only that band is drawn again, soft, over the
        // sharp picture; its blurred border fades into the same picture below it.
        val band = RectF()
        first.edge.computeBounds(band, true)
        band.inset(-16f, -16f)
        Depth.softly(canvas, band, Depth.FAR) { below(it) }
        calm(canvas)
    }

    override fun pieces(): List<Piece> {
        val papers = papers()
        return listOf(
            // The second bow covers nearly the whole screen. A few pixels more on every side,
            // so that its sheet still reaches the borders when it has shifted. It is 0.9 soft.
            // The calm lies on it cut to its outline: its shadow reaches below 780 only at the
            // far left edge.
            Sheet(RectF(-10f, -7f, 1930f, 1087f), move = { t, m -> m.setTranslate(Scene.swing(t, 73f, 7f), Scene.swing(t, 73f, 4f)) }, soft = 0.9f) {
                paper(it, papers[1], 1)
                it.save()
                it.clipPath(papers[1].shape)
                calm(it)
                it.restore()
            },
            // The corner sheet stands still. It is a sheet all the same: it lies on the second
            // bow, which moves, and drawn into the ground it would vanish under that bow.
            Sheet(RectF(1075f, 0f, 1920f, 580f)) { paper(it, papers[2], 2) },
            // The nearest sheet throws its long shadow down under the shelf. Drawn in a layer of
            // its own and calmed only where it painted, sheet and shadow come out as under one
            // calm laid over the whole stack.
            Sheet(RectF(290f, 215f, 1929f, 1088f), move = { t, m -> m.setTranslate(Scene.swing(t, 97f, -6f), Scene.swing(t, 97f, 5f)) }) {
                it.saveLayer(RectF(290f, 215f, 1929f, 1088f), null)
                paper(it, papers[3], 3)
                calm(it, Wallpaper.fill().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) })
                it.restore()
            },
        )
    }

    /** One sheet with its two shadows, its faint gradient, the breath of the accent on it and the light along its edge. */
    private fun paper(canvas: Canvas, it: Paper, index: Int) {
        // The design gives its blurs as a spread, Android wants a radius: about 1.7 times as much
        // for the wide shadow, 1.6 for the close one (36 became 61.5, 7 became 11).
        val up = lift[index]
        Wallpaper.shadow(canvas, it.shape, it.wideX * up, it.wideY * up, wideBlur[index] * 61.5f / 36f, Look.wallShadow * 0.9f * (0.75f + up * 0.3f))
        Wallpaper.shadow(canvas, it.shape, it.closeX * up, it.closeY * up, closeBlur[index] * 11f / 7f, Look.wallShadow * 0.55f)
        // Each sheet is one step lighter than the one below it, and runs by a little more than
        // half a step from lighter to darker across itself: enough to tell paper from a flat fill.
        val tone = deepest + (index + 1) * step
        val paint = Wallpaper.fill()
        paint.shader = LinearGradient(
            it.run[0], it.run[1], it.run[2], it.run[3],
            intArrayOf(grey(tone + step * 0.6f), grey(tone), grey(tone - step * 0.6f)), null, Shader.TileMode.CLAMP,
        )
        canvas.drawPath(it.shape, paint)

        canvas.save()
        canvas.clipPath(it.shape)
        breath(canvas)
        // The sheet lifts towards its edge: a wide soft band of light along it, strong on white
        // paper and hardly there on black, and on the edge itself a hair of light. The outline
        // cuts both, so only their inner half shows.
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 150f
            color = alpha(Color.WHITE, if (Look.light) 0.55f else 0.05f)
            maskFilter = BlurMaskFilter(68.5f, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawPath(it.edge, line)
        line.maskFilter = null
        line.strokeWidth = 4f
        line.color = alpha(Color.WHITE, (if (Look.light) 0.9f else 0.11f) * it.hair * hairs[index])
        canvas.drawPath(it.edge, line)
        canvas.restore()
    }
}
