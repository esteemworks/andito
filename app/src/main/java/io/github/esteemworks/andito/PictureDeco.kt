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
 * Drawn first in Claude Design (artboard Deco, file Coast.dc.html).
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
    private const val SUN_X = 860f

    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    // ----- the ground -----

    override fun ground(canvas: Canvas) {
        val p = paint()
        p.shader = LinearGradient(0f, 0f, 0f, HORIZON, intArrayOf(sky0, sky1, sky2), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null
        if (night) stars(canvas)

        // The sun, low and soft, half in the sea.
        p.shader = RadialGradient(SUN_X, 590f, 360f, alpha(sun, 0.6f), alpha(sun, 0f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, HORIZON, p)
        p.shader = null
        p.color = sun
        canvas.save()
        canvas.clipRect(0f, 0f, 1920f, HORIZON)
        canvas.drawCircle(SUN_X, 590f, if (night) 110f else 190f, p)
        canvas.restore()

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
        canvas.drawPath(city, p)

        // The sea, cyan near the horizon, deep towards the shore.
        val sea0 = mix(cyan, sky2, if (Look.light) 0.55f else 0.45f)
        val sea1 = if (Look.light) mix(cyan, Look.wall3, 0.5f) else mix(Look.wall3, cyan, if (night) 0.8f else 0.6f)
        p.shader = LinearGradient(0f, HORIZON, 0f, 1080f, sea0, sea1, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, HORIZON, 1920f, 1080f, p)
        p.shader = null
        p.color = alpha(sun, 0.5f)
        canvas.drawRect(0f, HORIZON - 2f, 1920f, HORIZON + 1f, p)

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
        Wallpaper.shadow(canvas, bridge, 0f, 8f, 6f, Look.wallShadow * 0.7f)
        p.color = mix(Look.wall3, sky1, if (Look.light) 0.5f else 0.65f)
        canvas.drawPath(bridge, p)

        // The beach in front, with the promenade at its back and a line of foam.
        val beach = Path().apply {
            moveTo(-40f, 700f)
            cubicTo(300f, 690f, 700f, 704f, 1060f, 716f)
            lineTo(1960f, 716f); lineTo(1960f, 1120f); lineTo(-40f, 1120f); close()
        }
        val sand0 = if (Look.light) mix(Color.WHITE, Look.wall1, 0.6f) else mix(Look.wall1, Look.wall3, if (night) 0.25f else 0.55f)
        val sand1 = if (Look.light) mix(Look.wall1, Look.wall3, 0.6f) else mix(Look.wall3, Color.BLACK, 0.6f)
        p.shader = LinearGradient(0f, 690f, 0f, 1080f, sand0, sand1, Shader.TileMode.CLAMP)
        canvas.drawPath(beach, p)
        p.shader = null
        val foam = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND
            color = alpha(mix(Color.WHITE, cyan, 0.7f), 0.7f)
        }
        canvas.drawPath(Path().apply { moveTo(-40f, 702f); cubicTo(300f, 692f, 700f, 706f, 1060f, 718f) }, foam)

        for (hotel in hotels()) drawHotel(canvas, hotel)
        // The trunks are sheets of their own, not drawn here: the boat crosses behind them. Drawn
        // into the ground, the boat went in front of the palms (18.11.2026).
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

    private fun hotels(): List<Hotel> {
        fun pastel(c: Int) = when {
            Look.light -> mix(Color.WHITE, c, 0.62f)
            night -> mix(c, Look.wall3, 0.35f)
            else -> mix(c, Look.wall3, 0.62f)
        }
        val tones = intArrayOf(Look.wall1, cyan, mix(Look.wall1, Look.wall3, 0.4f))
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

    /** A palm: its trunk, the rings on it, its fronds and their ribs, and the crown they sway from. */
    private class Palm(val trunk: Path, val rings: Path, val fronds: Path, val ribs: Path, val cx: Float, val cy: Float, val seconds: Float)

    private fun palms(): List<Palm> {
        val dice = Dice(7)
        // Base, crown, how the trunk bends, the length of the fronds, the seconds of one sway.
        val defs = listOf(
            floatArrayOf(1120f, 980f, 1060f, 330f, -50f, 210f, 7f),
            floatArrayOf(1890f, 990f, 1860f, 380f, 40f, 200f, 8.5f),
            floatArrayOf(300f, 980f, 420f, 545f, 110f, 160f, 6.4f),
        )
        return defs.map { d ->
            val bx = d[0]; val by = d[1]; val cx = d[2]; val cy = d[3]; val bend = d[4]; val len = d[5]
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
                val w = 22f - t * 11f
                val nx = -dy / n * w / 2
                val ny = dx / n * w / 2
                left.add(floatArrayOf(a[0] + nx, a[1] + ny))
                right.add(0, floatArrayOf(a[0] - nx, a[1] - ny))
                if (k % 2 == 1 && k < 23) {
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
                ribs.moveTo(cx, cy)
                for (s in 1..14) {
                    val t = s / 14f
                    val q = at(t)
                    val q0 = at(t - 0.01f)
                    val dx = q[0] - q0[0]
                    val dy = q[1] - q0[1]
                    val m = hypot(dx, dy).takeIf { it > 0f } ?: 1f
                    val wide = sin(PI.toFloat() * (t * 1.15f).coerceAtMost(1f)) * 26f * (if (s % 2 == 1) 1f else 0.55f)
                    up.add(floatArrayOf(q[0] - dy / m * wide, q[1] + dx / m * wide))
                    down.add(0, floatArrayOf(q[0] + dy / m * wide, q[1] - dx / m * wide))
                    ribs.lineTo(q[0], q[1])
                }
                fronds.moveTo(cx, cy)
                for (q in up + down) fronds.lineTo(q[0], q[1])
                fronds.close()
            }
            Palm(trunk, rings, fronds, ribs, cx, cy, d[6])
        }
    }

    private fun drawTrunk(canvas: Canvas, palm: Palm) {
        Wallpaper.shadow(canvas, palm.trunk, 14f, 10f, 6f, Look.wallShadow * 0.9f)
        val p = paint()
        p.color = mix(silhouette, Look.wall3, 0.85f)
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
        val p = paint()
        p.color = silhouette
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
        out.add(Sheet(RectF(480f, 180f, 1260f, 470f), move = { t, m -> m.setTranslate(Scene.breath(t, 100f, 70f), 0f) }) { drawClouds(it) })
        out.add(glints())
        out.add(boat())
        // The neon: humming on two hotels, flickering now and then on the third. Out by day.
        val neonAt = RectF(1150f, 290f, 1960f, 520f)
        out.add(Sheet(neonAt, shine = { t -> if (Look.light) 0.18f else 0.82f + 0.18f * (1 + cos(2 * PI.toFloat() * t / 6f)) / 2 }) { drawNeon(it, true) })
        out.add(Sheet(neonAt, shine = { t -> if (Look.light) 0.18f else flicker(t) }) { drawNeon(it, false) })
        for (palm in palms()) {
            val trunkAt = RectF()
            palm.trunk.computeBounds(trunkAt, true)
            out.add(Sheet(RectF(trunkAt.left - 10f, trunkAt.top - 10f, trunkAt.right + 30f, minOf(trunkAt.bottom + 30f, 1080f))) { drawTrunk(it, palm) })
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

    /** The sun's path on the water: short strokes in three groups that come and go. */
    private fun glints(): Live {
        val dice = Dice(19)
        val rows = Array(3) { ArrayList<FloatArray>() }
        for (row in 0 until 14) {
            val y = 610f + row * 6f + row * row * 0.3f
            val half = (if (night) 50f else 130f) * (1 - row / 18f) * (0.6f + dice.next() * 0.5f)
            val off = (dice.next() - 0.5f) * 30f
            rows[row % 3].add(floatArrayOf(SUN_X + off - half, y, SUN_X + off + half, 4f - row * 0.2f))
        }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        val color = mix(sun, Color.WHITE, 0.6f)
        val strength = if (Look.light) 0.8f else 0.65f
        val periods = floatArrayOf(3.2f, 4.1f, 2.7f)
        val ahead = floatArrayOf(0f, 1.3f, 2.1f)
        return Live { canvas, t ->
            for (g in 0 until 3) {
                val shown = 0.25f + 0.75f * (1 + cos(2 * PI.toFloat() * (t + ahead[g]) / periods[g])) / 2
                line.color = alpha(color, strength * shown)
                for (l in rows[g]) {
                    line.strokeWidth = l[3]
                    canvas.drawLine(l[0], l[1], l[2], l[1], line)
                }
            }
        }
    }

    /** A speedboat crossing the water from left to right, its wake behind it. */
    private fun boat(): Live {
        val hull = Path().apply { moveTo(292f, 652f); lineTo(372f, 652f); cubicTo(384f, 652f, 392f, 656f, 398f, 662f); lineTo(300f, 666f); close() }
        val cabin = Path().apply { moveTo(318f, 652f); lineTo(330f, 640f); lineTo(352f, 640f); lineTo(356f, 652f); close() }
        val wake = Path().apply {
            moveTo(300f, 660f); cubicTo(220f, 657f, 120f, 654f, 20f, 660f)
            moveTo(300f, 666f); cubicTo(210f, 670f, 110f, 676f, 10f, 680f)
        }
        val hullColor = if (Look.light) Color.WHITE else mix(Color.WHITE, Look.wall1, 0.7f)
        val cabinColor = mix(Look.wall3, Color.BLACK, 0.6f)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val trail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            strokeCap = Paint.Cap.ROUND
            color = alpha(Color.WHITE, if (Look.light) 0.75f else 0.45f)
        }
        val seconds = 70f
        return Live { canvas, t ->
            // From beyond the left edge to just before the hotels, then again from the left.
            val way = (t / seconds) % 1f
            val x = -420f + way * 1100f
            // It fades in at the start and out before the hotels, so it never jumps.
            val shown = (way / 0.06f).coerceAtMost(1f) * ((1f - way) / 0.08f).coerceAtMost(1f)
            canvas.save()
            canvas.translate(x, 0f)
            trail.alpha = (shown * (if (Look.light) 0.75f else 0.45f) * 255).toInt()
            canvas.drawPath(wake, trail)
            fill.color = alpha(hullColor, shown)
            canvas.drawPath(hull, fill)
            fill.color = alpha(cabinColor, shown)
            canvas.drawPath(cabin, fill)
            canvas.restore()
        }
    }
}
