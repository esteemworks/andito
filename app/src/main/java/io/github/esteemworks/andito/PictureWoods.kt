package io.github.esteemworks.andito

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Woods: a clearing in a pine forest with a pond, wished for on 20.11.2026: a forest
 * with a wild boar, a fish and a gull, immersive, with mist in the morning and something mystic
 * at night.
 *
 * Far ridge of pines, a middle row, the floor of the forest with a pond and reeds, and two near
 * pines that frame it all, the left one half out of the picture so its crown keeps clear of the
 * clock. The boar stands at the pond and roots: its head nods while its body stands. A fish leaps
 * from the pond every ten seconds, rings spread where it leaves and where it falls back. A gull
 * glides across from the sea beyond the trees. Mist lies in three bands that drift, thick in the
 * morning, bluish at night, thin in the evening and all but gone by day. After dark mushrooms glow
 * at the foot of the pines in a cool green-white that belongs to no color world, fireflies blink
 * over the clearing and the boar's eye catches the glow.
 *
 * Drawn first in Claude Design (artboard Woods).
 */
object Woods : Picture("woods", "Woods") {

    private val night get() = Look.phase == Phase.NIGHT
    private val morning get() = Look.phase == Phase.MORNING
    private val evening get() = Look.phase == Phase.EVENING

    private val warm get() = mix(Look.wall1, Look.wall4, 0.6f)
    private val air get() = mix(Look.wall4, Look.wallBase, 0.5f)

    private val light: Int
        get() = when (Look.phase) {
            Phase.NIGHT -> 0xFFE9ECFF.toInt()
            Phase.DAY -> mix(Color.WHITE, 0xFFFFE2A0.toInt(), 0.55f)
            Phase.MORNING -> mix(Color.WHITE, 0xFFFFC27A.toInt(), 0.40f)
            Phase.EVENING -> mix(Color.WHITE, warm, 0.42f)
        }

    /** Where the light of the hour stands, and how large it is. */
    private val place: FloatArray
        get() = when (Look.phase) {
            Phase.MORNING -> floatArrayOf(560f, 430f, 70f)
            Phase.DAY -> floatArrayOf(1300f, 210f, 58f)
            Phase.EVENING -> floatArrayOf(1480f, 440f, 86f)
            Phase.NIGHT -> floatArrayOf(1340f, 230f, 50f)
        }

    /** The mystic glow of the night: a cool green-white that belongs to no world. */
    private val magic get() = mix(Color.rgb(170, 255, 220), Look.wall1, 0.7f)
    private val deep get() = mix(Look.wall3, Color.BLACK, if (Look.light) 0.8f else 0.55f)

    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    /** How thick each band of mist is at this hour: over the far ridge, over the pond, over the floor. */
    private val mists: FloatArray
        get() = when (Look.phase) {
            Phase.MORNING -> floatArrayOf(0.85f, 0.75f, 0.6f)
            Phase.NIGHT -> floatArrayOf(0.55f, 0.5f, 0.45f)
            Phase.EVENING -> floatArrayOf(0.3f, 0.25f, 0.2f)
            Phase.DAY -> floatArrayOf(0.12f, 0.08f, 0f)
        }

    private val mistColor get() = when {
        night -> mix(Look.wall4, Color.WHITE, 0.5f)
        morning -> mix(Color.WHITE, light, 0.6f)
        else -> mix(Color.WHITE, warm, 0.5f)
    }

    // ----- pines -----

    /** A pine: jagged tiers down to a short trunk. */
    private fun pine(into: Path, x: Float, base: Float, h: Float, w: Float, tiers: Int) {
        val top = base - h
        val right = ArrayList<FloatArray>()
        val left = ArrayList<FloatArray>()
        for (i in 1..tiers) {
            val y = top + h * 0.86f * i / tiers
            val wi = w / 2 * (0.3f + 0.7f * i / tiers)
            right.add(floatArrayOf(x + wi, y))
            left.add(0, floatArrayOf(x - wi, y))
            if (i < tiers) {
                right.add(floatArrayOf(x + wi * 0.42f, y - 4f))
                left.add(0, floatArrayOf(x - wi * 0.42f, y - 4f))
            }
        }
        val t = w * 0.06f
        val yl = top + h * 0.86f
        into.moveTo(x, top)
        for (p in right) into.lineTo(p[0], p[1])
        into.lineTo(x + t, yl); into.lineTo(x + t, base); into.lineTo(x - t, base); into.lineTo(x - t, yl)
        for (p in left) into.lineTo(p[0], p[1])
        into.close()
    }

    /** Both rows of pines behind the pond, in the artboard's order of dice. */
    private fun rows(): Pair<Path, Path> {
        val dice = Dice(13)
        val far = Path()
        var x = -40f
        while (x < 1980f) {
            pine(far, x, 610f, 110f + dice.next() * 100f, 60f + dice.next() * 30f, 5)
            x += 40f + dice.next() * 34f
        }
        val mid = Path()
        x = -60f
        while (x < 1990f) {
            val clear = x > 640f && x < 1380f
            val h = if (clear) 160f + dice.next() * 60f else 200f + dice.next() * 130f
            pine(mid, x, 668f, h, 90f + dice.next() * 40f, 6)
            x += 70f + dice.next() * 50f
        }
        return far to mid
    }

    private fun nearPine(left: Boolean) = Path().also {
        if (left) pine(it, -20f, 900f, 780f, 340f, 9) else pine(it, 1830f, 900f, 820f, 340f, 9)
    }

    // ----- the ground -----

    override fun ground(canvas: Canvas) {
        val p = paint()
        val sky0 = if (Look.light) mix(Look.wall2, Look.wallBase, 0.35f) else mix(Look.wall3, Look.wallBase, if (night) 0.5f else 0.7f)
        val sky1 = mix(Look.wall4, Look.wallBase, if (Look.light) 0.4f else 0.45f)
        val sky2 = mix(light, air, if (Look.light) 0.5f else 0.3f)
        p.shader = LinearGradient(0f, 0f, 0f, 1080f, intArrayOf(sky0, sky1, sky2), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null

        if (night) {
            val dice = Dice(31)
            for (i in 0 until 70) {
                val sx = dice.next() * 1920f
                val sy = dice.next() * 440f
                val r = 0.8f + dice.next() * 1.5f
                p.color = alpha(0xFFECEEFF.toInt(), 0.3f + dice.next() * 0.6f)
                canvas.drawCircle(sx, sy, r, p)
            }
        }

        val (lx, ly, lr) = place.let { Triple(it[0], it[1], it[2]) }
        p.shader = RadialGradient(lx, ly, lr * 5f, alpha(light, 0.55f), alpha(light, 0f), Shader.TileMode.CLAMP)
        canvas.drawCircle(lx, ly, lr * 5f, p)
        p.shader = null
        p.color = light
        canvas.drawCircle(lx, ly, lr, p)

        // Shafts of light, by day and in the morning.
        if (Look.light) {
            val dice = Dice(5)
            for (i in 0 until 5) {
                val a = (60f + i * 14f + if (morning) -10f else 0f) * PI.toFloat() / 180f
                val len = 900f
                val spread = 0.05f
                val ray = Path().apply {
                    moveTo(lx, ly)
                    lineTo(lx + cos(a - spread) * len, ly + sin(a - spread) * len)
                    lineTo(lx + cos(a + spread) * len, ly + sin(a + spread) * len)
                    close()
                }
                val strength = 0.22f * (0.5f + dice.next() * 0.5f)
                p.shader = LinearGradient(0f, ly, 0f, ly + len, alpha(light, strength), alpha(light, 0f), Shader.TileMode.CLAMP)
                canvas.drawPath(ray, p)
            }
            p.shader = null
        }

        val (far, _) = rows()
        p.color = mix(mix(Look.wall2, Look.wall3, 0.5f), air, if (Look.light) 0.35f else 0.45f)
        canvas.drawPath(far, p)
    }

    // ----- the middle: row of pines, floor, pond -----

    private val pond = Path().apply {
        moveTo(670f, 705f)
        cubicTo(690f, 662f, 860f, 648f, 1000f, 650f)
        cubicTo(1160f, 652f, 1320f, 664f, 1336f, 702f)
        cubicTo(1350f, 740f, 1180f, 768f, 1000f, 766f)
        cubicTo(820f, 764f, 650f, 746f, 670f, 705f)
        close()
    }

    private fun drawMiddle(canvas: Canvas) {
        val (_, mid) = rows()
        val p = paint()
        Wallpaper.shadow(canvas, mid, 0f, -8f, 6f, Look.wallShadow * 0.6f)
        p.color = mix(mix(Look.wall3, Look.wall2, 0.6f), air, if (Look.light) 0.6f else 0.7f)
        canvas.drawPath(mid, p)

        val floor = Path().apply {
            moveTo(-40f, 650f)
            cubicTo(400f, 636f, 800f, 646f, 1200f, 640f)
            cubicTo(1450f, 637f, 1700f, 648f, 1960f, 640f)
            lineTo(1960f, 1120f); lineTo(-40f, 1120f); close()
        }
        p.shader = LinearGradient(0f, 640f, 0f, 1080f, mix(Look.wall3, air, if (Look.light) 0.6f else 0.65f), mix(Look.wall3, Color.BLACK, 0.4f), Shader.TileMode.CLAMP)
        canvas.drawPath(floor, p)

        Wallpaper.shadow(canvas, pond, 0f, -6f, 6f, Look.wallShadow * 0.7f)
        val pondTop = mix(light, mix(Look.wall4, Look.wallBase, 0.5f), 0.35f)
        val pondBottom = mix(Look.wall3, mix(Look.wall4, Look.wallBase, 0.5f), 0.6f)
        p.shader = LinearGradient(0f, 650f, 0f, 766f, pondTop, pondBottom, Shader.TileMode.CLAMP)
        canvas.drawPath(pond, p)
        p.shader = null

        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        line.strokeWidth = 2.5f
        line.color = alpha(light, 0.35f)
        canvas.drawPath(Path().apply { moveTo(690f, 690f); cubicTo(760f, 664f, 880f, 654f, 1000f, 654f); cubicTo(1130f, 655f, 1250f, 664f, 1310f, 690f) }, line)

        // The light of the hour on the water.
        val dice = Dice(17)
        val cx0 = place[0].coerceIn(760f, 1250f)
        for (i in 0 until 7) {
            val y = 668f + i * 13f
            val half = (70f - i * 7f) * (0.7f + dice.next() * 0.5f)
            val cx = cx0 + (dice.next() - 0.5f) * 30f
            line.strokeWidth = 4f - i * 0.4f
            line.color = alpha(light, (if (Look.light) 0.5f else 0.4f) - i * 0.04f)
            canvas.drawLine(cx - half, y, cx + half, y, line)
        }

        // Reeds at both ends of the pond, with a few cattails.
        val reed = mix(deep, Look.wall2, 0.75f)
        line.color = reed
        line.strokeWidth = 3f
        val heads = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = reed }
        for ((rx, ry, side) in listOf(Triple(690f, 712f, 1f), Triple(1316f, 716f, -1f))) {
            for (k in 0 until 9) {
                val x = rx + (dice.next() - 0.5f) * 50f
                val h = 40f + dice.next() * 50f
                val lean = side * (dice.next() * 14f - 4f)
                canvas.drawPath(Path().apply { moveTo(x, ry); quadTo(x + lean * 0.3f, ry - h * 0.6f, x + lean, ry - h) }, line)
                if (k % 3 == 0) canvas.drawRoundRect(x + lean - 3.5f, ry - h - 6f, x + lean + 3.5f, ry - h + 16f, 3.5f, 3.5f, heads)
            }
        }
    }

    // ----- the boar -----

    private val boarBody get() = mix(mix(Look.wall3, Color.rgb(92, 62, 44), 0.35f), Color.BLACK, if (Look.light) 0.75f else 0.6f)
    private val boarDark get() = mix(mix(Look.wall3, Color.rgb(60, 40, 30), 0.3f), Color.BLACK, 0.5f)

    private fun drawBoar(canvas: Canvas) {
        canvas.save()
        canvas.translate(1530f, 792f)
        val shade = Path().apply { addOval(-110f, -9f, 110f, 9f, Path.Direction.CW) }
        Wallpaper.shadow(canvas, shade, 0f, 0f, 6f, Look.wallShadow * 1.2f)
        val p = paint()
        p.color = boarDark
        val legs = Path().apply {
            moveTo(-62f, -30f); lineTo(-66f, 0f); lineTo(-54f, 0f); lineTo(-50f, -30f); close()
            moveTo(-44f, -30f); lineTo(-46f, 0f); lineTo(-34f, 0f); lineTo(-32f, -30f); close()
            moveTo(40f, -30f); lineTo(38f, 0f); lineTo(50f, 0f); lineTo(52f, -30f); close()
            moveTo(60f, -32f); lineTo(62f, 0f); lineTo(74f, 0f); lineTo(72f, -32f); close()
        }
        canvas.drawPath(legs, p)
        p.color = boarBody
        canvas.drawPath(Path().apply {
            moveTo(80f, -30f)
            cubicTo(92f, -62f, 70f, -92f, 30f, -98f)
            cubicTo(-10f, -106f, -50f, -104f, -72f, -88f)
            cubicTo(-88f, -76f, -92f, -52f, -84f, -36f)
            cubicTo(-70f, -24f, -30f, -22f, 0f, -24f)
            cubicTo(30f, -22f, 60f, -18f, 80f, -30f)
            close()
        }, p)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        // The bristles along the back.
        line.strokeWidth = 3f
        line.color = boarDark
        val ridge = floatArrayOf(-70f, -90f, -62f, -100f, -54f, -92f, -46f, -104f, -38f, -95f, -28f, -106f, -18f, -97f, -8f, -107f, 2f, -98f, 12f, -106f, 22f, -97f, 32f, -103f, 40f, -96f)
        canvas.drawPath(Path().apply { moveTo(ridge[0], ridge[1]); var i = 2; while (i < ridge.size) { lineTo(ridge[i], ridge[i + 1]); i += 2 } }, line)
        canvas.drawPath(Path().apply { moveTo(80f, -60f); cubicTo(90f, -58f, 92f, -48f, 86f, -44f) }, line)
        line.strokeWidth = 2.5f
        line.color = alpha(light, 0.45f)
        canvas.drawPath(Path().apply { moveTo(-72f, -88f); cubicTo(-50f, -104f, -10f, -106f, 30f, -98f) }, line)
        canvas.restore()
    }

    private fun drawBoarHead(canvas: Canvas) {
        canvas.save()
        canvas.translate(1530f, 792f)
        val p = paint()
        p.color = boarBody
        canvas.drawPath(Path().apply {
            moveTo(-70f, -92f)
            cubicTo(-95f, -90f, -118f, -70f, -138f, -52f)
            lineTo(-150f, -44f)
            cubicTo(-154f, -40f, -152f, -34f, -146f, -33f)
            lineTo(-128f, -32f)
            cubicTo(-110f, -34f, -90f, -40f, -72f, -42f)
            close()
        }, p)
        p.color = boarDark
        canvas.drawOval(-155f, -46f, -145f, -32f, p)
        canvas.drawPath(Path().apply { moveTo(-88f, -86f); lineTo(-82f, -110f); lineTo(-72f, -86f); close() }, p)
        canvas.drawPath(Path().apply { moveTo(-134f, -38f); cubicTo(-140f, -48f, -136f, -56f, -128f, -55f) }, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
            strokeCap = Paint.Cap.ROUND
            color = mix(Color.WHITE, Look.wall1, 0.85f)
        })
        p.color = if (night) magic else Color.BLACK
        canvas.drawCircle(-110f, -64f, 3f, p)
        canvas.restore()
    }

    // ----- mist -----

    private fun mist(top: Float, height: Float, strength: Float, seconds: Float, reach: Float): Sheet {
        val color = mistColor
        return Sheet(RectF(-260f, top, 2180f, top + height), move = { t, m -> m.setTranslate(Scene.swing(t, seconds, reach), 0f) }, shine = { strength }) {
            val p = Paint()
            p.shader = LinearGradient(0f, top, 0f, top + height, intArrayOf(alpha(color, 0f), color, alpha(color, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            it.drawRect(-260f, top, 2180f, top + height, p)
        }
    }

    // ----- the pieces -----

    override fun pieces(): List<Piece> {
        val out = ArrayList<Piece>()
        // A shooting star now and then, high in the sky, right of the clock (20.11.2026).
        if (night) out.add(shootingStar())
        val m = mists
        if (m[0] > 0.01f) out.add(mist(540f, 120f, m[0], 70f, 120f))
        out.add(Sheet(RectF(-80f, 330f, 2000f, 1080f)) { drawMiddle(it) })
        out.add(fish())
        if (m[1] > 0.01f) out.add(mist(640f, 110f, m[1], 55f, -140f))
        out.add(Sheet(RectF(1400f, 670f, 1640f, 810f)) { drawBoar(it) })
        out.add(Sheet(RectF(1360f, 660f, 1480f, 770f), move = { t, mx -> mx.setRotate(root(t), 1460f, 720f) }) { drawBoarHead(it) })
        for ((left, seconds) in listOf(true to 9f, false to 11f)) {
            val tree = nearPine(left)
            val b = RectF()
            tree.computeBounds(b, true)
            val pivotX = if (left) -20f else 1830f
            out.add(
                Sheet(RectF(b.left - 40f, b.top - 20f, b.right + 40f, 1080f), move = { t, mx -> mx.setRotate(Scene.swing(t, seconds, 0.5f), pivotX, 900f) }) {
                    Wallpaper.shadow(it, tree, if (left) 16f else -16f, 10f, 12f, Look.wallShadow * 0.9f)
                    it.drawPath(tree, paint().apply { color = deep })
                },
            )
        }
        if (!Look.light) out.add(glowing())
        if (m[2] > 0.01f) out.add(mist(730f, 110f, m[2], 85f, 100f))
        out.add(gull())
        return out
    }

    /**
     * A shooting star: every thirteen seconds one streaks down across the sky for less than a
     * second, each time on another of three ways, all clear of the clock and above the pines.
     */
    private fun shootingStar(): Live {
        val ways = listOf(
            floatArrayOf(1500f, 90f, 1180f, 250f),
            floatArrayOf(1780f, 170f, 1440f, 320f),
            floatArrayOf(1180f, 60f, 880f, 210f),
        )
        val tail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2.6f
            strokeCap = Paint.Cap.ROUND
        }
        val head = Paint(Paint.ANTI_ALIAS_FLAG)
        val white = 0xFFF4F6FF.toInt()
        return Live { canvas, t ->
            val round = (t / 13f).toInt()
            val p = (t % 13f) / 0.8f
            if (p > 1f) return@Live
            val w = ways[round % ways.size]
            val x = w[0] + (w[2] - w[0]) * p
            val y = w[1] + (w[3] - w[1]) * p
            // Bright in the middle of its way, fading in and out at the ends.
            val shown = (p / 0.15f).coerceAtMost(1f) * ((1f - p) / 0.3f).coerceAtMost(1f)
            val dx = w[2] - w[0]
            val dy = w[3] - w[1]
            val len = kotlin.math.hypot(dx, dy)
            val tx = x - dx / len * 150f
            val ty = y - dy / len * 150f
            tail.shader = LinearGradient(x, y, tx, ty, alpha(white, 0.9f * shown), alpha(white, 0f), Shader.TileMode.CLAMP)
            canvas.drawLine(x, y, tx, ty, tail)
            head.color = alpha(white, shown)
            canvas.drawCircle(x, y, 2.4f, head)
        }
    }

    /** The boar's head: down to root, a little up, down again, round every four seconds. */
    private fun root(t: Float): Float {
        val p = (t / 4f) % 1f
        fun ease(a: Float) = a * a * (3 - 2 * a)
        return when {
            p < 0.35f -> -2f + 7f * ease(p / 0.35f)
            p < 0.55f -> 5f - 2f * ease((p - 0.35f) / 0.2f)
            p < 0.7f -> 3f + 3f * ease((p - 0.55f) / 0.15f)
            else -> 6f - 8f * ease((p - 0.7f) / 0.3f)
        }
    }

    /** The fish leaps every ten seconds from one side of the pond to the other; rings spread where it leaves and where it falls back. */
    private fun fish(): Live {
        val body = Path().apply {
            moveTo(22f, 0f); cubicTo(14f, -9f, -6f, -9f, -14f, 0f); lineTo(-26f, -9f); lineTo(-22f, 0f); lineTo(-26f, 9f); lineTo(-14f, 0f)
            cubicTo(-6f, 9f, 14f, 9f, 22f, 0f); close()
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mix(Color.WHITE, Look.wall1, 0.55f) }
        val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND
            color = alpha(light, 0.8f)
        }
        val eye = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = deep }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = light
        }
        val back = Path().apply { moveTo(18f, -2f); cubicTo(10f, -6f, -4f, -6f, -10f, -2f) }
        fun rings(canvas: Canvas, x: Float, p: Float) {
            if (p < 0f || p > 0.24f) return
            val s = 0.2f + 2.2f * p / 0.24f
            ring.alpha = ((if (p < 0.02f) p / 0.02f else 1f - (p - 0.02f) / 0.22f) * 0.8f * 255).toInt().coerceIn(0, 255)
            for ((rx, ry) in listOf(18f to 5f, 30f to 8f)) canvas.drawOval(x - rx * s, 714f - ry * s, x + rx * s, 714f + ry * s, ring)
        }
        return Live { canvas, t ->
            val p = (t / 10f) % 1f
            rings(canvas, 920f, p)
            rings(canvas, 1060f, p - 0.16f)
            if (p >= 0.16f) return@Live
            val u = p / 0.16f
            val x = 920f + 140f * u
            val y = 712f - 108f * 4f * u * (1 - u)
            val shown = (u / 0.06f).coerceAtMost(1f) * ((1 - u) / 0.03f).coerceAtMost(1f)
            fill.alpha = (shown * 255).toInt()
            shine.alpha = (shown * 0.8f * 255).toInt()
            eye.alpha = (shown * 255).toInt()
            canvas.save()
            canvas.translate(x, y)
            canvas.rotate(-62f + 124f * u)
            canvas.drawPath(body, fill)
            canvas.drawPath(back, shine)
            canvas.drawCircle(15f, -2f, 1.6f, eye)
            canvas.restore()
        }
    }

    /** After dark: mushrooms that glow at the foot of the pines, and fireflies that blink over the clearing. */
    private fun glowing(): Live {
        val glow = magic
        val shrooms = listOf(
            floatArrayOf(260f, 800f, 1f), floatArrayOf(300f, 806f, 0.7f), floatArrayOf(330f, 798f, 0.85f),
            floatArrayOf(1690f, 806f, 0.9f), floatArrayOf(1726f, 800f, 1.1f), floatArrayOf(1760f, 808f, 0.7f), floatArrayOf(1180f, 790f, 0.6f),
        )
        val halos = shrooms.map { (x, y, s) ->
            Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(x, y - 16f * s, 34f * s, alpha(glow, 0.7f), alpha(glow, 0f), Shader.TileMode.CLAMP) }
        }
        val caps = shrooms.map { (x, y, s) ->
            Path().apply {
                moveTo(x - 14f * s, y - 14f * s)
                cubicTo(x - 12f * s, y - 30f * s, x + 12f * s, y - 30f * s, x + 14f * s, y - 14f * s)
                close()
            }
        }
        val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = glow }
        val stem = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mix(Color.WHITE, glow, 0.5f) }

        class Fly(val x: Float, val y: Float, val r: Float, val seconds: Float, val ahead: Float, val halo: Paint)
        val dice = Dice(23)
        val flies = (0 until (if (night) 22 else 12)).map { i ->
            val r = 1.8f + dice.next() * 1.6f
            val x = 380f + dice.next() * 1240f
            val y = 540f + dice.next() * 240f
            Fly(x, y, r, floatArrayOf(4f, 6f, 8f)[i % 3], i * 0.7f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(x, y, r * 6f, alpha(glow, 0.7f), alpha(glow, 0f), Shader.TileMode.CLAMP)
            })
        }
        val core = Paint(Paint.ANTI_ALIAS_FLAG)
        val flyColor = mix(Color.WHITE, glow, 0.6f)
        val turn = 2 * PI.toFloat()
        return Live { canvas, t ->
            val pulse = 0.65f + 0.35f * (1 + cos(turn * t / 7f)) / 2
            shrooms.forEachIndexed { i, (x, y, s) ->
                halos[i].alpha = (pulse * 255).toInt()
                canvas.drawCircle(x, y - 16f * s, 34f * s, halos[i])
                stem.alpha = (pulse * 255).toInt()
                canvas.drawRoundRect(x - 3f * s, y - 16f * s, x + 3f * s, y, 2f, 2f, stem)
                capPaint.alpha = (pulse * 255).toInt()
                canvas.drawPath(caps[i], capPaint)
            }
            for (f in flies) {
                val shown = 0.1f + 0.9f * (1 + cos(turn * (t + f.ahead) / f.seconds)) / 2
                f.halo.alpha = (shown * 255).toInt()
                canvas.drawCircle(f.x, f.y, f.r * 6f, f.halo)
                core.color = alpha(flyColor, shown)
                canvas.drawCircle(f.x, f.y, f.r, core)
            }
        }
    }

    /** A gull gliding across the clearing from right to left, now and then beating its wings. */
    private fun gull(): Live {
        val wing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = mix(Color.WHITE, Look.wall3, 0.75f)
        }
        val tip = Paint(wing).apply { color = mix(Look.wall3, Color.BLACK, 0.3f) }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val beak = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND
            color = Color.rgb(240, 190, 60)
        }
        val wings = Path()
        val tips = Path()
        val turn = 2 * PI.toFloat()
        return Live { canvas, t ->
            val way = (t / 36f) % 1f
            val x = 2060f - 2220f * way
            val y = 470f - 40f * way + 6f * sin(turn * t / 5f)
            // The wings swing at the shoulder: wrist and tip go up and down, the bend of the wing
            // stays, the body stays where it is. They used to flip from above to below, and the
            // gull seemed to turn over (20.11.2026, as with the birds on 17.11.). A gull
            // beats three times, quicker down than up, and then glides with its wings held out.
            val cycle = t % 6f
            val c = if (cycle < 1.65f) {
                val p = (cycle / 0.55f) % 1f
                val stroke = if (p < 0.4f) p / 0.4f * 0.5f else 0.5f + (p - 0.4f) / 0.6f * 0.5f
                cos(turn * stroke)
            } else {
                0.35f + 0.05f * sin(turn * cycle / 2f)
            }
            val wrist = 6f + 12f * c
            val end = 2f + 24f * c
            wings.rewind()
            tips.rewind()
            for (side in floatArrayOf(-1f, 1f)) {
                wings.moveTo(side * 4f, 0f)
                wings.quadTo(side * 12f, -wrist - 4f, side * 22f, -wrist)
                wings.quadTo(side * 32f, -wrist + (wrist - end) * 0.4f, side * 40f, -end + (end - wrist) * 0.2f)
                tips.moveTo(side * 40f, -end + (end - wrist) * 0.2f)
                tips.lineTo(side * 50f, -end)
            }
            canvas.save()
            canvas.translate(x, y)
            canvas.drawPath(wings, wing)
            canvas.drawPath(tips, tip)
            canvas.drawOval(-14f, -5f, 14f, 5f, body)
            canvas.drawCircle(-13f, -2f, 3.6f, body)
            canvas.drawLine(-16f, -2f, -22f, -1f, beak)
            canvas.restore()
        }
    }
}
