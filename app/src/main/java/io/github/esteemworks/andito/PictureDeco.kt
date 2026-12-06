package io.github.esteemworks.andito

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.ComposeShader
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
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Deco: a pastel coast at dusk, after the art deco shores of Florida, researched before it was drawn
 * (18.11.2026). What the research found and what came of it: the colors of coral, pink, violet and cyan; art deco hotels with neon on
 * the beachfront; the long bridge of the keys over the water; palms, a speedboat, the sun low in
 * the sea. Its own color world is Neon, the picture works with every other world too.
 *
 * The sky, the sea, the far city, the bridge, the beach, the hotels and the trunks of the palms
 * stand still in the ground. The clouds drift. The tubes of neon hum and one of them flickers;
 * by day they are out. The sun's path glitters, the boat crosses with its wake, birds fly by,
 * and the fronds of the palms sway from their crowns.
 *
 * Paper with depth (06.12.2026, artboard CoastPaper): the depth comes mostly from the air and from
 * things shrinking along the shore. Down the beach to the left stand four smaller hotels and two
 * small palms, paler in the air, and a lifeguard hut sits on the sand with its shadow. Bands of
 * the horizon's air lie before and behind the long bridge. The light follows the hour, rising
 * half out of the sea on the left in the morning, high by day, sinking on the right at dusk, the
 * moon by night, as soft as downtown far off (2); the clouds are 1.6 soft, the bridge 1.2, the
 * small hotels and palms and the boat 0.6, the beach, the big hotels and the near palms sharp.
 * Under the shelf the sand settles over the feet of the palms.
 *
 * Drawn first in Claude Design (artboard Deco, file Coast.dc.html, then CoastPaper).
 */
object Deco : Picture("deco", "Deco") {

    private val night get() = Look.phase == Phase.NIGHT
    private val dark get() = !Look.light

    /** The second color of that coast: cyan, for the water near the shore and half the neon. */
    private val cyan get() = if (night) Color.rgb(40, 170, 190) else Color.rgb(64, 224, 208)

    private val sky0 get() = if (Look.light) mix(Look.wall3, Look.wallBase, 0.5f) else mix(Look.wall3, Look.wallBase, if (night) 0.4f else 0.75f)
    private val sky1 get() = if (Look.light) mix(Look.wall1, Look.wallBase, 0.6f) else mix(Look.wall2, Look.wall1, if (night) 0.3f else 0.6f)
    private val sky2 get() = if (Look.light) mix(cyan, Look.wallBase, 0.3f) else mix(Look.wall1, cyan, if (night) 0.6f else 0.75f)
    private val sun get() = if (night) 0xFFECEEFF.toInt() else mix(Color.WHITE, Look.wall1, if (Look.light) 0.6f else 0.45f)
    private val silhouette get() = if (Look.light) mix(Look.wall3, Color.BLACK, 0.72f) else mix(Look.wall3, Color.BLACK, if (night) 0.35f else 0.5f)

    private const val HORIZON = 600f

    /** Where the light stands at this hour and how large it is: half out of the sea on the left, high, half in the sea on the right, the moon. */
    private val place: FloatArray
        get() = when (Look.phase) {
            Phase.MORNING -> floatArrayOf(640f, 594f, 170f)
            Phase.DAY -> floatArrayOf(1010f, 236f, 112f)
            Phase.EVENING -> floatArrayOf(1060f, 594f, 190f)
            Phase.NIGHT -> floatArrayOf(980f, 250f, 96f)
        }

    /** The air of that coast, which the things far down the shore take on. */
    private val airC get() = mix(sky2, sky1, 0.5f)

    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    /** The sand, lighter at the water, deeper towards the shelf. */
    private fun sand() = LinearGradient(
        0f, 690f, 0f, 1080f,
        if (Look.light) mix(Color.WHITE, Look.wall1, 0.6f) else mix(Look.wall1, Look.wall3, if (night) 0.25f else 0.55f),
        if (Look.light) mix(Look.wall1, Look.wall3, 0.6f) else mix(Look.wall3, Color.BLACK, 0.6f),
        Shader.TileMode.CLAMP,
    )

    /** A band of the horizon's color between two layers, so they part: 160 high, 0 to 16 percent to 0. */
    private fun air(canvas: Canvas, top: Float, strength: Float) {
        val p = paint()
        p.shader = LinearGradient(0f, top, 0f, top + 160f, intArrayOf(alpha(sky2, 0f), alpha(sky2, 0.16f * strength), alpha(sky2, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, top, 1920f, top + 160f, p)
    }

    /**
     * Under the shelf the sand settles over the feet of the palms: its own gradient laid over
     * everything from y 790 down, fading in. With [paint] set to draw only where something lies,
     * it calms a sheet as it would be calmed under one calm laid over the whole picture.
     */
    private fun calm(canvas: Canvas, paint: Paint = paint()) {
        val fade = LinearGradient(0f, 790f, 0f, 1080f, intArrayOf(0x00FFFFFF, alpha(Color.WHITE, 0.85f), alpha(Color.WHITE, 0.92f)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        paint.shader = ComposeShader(sand(), fade, PorterDuff.Mode.DST_IN)
        canvas.drawRect(-40f, 790f, 1960f, 1120f, paint)
    }

    /** A sheet that reaches down under the shelf, calmed there only where it lies, its shadow included, in a layer of its own. */
    private fun calmed(canvas: Canvas, at: RectF, draw: (Canvas) -> Unit) {
        canvas.saveLayer(at, null)
        draw(canvas)
        calm(canvas, paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) })
        canvas.restore()
    }

    // ----- the ground -----

    override fun ground(canvas: Canvas) {
        val p = paint()
        p.shader = LinearGradient(0f, 0f, 0f, HORIZON, intArrayOf(sky0, sky1, sky2), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null
        if (night) stars(canvas)

        // The light of the hour, bright at the disc and falling away fast, the disc as soft as the
        // far shore: a sharp sun over a soft distance looked pasted on (06.12.2026).
        val (sx, sy, sr) = place
        val glow = if (night) 0.7f else 1f
        val halo = if (night) 470f else if (sy < 400f) 520f else 640f
        p.shader = RadialGradient(
            sx, sy, halo,
            intArrayOf(alpha(sun, glow * 0.95f), alpha(sun, glow * 0.55f), alpha(sun, glow * 0.12f), alpha(sun, 0f)),
            floatArrayOf(0f, 0.08f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, HORIZON, p)
        p.shader = null
        p.color = sun
        canvas.save()
        canvas.clipRect(0f, 0f, 1920f, HORIZON)
        canvas.drawCircle(sx, sy, sr, Depth.soft(p, Depth.FAR))
        canvas.restore()
        p.maskFilter = null

        // Downtown, far and pale, low on the left horizon.
        val city = Path()
        city.moveTo(60f, HORIZON)
        var x = 60f
        for ((w, h) in listOf(30f to 60f, 22f to 96f, 40f to 72f, 18f to 128f, 34f to 84f, 26f to 150f, 44f to 64f, 20f to 110f, 36f to 88f, 28f to 70f, 48f to 46f, 24f to 58f)) {
            city.lineTo(x, HORIZON - h)
            city.lineTo(x + w, HORIZON - h)
            city.lineTo(x + w, HORIZON)
            x += w + 3f
        }
        city.close()
        p.color = mix(Look.wall3, sky2, if (Look.light) 0.35f else 0.5f)
        canvas.drawPath(city, Depth.soft(p, Depth.FAR))
        p.maskFilter = null

        // The sea, cyan near the horizon, deep towards the shore.
        val sea0 = mix(cyan, sky2, if (Look.light) 0.55f else 0.45f)
        val sea1 = if (Look.light) mix(cyan, Look.wall3, 0.5f) else mix(Look.wall3, cyan, if (night) 0.8f else 0.6f)
        p.shader = LinearGradient(0f, HORIZON, 0f, 1080f, sea0, sea1, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, HORIZON, 1920f, 1080f, p)
        p.shader = null
        p.color = alpha(sun, 0.5f)
        canvas.drawRect(0f, HORIZON - 2f, 1920f, HORIZON + 1f, p)
        air(canvas, 510f, 1f)

        // The long bridge of the keys: a thin deck on piers, from the city out over the water.
        val bridge = Path()
        fun deck(t: Float) = floatArrayOf(520f + t * 620f, 586f + t * 6f)
        val a = deck(0f)
        val b = deck(1f)
        bridge.moveTo(a[0], a[1]); bridge.lineTo(b[0], b[1]); bridge.lineTo(b[0], b[1] + 6f); bridge.lineTo(a[0], a[1] + 9f); bridge.close()
        for (k in 0..18) {
            val d = deck(k / 18f)
            bridge.addRect(d[0] - 2f, d[1] + 6f, d[0] + 2f, d[1] + 15f, Path.Direction.CW)
        }
        // The bridge is 1.2 soft, a little less than the far shore: as a thin motif it would vanish.
        Wallpaper.shadow(canvas, bridge, 0f, 8f, 6f, Look.wallShadow * 0.7f)
        p.color = mix(Look.wall3, sky1, if (Look.light) 0.5f else 0.65f)
        canvas.drawPath(bridge, Depth.soft(p, 1.2f))
        p.maskFilter = null
        air(canvas, 560f, 0.8f)

        // The beach in front, with the promenade at its back, a line of foam and a fainter one.
        p.shader = sand()
        canvas.drawPath(beach, p)
        p.shader = null
        val foam = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND
            color = alpha(mix(Color.WHITE, cyan, 0.7f), 0.7f)
        }
        canvas.drawPath(Path().apply { moveTo(-40f, 702f); cubicTo(300f, 692f, 700f, 706f, 1060f, 718f) }, foam)
        foam.strokeWidth = 2.5f
        foam.color = alpha(mix(Color.WHITE, cyan, 0.7f), 0.45f)
        canvas.drawPath(Path().apply { moveTo(-40f, 712f); cubicTo(300f, 703f, 700f, 716f, 1060f, 728f) }, foam)

        for (hotel in hotels()) drawHotel(canvas, hotel)
        calm(canvas)
        // The trunks are sheets of their own, not drawn here: the boat crosses behind them. Drawn
        // into the ground, the boat went in front of the palms (18.11.2026). So do the small
        // hotels and the hut down the shore.
    }

    private val beach = Path().apply {
        moveTo(-40f, 700f)
        cubicTo(300f, 690f, 700f, 704f, 1060f, 716f)
        lineTo(1960f, 716f); lineTo(1960f, 1120f); lineTo(-40f, 1120f); close()
    }

    private fun stars(canvas: Canvas) {
        val dice = Dice(41)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 60) {
            val x = dice.next() * 1920f
            val y = dice.next() * 420f
            val r = 0.8f + dice.next() * 1.6f
            p.color = alpha(0xFFECEEFF.toInt(), 0.3f + dice.next() * 0.6f)
            canvas.drawCircle(x, y, r, p)
        }
    }

    // ----- the hotels -----

    /** A hotel: its outline, the shaded side, the ledges, the windows, and the tube of neon along its top. */
    private class Hotel(val body: Path, val side: Path, val ledges: Path, val windows: Path, val neon: Path, val fill: Int, val tube: Int, val glow: Int, val hums: Boolean)

    private fun pastel(c: Int) = when {
        Look.light -> mix(Color.WHITE, c, 0.62f)
        night -> mix(c, Look.wall3, 0.35f)
        else -> mix(c, Look.wall3, 0.62f)
    }

    private val tones get() = intArrayOf(Look.wall1, cyan, mix(Look.wall1, Look.wall3, 0.4f))

    private fun hotels(): List<Hotel> {
        val tones = tones
        val neonPink = mix(Look.wall2, Color.WHITE, 0.7f)
        val neonCyan = mix(cyan, Color.WHITE, 0.75f)
        val bottom = 716f
        // Left edge, width, top, pastel, and which kind of front: a fin, a round corner, portholes.
        val defs = listOf(floatArrayOf(1180f, 250f, 430f, 0f, 0f), floatArrayOf(1440f, 220f, 400f, 1f, 1f), floatArrayOf(1672f, 280f, 450f, 2f, 2f))
        return defs.mapIndexed { i, d ->
            val hx = d[0]
            val hw = d[1]
            val top = d[2]
            val kind = d[4].toInt()
            val body = Path()
            val neon = Path()
            when (kind) {
                1 -> {
                    val r = 70f
                    body.moveTo(hx, bottom); body.lineTo(hx, top + r)
                    body.arcTo(RectF(hx, top, hx + 2 * r, top + 2 * r), 180f, 90f)
                    body.lineTo(hx + hw, top); body.lineTo(hx + hw, bottom); body.close()
                    neon.moveTo(hx + 6f, top + r + 4f)
                    neon.arcTo(RectF(hx + 6f, top + 6f, hx + 6f + 2 * (r - 6f), top + 6f + 2 * (r - 6f)), 180f, 90f)
                    neon.lineTo(hx + hw - 8f, top + 6f)
                }
                0 -> {
                    val fx = hx + hw * 0.5f - 16f
                    body.moveTo(hx, bottom); body.lineTo(hx, top); body.lineTo(fx, top); body.lineTo(fx, top - 110f)
                    body.lineTo(fx + 32f, top - 110f); body.lineTo(fx + 32f, top); body.lineTo(hx + hw, top); body.lineTo(hx + hw, bottom); body.close()
                    neon.moveTo(fx + 16f, top - 96f); neon.lineTo(fx + 16f, top + 40f)
                    neon.moveTo(hx + 8f, top + 8f); neon.lineTo(fx - 6f, top + 8f)
                    neon.moveTo(fx + 38f, top + 8f); neon.lineTo(hx + hw - 8f, top + 8f)
                }
                else -> {
                    body.moveTo(hx, bottom); body.lineTo(hx, top + 20f); body.lineTo(hx + 20f, top); body.lineTo(hx + hw - 20f, top)
                    body.lineTo(hx + hw, top + 20f); body.lineTo(hx + hw, bottom); body.close()
                    neon.moveTo(hx + 10f, top + 24f); neon.lineTo(hx + 24f, top + 10f); neon.lineTo(hx + hw - 24f, top + 10f); neon.lineTo(hx + hw - 10f, top + 24f)
                }
            }
            val side = Path().apply { addRect(hx, top + 40f, hx + 16f, bottom, Path.Direction.CW) }
            // Ledges: thin bands across the front, the eyebrows over the windows.
            val ledges = Path()
            val windows = Path()
            var y = top + 50f
            while (y < bottom - 40f) {
                ledges.addRect(hx + 6f, y, hx + hw - 6f, y + 5f, Path.Direction.CW)
                var wx = hx + 26f
                while (wx < hx + hw - 30f) {
                    if (kind == 2) windows.addCircle(wx + 11f, y + 25f, 11f, Path.Direction.CW)
                    else windows.addRoundRect(wx, y + 12f, wx + 22f, y + 38f, 3f, 3f, Path.Direction.CW)
                    wx += if (kind == 2) 44f else 38f
                }
                y += 46f
            }
            Hotel(body, side, ledges, windows, neon, pastel(tones[d[3].toInt()]), if (i == 1) neonPink else neonCyan, if (i == 1) Look.wall2 else cyan, i % 2 == 0)
        }
    }

    private fun drawHotel(canvas: Canvas, h: Hotel) {
        Wallpaper.shadow(canvas, h.body, -16f, 10f, 12f, Look.wallShadow * 0.9f)
        val p = paint()
        p.color = h.fill
        canvas.drawPath(h.body, p)
        p.color = mix(h.fill, Color.BLACK, 0.82f)
        canvas.drawPath(h.side, p)
        p.color = mix(h.fill, Color.WHITE, if (Look.light) 0.6f else 0.8f)
        canvas.drawPath(h.ledges, p)
        p.color = if (Look.light) alpha(mix(Look.wall3, Color.WHITE, 0.45f), 0.55f) else alpha(mix(sun, Look.wall1, 0.6f), 0.85f)
        canvas.drawPath(h.windows, p)
    }

    /**
     * Down the shore, where the beach runs away to the left: four smaller hotels, simpler and
     * taking on the air the farther they stand, 0.6 soft; a lifeguard hut on the sand with its
     * shadow; and the trunks of the two small palms. One sheet that stands still: the boat
     * passes behind all of it.
     */
    private fun drawShore(canvas: Canvas, small: List<Palm>) {
        val air = airC
        val bottom = 712f
        val p = Depth.soft(paint(), 0.6f)
        // Left edge, width, top, pastel, and how much of the air it has taken on.
        for (d in listOf(floatArrayOf(838f, 64f, 610f, 2f, 0.5f), floatArrayOf(908f, 84f, 584f, 0f, 0.42f), floatArrayOf(1000f, 96f, 560f, 1f, 0.34f), floatArrayOf(1102f, 70f, 596f, 2f, 0.3f))) {
            val hx = d[0]
            val hw = d[1]
            val top = d[2]
            val base = mix(pastel(tones[d[3].toInt()]), air, 1 - d[4])
            p.color = base
            canvas.drawRect(hx, top, hx + hw, bottom, p)
            p.color = mix(base, Color.BLACK, 0.86f)
            canvas.drawRect(hx, top + 16f, hx + 7f, bottom, p)
            val ledges = Path()
            val windows = Path()
            var y = top + 18f
            while (y < bottom - 14f) {
                ledges.addRect(hx + 3f, y, hx + hw - 3f, y + 2.5f, Path.Direction.CW)
                var wx = hx + 10f
                while (wx < hx + hw - 12f) {
                    windows.addRoundRect(wx, y + 6f, wx + 8f, y + 15f, 1f, 1f, Path.Direction.CW)
                    wx += 16f
                }
                y += 20f
            }
            p.color = mix(base, Color.WHITE, 0.7f)
            canvas.drawPath(ledges, p)
            p.color = if (Look.light) alpha(mix(mix(Look.wall3, Color.WHITE, 0.45f), air, 0.6f), 0.5f) else alpha(mix(sun, Look.wall1, 0.6f), 0.7f)
            canvas.drawPath(windows, p)
        }

        // The lifeguard hut, on stilts, with a striped cabin and a little roof.
        canvas.save()
        canvas.translate(560f, 752f)
        Wallpaper.shadow(canvas, Path().apply { addOval(14f - 62f, 2f - 7f, 14f + 62f, 2f + 7f, Path.Direction.CW) }, 0f, 0f, 6f, Look.wallShadow * 1.3f)
        val wood = mix(silhouette, Look.wall3, 0.85f)
        val band = if (Look.light) mix(cyan, Color.WHITE, 0.7f) else mix(cyan, Look.wall3, 0.55f)
        canvas.drawPath(Path().apply { moveTo(-30f, 0f); lineTo(-26f, -40f); moveTo(30f, 0f); lineTo(26f, -40f); moveTo(-4f, 0f); lineTo(-2f, -40f) }, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5f
            strokeCap = Paint.Cap.ROUND
            color = wood
        })
        val q = paint()
        q.color = wood
        canvas.drawRect(-60f, -38f, 46f, -30f, q)
        q.color = if (Look.light) mix(Color.WHITE, Look.wall1, 0.7f) else mix(Look.wall1, Look.wall3, 0.5f)
        canvas.drawRect(-34f, -86f, 34f, -38f, q)
        q.color = band
        canvas.drawRect(-34f, -72f, 34f, -64f, q)
        canvas.drawPath(Path().apply { moveTo(-44f, -84f); lineTo(0f, -104f); lineTo(44f, -84f); close() }, q)
        q.color = mix(Look.wall3, Color.BLACK, 0.55f)
        canvas.drawRect(-22f, -60f, 0f, -46f, q)
        q.color = alpha(Color.BLACK, 0.12f)
        canvas.drawRect(18f, -86f, 34f, -38f, q)
        canvas.restore()

        for (palm in small) drawTrunk(canvas, palm)
    }

    /** The tubes of one group of hotels, with their glow: drawn into a sheet, so the glow is blurred once. */
    private fun drawNeon(canvas: Canvas, hums: Boolean) {
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 10f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            maskFilter = BlurMaskFilter(7f, BlurMaskFilter.Blur.NORMAL)
        }
        val tube = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        for (h in hotels()) {
            if (h.hums != hums) continue
            glow.color = h.glow
            canvas.drawPath(h.neon, glow)
            tube.color = h.tube
            canvas.drawPath(h.neon, tube)
        }
    }

    // ----- the palms -----

    /**
     * A palm: its trunk, the rings on it, its fronds and their ribs, the crown they sway from, and
     * how near it stands (1 on the beach in front, less down the shore, where it takes on the air).
     */
    private class Palm(val trunk: Path, val rings: Path, val fronds: Path, val ribs: Path, val cx: Float, val cy: Float, val seconds: Float, val near: Float)

    /** The three palms in front, then the two small ones down the shore. */
    private fun palms(): List<Palm> {
        val dice = Dice(7)
        // Base, crown, how the trunk bends, the length of the fronds, the seconds of one sway, how near.
        val defs = listOf(
            floatArrayOf(1120f, 980f, 1060f, 330f, -50f, 210f, 7f, 1f),
            floatArrayOf(1890f, 990f, 1860f, 380f, 40f, 200f, 8.5f, 1f),
            floatArrayOf(300f, 980f, 420f, 545f, 110f, 160f, 6.4f, 1f),
            floatArrayOf(790f, 714f, 776f, 560f, -12f, 74f, 7.6f, 0.55f),
            floatArrayOf(700f, 708f, 694f, 620f, 8f, 42f, 6.8f, 0.38f),
        )
        return defs.map { d ->
            val bx = d[0]; val by = d[1]; val cx = d[2]; val cy = d[3]; val bend = d[4]; val len = d[5]; val near = d[7]
            // A small palm is a smaller palm: its trunk and its blades narrow with its fronds.
            val thin = if (near < 1f) len / 190f else 1f
            val mx = (bx + cx) / 2 + bend
            val my = (by + cy) / 2
            fun pt(t: Float) = floatArrayOf(
                (1 - t) * (1 - t) * bx + 2 * (1 - t) * t * mx + t * t * cx,
                (1 - t) * (1 - t) * by + 2 * (1 - t) * t * my + t * t * cy,
            )
            val left = ArrayList<FloatArray>()
            val right = ArrayList<FloatArray>()
            val rings = Path()
            for (k in 0..24) {
                val t = k / 24f
                val a = pt(t)
                val b = pt((t + 0.01f).coerceAtMost(1f))
                val dx = b[0] - a[0]
                val dy = b[1] - a[1]
                val n = hypot(dx, dy).takeIf { it > 0f } ?: 1f
                val w = (22f - t * 11f) * thin
                val nx = -dy / n * w / 2
                val ny = dx / n * w / 2
                left.add(floatArrayOf(a[0] + nx, a[1] + ny))
                right.add(0, floatArrayOf(a[0] - nx, a[1] - ny))
                if (near >= 1f && k % 2 == 1 && k < 23) {
                    rings.moveTo(a[0] + nx * 0.9f, a[1] + ny * 0.9f)
                    rings.lineTo(a[0] - nx * 0.9f, a[1] - ny * 0.9f)
                }
            }
            val trunk = Path()
            (left + right).forEachIndexed { i, q -> if (i == 0) trunk.moveTo(q[0], q[1]) else trunk.lineTo(q[0], q[1]) }
            trunk.close()
            // Fronds: blades that arc out and droop, their edges cut into leaflets.
            val fronds = Path()
            val ribs = Path()
            for (k in 0 until 9) {
                val ang = -170f + k * 20f + (dice.next() - 0.5f) * 10f
                val a = ang * PI.toFloat() / 180f
                val l2 = len * (0.8f + dice.next() * 0.35f)
                val droop = l2 * (0.35f + abs(cos(a)) * 0.5f)
                fun at(t: Float) = floatArrayOf(cx + cos(a) * l2 * t, cy + sin(a) * l2 * t + droop * t * t)
                val up = ArrayList<FloatArray>()
                val down = ArrayList<FloatArray>()
                if (near >= 1f) ribs.moveTo(cx, cy)
                for (s in 1..14) {
                    val t = s / 14f
                    val q = at(t)
                    val q0 = at(t - 0.01f)
                    val dx = q[0] - q0[0]
                    val dy = q[1] - q0[1]
                    val m = hypot(dx, dy).takeIf { it > 0f } ?: 1f
                    val wide = sin(PI.toFloat() * (t * 1.15f).coerceAtMost(1f)) * 26f * thin * (if (s % 2 == 1) 1f else 0.55f)
                    up.add(floatArrayOf(q[0] - dy / m * wide, q[1] + dx / m * wide))
                    down.add(0, floatArrayOf(q[0] + dy / m * wide, q[1] - dx / m * wide))
                    if (near >= 1f) ribs.lineTo(q[0], q[1])
                }
                fronds.moveTo(cx, cy)
                for (q in up + down) fronds.lineTo(q[0], q[1])
                fronds.close()
            }
            Palm(trunk, rings, fronds, ribs, cx, cy, d[6], near)
        }
    }

    /** How soft a palm is: the small ones down the shore 0.6, those in front sharp. */
    private fun soft(palm: Palm) = if (palm.near < 1f) 0.6f else 0f

    private fun drawTrunk(canvas: Canvas, palm: Palm) {
        Wallpaper.shadow(canvas, palm.trunk, 14f, 10f, 6f, Look.wallShadow * 0.9f)
        val p = Depth.soft(paint(), soft(palm))
        p.color = mix(mix(silhouette, Look.wall3, 0.85f), airC, palm.near)
        canvas.drawPath(palm.trunk, p)
        canvas.drawPath(palm.rings, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND
            color = mix(silhouette, Color.WHITE, 0.82f)
        })
    }

    private fun drawFronds(canvas: Canvas, palm: Palm) {
        Wallpaper.shadow(canvas, palm.fronds, 16f, 14f, 6f, Look.wallShadow * 0.9f)
        val p = Depth.soft(paint(), soft(palm))
        p.color = mix(silhouette, airC, palm.near)
        canvas.drawPath(palm.fronds, p)
        canvas.drawPath(palm.ribs, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND
            color = mix(silhouette, sky2, 0.75f)
        })
    }

    // ----- clouds -----

    private fun cloudPath(x: Float, y: Float, w: Float, h: Float) = Path().apply {
        moveTo(x, y + h)
        cubicTo(x - h, y + h, x - h * 0.6f, y - h * 0.2f, x + w * 0.12f, y)
        cubicTo(x + w * 0.2f, y - h * 0.9f, x + w * 0.42f, y - h * 0.9f, x + w * 0.5f, y - h * 0.15f)
        cubicTo(x + w * 0.62f, y - h * 0.7f, x + w * 0.86f, y - h * 0.5f, x + w * 0.9f, y)
        cubicTo(x + w + h * 0.6f, y, x + w + h * 0.5f, y + h, x + w, y + h)
        close()
    }

    private fun underPath(x: Float, y: Float, w: Float, h: Float) = Path().apply {
        moveTo(x - h * 0.3f, y + h * 0.62f)
        cubicTo(x + w * 0.3f, y + h * 0.4f, x + w * 0.7f, y + h * 0.4f, x + w + h * 0.35f, y + h * 0.62f)
        lineTo(x + w, y + h); lineTo(x, y + h); close()
    }

    private fun drawClouds(canvas: Canvas) {
        val body = if (Look.light) mix(Color.WHITE, Look.wall1, 0.7f) else mix(Look.wall3, Look.wall2, if (night) 0.75f else 0.5f)
        val lit = if (Look.light) mix(Color.WHITE, Look.wall4, 0.5f) else mix(Look.wall1, sun, if (night) 0.3f else 0.5f)
        val p = paint()
        for (c in listOf(floatArrayOf(560f, 380f, 360f, 34f), floatArrayOf(900f, 260f, 280f, 30f))) {
            val shape = cloudPath(c[0], c[1], c[2], c[3])
            Wallpaper.shadow(canvas, shape, 0f, 14f, 12f, Look.wallShadow * 0.6f)
            // A fine rim of light along the top, and the body a little warmer towards its foot, as
            // the clouds of Skyline. The pale band along the foot looked odd (19.11.2026).
            p.shader = null
            p.color = mix(lit, body, 0.55f)
            canvas.drawPath(shape, p)
            val b = RectF()
            shape.computeBounds(b, true)
            p.shader = LinearGradient(0f, b.top, 0f, b.bottom, body, mix(lit, body, 0.3f), Shader.TileMode.CLAMP)
            canvas.save()
            canvas.translate(0f, 3f)
            canvas.drawPath(shape, p)
            canvas.restore()
            p.shader = null
        }
    }

    // ----- the pieces -----

    override fun pieces(): List<Piece> {
        val out = ArrayList<Piece>()
        // The clouds are 1.6 soft, as a whole sheet.
        out.add(Sheet(RectF(480f, 180f, 1260f, 470f), move = { t, m -> m.setTranslate(Scene.breath(t, 100f, 70f), 0f) }, soft = 1.6f) { drawClouds(it) })
        out.add(glints())
        out.add(boat())
        val (near, small) = palms().partition { it.near >= 1f }
        out.add(Sheet(RectF(470f, 548f, 1180f, 776f)) { drawShore(it, small) })
        // The neon: humming on two hotels, flickering now and then on the third. Out by day.
        val neonAt = RectF(1150f, 290f, 1960f, 520f)
        out.add(Sheet(neonAt, shine = { t -> if (Look.light) 0.18f else 0.82f + 0.18f * (1 + cos(2 * PI.toFloat() * t / 6f)) / 2 }) { drawNeon(it, true) })
        out.add(Sheet(neonAt, shine = { t -> if (Look.light) 0.18f else flicker(t) }) { drawNeon(it, false) })
        for (palm in near + small) {
            if (palm.near >= 1f) {
                val trunkAt = RectF()
                palm.trunk.computeBounds(trunkAt, true)
                val at = RectF(trunkAt.left - 10f, trunkAt.top - 10f, trunkAt.right + 30f, minOf(trunkAt.bottom + 30f, 1080f))
                out.add(Sheet(at) { calmed(it, at) { c -> drawTrunk(c, palm) } })
            }
            val b = RectF()
            palm.fronds.computeBounds(b, true)
            out.add(
                Sheet(RectF(b.left - 30f, b.top - 30f, b.right + 50f, b.bottom + 50f), move = { t, m -> m.setRotate(Scene.swing(t, palm.seconds, 1.6f), palm.cx, palm.cy) }) {
                    drawFronds(it, palm)
                },
            )
        }
        // The birds last, in front of every sheet: placed before the neon, they flew behind its
        // tubes (18.11.2026).
        out.add(
            flock(
                listOf(Bird(0f, 0f, 16f), Bird(46f, -24f, 12f, 0.84f, 4.7f)),
                silhouette, 54f, 9f, fromX = -120f, fromY = 440f, toX = 2040f, toY = 400f,
            ),
        )
        return out
    }

    /** A tube that is on, and twice in nine seconds stutters. */
    private fun flicker(t: Float): Float {
        val at = ((t + 2f) / 9f) % 1f
        return when {
            at in 0.61f..0.62f -> 0.35f
            at in 0.635f..0.65f -> 0.4f
            else -> 1f
        }
    }

    /**
     * The sun's path on the water below where the light stands: short strokes in three groups that
     * come and go. Only on the water, left of the hotels: the artboard draws the beach and the
     * hotels over the strokes, and where the light stands far right they would run onto both.
     */
    private fun glints(): Live {
        val dice = Dice(19)
        val sx = place[0]
        val rows = Array(3) { ArrayList<FloatArray>() }
        for (row in 0 until 14) {
            val y = 610f + row * 6f + row * row * 0.3f
            val half = (if (night) 50f else 130f) * (1 - row / 18f) * (0.6f + dice.next() * 0.5f)
            val off = (dice.next() - 0.5f) * 30f
            rows[row % 3].add(floatArrayOf(sx + off - half, y, sx + off + half, 4f - row * 0.2f))
        }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        val color = mix(sun, Color.WHITE, 0.6f)
        val strength = if (Look.light) 0.8f else 0.65f
        val periods = floatArrayOf(3.2f, 4.1f, 2.7f)
        val ahead = floatArrayOf(0f, 1.3f, 2.1f)
        return Live { canvas, t ->
            canvas.save()
            canvas.clipRect(0f, HORIZON, 1180f, 760f)
            canvas.clipOutPath(beach)
            for (g in 0 until 3) {
                val shown = 0.25f + 0.75f * (1 + cos(2 * PI.toFloat() * (t + ahead[g]) / periods[g])) / 2
                line.color = alpha(color, strength * shown)
                for (l in rows[g]) {
                    line.strokeWidth = l[3]
                    canvas.drawLine(l[0], l[1], l[2], l[1], line)
                }
            }
            canvas.restore()
        }
    }

    /**
     * A speedboat crossing the water from left to right, its wake behind it and its shadow on the
     * water. A sheet that is carried across rather than a thing drawn anew, so it can be 0.6 soft
     * as the artboard has it, paid once.
     */
    private fun boat(): Sheet {
        val hull = Path().apply { moveTo(292f, 652f); lineTo(372f, 652f); cubicTo(384f, 652f, 392f, 656f, 398f, 662f); lineTo(300f, 666f); close() }
        val cabin = Path().apply { moveTo(318f, 652f); lineTo(330f, 640f); lineTo(352f, 640f); lineTo(356f, 652f); close() }
        val wake = Path().apply {
            moveTo(300f, 660f); cubicTo(220f, 657f, 120f, 654f, 20f, 660f)
            moveTo(300f, 666f); cubicTo(210f, 670f, 110f, 676f, 10f, 680f)
        }
        val seconds = 70f
        return Sheet(
            RectF(4f, 632f, 420f, 690f),
            // From beyond the left edge to just before the hotels, then again from the left.
            move = { t, m -> m.setTranslate(-420f + ((t / seconds) % 1f) * 1100f, 0f) },
            // It fades in at the start and out before the hotels, so it never jumps.
            shine = { t ->
                val way = (t / seconds) % 1f
                (way / 0.06f).coerceAtMost(1f) * ((1f - way) / 0.08f).coerceAtMost(1f)
            },
            soft = 0.6f,
        ) {
            it.drawPath(wake, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f
                strokeCap = Paint.Cap.ROUND
                color = alpha(Color.WHITE, if (Look.light) 0.75f else 0.45f)
            })
            Wallpaper.shadow(it, hull, 4f, 6f, 6f, Look.wallShadow * 0.8f)
            val fill = Paint(Paint.ANTI_ALIAS_FLAG)
            fill.color = if (Look.light) Color.WHITE else mix(Color.WHITE, Look.wall1, 0.7f)
            it.drawPath(hull, fill)
            fill.color = mix(Look.wall3, Color.BLACK, 0.6f)
            it.drawPath(cabin, fill)
        }
    }
}
