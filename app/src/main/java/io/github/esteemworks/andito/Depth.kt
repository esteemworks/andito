package io.github.esteemworks.andito

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Depth in the pictures: paper with depth, as Leon chose it for all sixteen on 06.12.2026.
 *
 * A sharp sun against a blurred distance contradicts itself, and blur alone made Woods and Lisboa
 * look plain. So depth comes from three things, in this order of weight:
 * - Haze and color. The farther a plane, the more it takes on the air of the hour ([haze]): lighter,
 *   nearer the sky, lower in contrast, simpler in shape. The nearest planes keep their full color.
 * - The scenery itself. Things shrink with distance, there are more planes than two, framing pieces
 *   are cut by the bottom corners, and what stands on the ground casts a contact shadow under it.
 * - Mild blur, the least of the three. The farthest plane is about [FAR] soft, middle planes
 *   [MIDDLE] (0.6 to 1.3), near planes sharp. What lies behind a soft plane, a sun or moon disc,
 *   its rings, far clouds, is at least as soft as that plane, or it jumps forward. Glows stay soft.
 *   Every motif must still read when the picture is small.
 *
 * The light follows the hour: low on the left in the morning, high by day, low on the right in the
 * evening, the moon at night. In the light hours the clock is dark (#282828), and the darkest pixel
 * behind it ([CLOCK]) keeps at least 4.5 to 1 against it; the workbench writes that number for each
 * light of the day ([clockContrast]).
 *
 * Softness is given as the boards give it, as the standard deviation of a Gaussian blur in pixels
 * of the design, so a value can be taken over from a board as it stands. (The older [Wallpaper.shadow]
 * reads its number as a radius, which comes out about 0.6 as soft: shadows stay as they were.)
 *
 * All blur is paid once, while a picture is drawn, never per frame: a [Sheet] with softness is
 * blurred into its own bitmap ([Sheet.soft]), the ground is blurred as it is painted. What is drawn
 * per frame ([Live]) stays plain. Three ways, from cheapest to dearest:
 * - [soft] on a paint: one shape in one color or one gradient (a hill line, a sun disc, a ring).
 *   The platform blurs the shape's outline as it fills it, with no bitmap at all.
 * - [softly] around drawing code: a group of several colors that is soft as a whole, as a board's
 *   `<g filter>`. Painted into a bitmap of its own, blurred, put down, thrown away.
 * - [Sheet.soft]: a sheet that moves and is soft, blurred once into the sheet's bitmap. Its
 *   bitmap grows by [room] on every side, so keep [Sheet.at] tight.
 */
object Depth {
    /** How soft the farthest plane is, the softest of all. */
    const val FAR = 2f

    /** How soft a middle plane is; the boards use 0.6 to 1.3, by distance. */
    const val MIDDLE = 1f

    /** Where the clock stands, in the design: what lies behind it must keep the clock readable. */
    val CLOCK = RectF(90f, 34f, 560f, 330f)

    /** The clock's color in the light hours. */
    const val CLOCK_TEXT = 0xFF282828.toInt()

    /** The air of the hour, the color far things fade towards: half the hour's light tone, half the base. */
    val air: Int get() = mix(Look.wall4, Look.wallBase, 0.5f)

    /**
     * [color] as it looks at [distance]: 0 is near, as it is, 1 is lost in [air]. The boards' planes
     * lie at about 0.2 (framing pieces) to 0.8 (the farthest hill line) in the light hours, a
     * little less by night, when the air carries less light.
     */
    fun haze(color: Int, distance: Float, air: Int = this.air): Int = mix(air, color, distance.coerceIn(0f, 1f))

    /**
     * Makes everything [paint] fills or strokes [softness] soft at its edges: for one shape in one
     * color or gradient. The blur follows the canvas's scale, as the rest of the drawing does.
     * Below about half a pixel of the design the platform cannot blur, and it would not be seen.
     */
    fun soft(paint: Paint, softness: Float): Paint {
        // BlurMaskFilter turns its radius into sigma = 0.57735 * radius + 0.5; here it is turned back.
        paint.maskFilter = if (softness > 0.5f) BlurMaskFilter((softness - 0.5f) / 0.57735f, BlurMaskFilter.Blur.NORMAL) else null
        return paint
    }

    /** How far a blur of [softness] runs out past a shape, in pixels of the design: three deviations. */
    fun room(softness: Float): Float = if (softness > 0f) ceil(3 * softness) else 0f

    /**
     * What [draw] paints inside [area], made [softness] soft as a whole: the colors of a group
     * blur into each other and into the clear around them, as with a board's `<g filter>`. For the
     * ground and for the drawing of sheets, never per frame: it paints into a bitmap of its own at
     * the canvas's scale. Only for canvases backed by a bitmap, which is all a picture is drawn on.
     */
    fun softly(canvas: Canvas, area: RectF, softness: Float, draw: (Canvas) -> Unit) {
        if (softness <= 0f) return draw(canvas)
        val k = scaleOf(canvas)
        val room = room(softness)
        val at = RectF(area.left - room, area.top - room, area.right + room, area.bottom + room)
        val part = Wallpaper.part(at, k, softness, grain = false, draw = draw)
        canvas.drawBitmap(part, null, RectF(at.left, at.top, at.left + part.width / k, at.top + part.height / k), Paint(Paint.FILTER_BITMAP_FLAG))
        part.recycle()
    }

    /** Screen pixels per pixel of the design on [canvas]. */
    private fun scaleOf(canvas: Canvas): Float {
        val values = FloatArray(9)
        // Deprecated for the canvases of views, whose matrix starts somewhere up the hierarchy. A
        // picture is only ever drawn on a canvas of its own bitmap, where the matrix is the whole truth.
        @Suppress("DEPRECATION")
        canvas.matrix.getValues(values)
        return hypot(values[Matrix.MSCALE_X], values[Matrix.MSKEW_Y]).coerceAtLeast(0.01f)
    }

    /**
     * Blurs [bitmap] in place, [sigma] screen pixels soft, with what lies past its edges clear.
     * Three box blurs one after the other come close to a Gaussian, and each costs the same for
     * any width. The colors are weighted by how much of them is there, so a clear edge does not
     * turn dark. Works a line at a time, so it needs no second copy of a large sheet.
     */
    fun soften(bitmap: Bitmap, sigma: Float) {
        if (sigma < 0.3f) return
        val radii = boxes(sigma).filter { it > 0 }
        if (radii.isEmpty()) return
        val w = bitmap.width
        val h = bitmap.height
        val line = Line(maxOf(w, h))
        for (y in 0 until h) {
            bitmap.getPixels(line.pixels, 0, w, 0, y, w, 1)
            line.blur(w, radii)
            bitmap.setPixels(line.pixels, 0, w, 0, y, w, 1)
        }
        for (x in 0 until w) {
            bitmap.getPixels(line.pixels, 0, 1, x, 0, 1, h)
            line.blur(h, radii)
            bitmap.setPixels(line.pixels, 0, 1, x, 0, 1, h)
        }
    }

    /** The radii of three box blurs that together come closest to a Gaussian of [sigma] (after Kutskir). */
    private fun boxes(sigma: Float): IntArray {
        val ideal = sqrt(4 * sigma * sigma + 1)
        var lower = ideal.toInt()
        if (lower % 2 == 0) lower--
        val upper = lower + 2
        val m = ((12 * sigma * sigma - 3 * lower * lower - 12 * lower - 9) / (-4f * lower - 4)).roundToInt()
        return IntArray(3) { if (it < m) (lower - 1) / 2 else (upper - 1) / 2 }
    }

    /** One row or column of pixels with room to blur it, kept for all lines of a bitmap. */
    private class Line(size: Int) {
        val pixels = IntArray(size)
        private val a = IntArray(size)
        private val r = IntArray(size)
        private val g = IntArray(size)
        private val b = IntArray(size)
        private val spare = IntArray(size)

        fun blur(n: Int, radii: List<Int>) {
            // Weighted by alpha, all four on one scale: alpha * 255 and color * alpha.
            var any = false
            for (i in 0 until n) {
                val c = pixels[i]
                val there = c ushr 24
                if (there != 0) any = true
                a[i] = there * 255
                r[i] = Color.red(c) * there
                g[i] = Color.green(c) * there
                b[i] = Color.blue(c) * there
            }
            if (!any) return
            for (radius in radii) {
                box(a, n, radius)
                box(r, n, radius)
                box(g, n, radius)
                box(b, n, radius)
            }
            for (i in 0 until n) {
                val there = a[i]
                pixels[i] = if (there < 255) 0 else {
                    Color.argb(
                        (there / 255).coerceAtMost(255),
                        (255 * r[i] / there).coerceAtMost(255),
                        (255 * g[i] / there).coerceAtMost(255),
                        (255 * b[i] / there).coerceAtMost(255),
                    )
                }
            }
        }

        /** A box blur of [radius] along [v], with a running sum: past both ends lies nothing. */
        private fun box(v: IntArray, n: Int, radius: Int) {
            val width = 2 * radius + 1
            var sum = 0
            for (i in 0 until minOf(radius, n)) sum += v[i]
            for (i in 0 until n) {
                val incoming = i + radius
                if (incoming < n) sum += v[incoming]
                val outgoing = i - radius - 1
                if (outgoing >= 0) sum -= v[outgoing]
                spare[i] = (sum + width / 2) / width
            }
            System.arraycopy(spare, 0, v, 0, n)
        }
    }

    /**
     * How well the clock reads on [still], a picture drawn standing still at any size: the contrast
     * of its darkest pixel behind the clock against the dark clock of the light hours, as in WCAG.
     * For the workbench; at least 4.5 is the rule.
     */
    fun clockContrast(still: Bitmap): Float {
        val k = still.width / 1920f
        val left = (CLOCK.left * k).toInt()
        val top = (CLOCK.top * k).toInt()
        val w = (CLOCK.width() * k).toInt().coerceAtMost(still.width - left)
        val h = (CLOCK.height() * k).toInt().coerceAtMost(still.height - top)
        val pixels = IntArray(w * h)
        still.getPixels(pixels, 0, w, left, top, w, h)
        val darkest = pixels.minOf { luminance(it) }
        return (darkest + 0.05f) / (luminance(CLOCK_TEXT) + 0.05f)
    }

    private fun luminance(c: Int): Float {
        fun lin(v: Int): Float {
            val s = v / 255f
            return if (s <= 0.03928f) s / 12.92f else Math.pow(((s + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
        }
        return 0.2126f * lin(Color.red(c)) + 0.7152f * lin(Color.green(c)) + 0.0722f * lin(Color.blue(c))
    }
}
