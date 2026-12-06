package io.github.esteemworks.andito

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import java.nio.IntBuffer
import kotlin.math.ceil
import kotlin.math.exp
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
     * Paid while a picture is drawn, for whole planes of the screen at once, so it must be quick:
     * at first it took the Chromecast seconds for a picture (06.12.2026). The blur works on the
     * bitmap's own premultiplied pixels, two colors at once in one number, so a clear edge does
     * not turn dark and nothing has to be converted. From 1.5 on it is done on a copy at half the
     * size, a quarter of the work, and the copy is laid back with smoothing: half the size and
     * back blurs by itself, and only the rest of the softness is added, so the look stays the same.
     */
    fun soften(bitmap: Bitmap, sigma: Float) {
        if (sigma < 0.3f) return
        if (sigma < 1.5f) return gauss(bitmap, sigma)
        val w = (bitmap.width + 1) / 2
        val h = (bitmap.height + 1) / 2
        val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
        Canvas(small).apply { scale(0.5f, 0.5f) }.drawBitmap(bitmap, 0f, 0f, smooth)
        // Halving averages two by two, smoothing it back up spreads over two: together about
        // 0.96 of softness, in the screen's pixels. What is left is blurred at half the size.
        gauss(small, sqrt((sigma * sigma - HALVED).coerceAtLeast(0f)) / 2)
        bitmap.eraseColor(Color.TRANSPARENT)
        Canvas(bitmap).apply { scale(2f, 2f) }.drawBitmap(small, 0f, 0f, smooth)
        small.recycle()
    }

    /** The variance halving a picture and smoothing it back to its size adds: a 2 by 2 box, (4 - 1) / 12, and a tent of 2, 4 / 6. */
    private const val HALVED = 0.25f + 0.667f

    /**
     * A Gaussian blur of [sigma] pixels over [bitmap], along the rows and then along the columns.
     * Each pixel holds four channels of 8 bits; masked to two of them, 16 bits each, all four are
     * weighted with two multiplications. The weights add up to 256, so no channel spills into the
     * next. The columns are done a row at a time, which reads memory in order; the rows above are
     * overwritten by then, so as many of them as the blur reaches are kept as they were.
     */
    private fun gauss(bitmap: Bitmap, sigma: Float) {
        val weights = weights(sigma) ?: return
        val r = weights.size / 2
        val w = bitmap.width
        val h = bitmap.height
        val stride = bitmap.rowBytes / 4
        val px = IntArray(stride * h)
        bitmap.copyPixelsToBuffer(IntBuffer.wrap(px))
        val line = IntArray(w)
        for (y in 0 until h) {
            val o = y * stride
            System.arraycopy(px, o, line, 0, w)
            for (x in 0 until w) {
                var rb = ROUND
                var ag = ROUND
                for (i in maxOf(0, x - r)..minOf(w - 1, x + r)) {
                    val c = line[i]
                    val q = weights[i - x + r]
                    rb += (c and LANES) * q
                    ag += (c ushr 8 and LANES) * q
                }
                px[o + x] = (rb ushr 8 and LANES) or (ag and LANES.inv())
            }
        }
        val kept = Array(r + 1) { IntArray(w) }
        val rb = IntArray(w)
        val ag = IntArray(w)
        for (y in 0 until h) {
            System.arraycopy(px, y * stride, kept[y % (r + 1)], 0, w)
            rb.fill(ROUND)
            ag.fill(ROUND)
            for (j in maxOf(0, y - r)..minOf(h - 1, y + r)) {
                val q = weights[j - y + r]
                val from = if (j <= y) kept[j % (r + 1)] else px
                val o = if (j <= y) 0 else j * stride
                for (x in 0 until w) {
                    val c = from[o + x]
                    rb[x] += (c and LANES) * q
                    ag[x] += (c ushr 8 and LANES) * q
                }
            }
            val o = y * stride
            for (x in 0 until w) px[o + x] = (rb[x] ushr 8 and LANES) or (ag[x] and LANES.inv())
        }
        bitmap.copyPixelsFromBuffer(IntBuffer.wrap(px))
    }

    /** Two channels of a pixel, each with 8 bits of room above it. */
    private const val LANES = 0x00FF00FF

    /** Half of 256 in both lanes, so the weighted sums round instead of cutting off. */
    private const val ROUND = 0x00800080

    /** The weights of a Gaussian of [sigma], out of 256, as far out as they still count; null where it would change nothing. */
    private fun weights(sigma: Float): IntArray? {
        val reach = ceil(3 * sigma).toInt()
        val bell = FloatArray(reach + 1) { exp(-it * it / (2 * sigma * sigma)) }
        val all = bell[0] + 2 * (1..reach).sumOf { bell[it].toDouble() }.toFloat()
        val tail = (1..reach).map { (256 * bell[it] / all).roundToInt() }.takeWhile { it > 0 }
        if (tail.isEmpty()) return null
        val middle = 256 - 2 * tail.sum()
        return (tail.reversed() + middle + tail).toIntArray()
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
