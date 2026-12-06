package io.github.esteemworks.andito

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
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
 * Paper with depth (06.12.2026, artboard WoodsPaper), five planes that shrink and fade into the
 * air of the hour the farther they stand: a far hill line with tiny pines, the softest of all; a
 * small far row; the middle row around the clearing; big pines with their trunks and shadows on
 * the floor at its edge; and two near pines that frame it all, the left one half out of the
 * picture so its crown keeps clear of the clock. The pond lies flat and mirrors the middle row. In
 * front of it a bank with grass and stones, and a path that leads in and fades out under the
 * shelf. Ferns in the bottom corners, the nearest of all, cut by the edge of the picture, sway.
 * Woods looked plain with only two rows and blur; the depth comes from the planes themselves.
 *
 * The boar stands at the pond and roots: its head nods while its body stands, on its shadow. A
 * fish leaps from the pond every ten seconds, rings spread where it leaves and where it falls
 * back. A gull glides across from the sea beyond the trees. Mist lies in three bands that drift,
 * thick in the morning, bluish at night, thin in the evening and all but gone by day. After dark
 * mushrooms glow at the foot of the pines in a cool green-white that belongs to no color world,
 * fireflies blink over the clearing and the boar's eye catches the glow.
 *
 * Drawn first in Claude Design (artboard Woods, then WoodsPaper).
 */
object Woods : Picture("woods", "Woods") {

    private val night get() = Look.phase == Phase.NIGHT
    private val morning get() = Look.phase == Phase.MORNING

    private val warm get() = mix(Look.wall1, Look.wall4, 0.6f)
    private val air get() = Depth.air

    private val light: Int
        get() = when (Look.phase) {
            Phase.NIGHT -> 0xFFE9ECFF.toInt()
            Phase.DAY -> mix(Color.WHITE, 0xFFFFE2A0.toInt(), 0.55f)
            Phase.MORNING -> mix(Color.WHITE, 0xFFFFC27A.toInt(), 0.40f)
            Phase.EVENING -> mix(Color.WHITE, warm, 0.42f)
        }

    /** Where the light of the hour stands, and how large it is: low left, high, low right, the moon. */
    private val place: FloatArray
        get() = when (Look.phase) {
            Phase.MORNING -> floatArrayOf(560f, 430f, 70f)
            Phase.DAY -> floatArrayOf(1300f, 210f, 58f)
            Phase.EVENING -> floatArrayOf(1480f, 440f, 86f)
            Phase.NIGHT -> floatArrayOf(1340f, 230f, 50f)
        }

    /** How strongly the light glows around itself: most in the morning haze, least for the moon. */
    private val glare: Float
        get() = when (Look.phase) {
            Phase.MORNING -> 1f
            Phase.DAY -> 0.8f
            Phase.EVENING -> 0.9f
            Phase.NIGHT -> 0.5f
        }

    /** The mystic glow of the night: a cool green-white that belongs to no world. */
    private val magic get() = mix(Color.rgb(170, 255, 220), Look.wall1, 0.7f)
    private val deep get() = mix(Look.wall3, Color.BLACK, if (Look.light) 0.8f else 0.55f)

    // The planes from far to near, each taking less of the air: the night's air carries less light.
    private val hillColor get() = Depth.haze(deep, if (Look.light) 0.8f else 0.7f)
    private val farColor get() = Depth.haze(deep, if (Look.light) 0.64f else 0.54f)
    private val midColor get() = Depth.haze(deep, if (Look.light) 0.44f else 0.36f)
    private val bankColor get() = Depth.haze(deep, if (Look.light) 0.38f else 0.28f)
    private val sideColor get() = Depth.haze(deep, if (Look.light) 0.2f else 0.16f)
    private val fernColor get() = mix(deep, Color.BLACK, 0.92f)
    private val floorFar get() = mix(Look.wall3, air, if (Look.light) 0.6f else 0.65f)
    private val floorNear get() = mix(Look.wall3, Color.BLACK, 0.4f)

    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    private fun line(width: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = width
        this.color = color
    }

    /** How thick each band of mist is at this hour: between the ridges, over the pond, over the floor. */
    private val mists: FloatArray
        get() = when (Look.phase) {
            Phase.MORNING -> floatArrayOf(0.85f, 0.75f, 0.45f)
            Phase.NIGHT -> floatArrayOf(0.55f, 0.5f, 0.35f)
            Phase.EVENING -> floatArrayOf(0.38f, 0.3f, 0.18f)
            Phase.DAY -> floatArrayOf(0.22f, 0.16f, 0f)
        }

    private val mistColor get() = when {
        night -> mix(Look.wall4, Color.WHITE, 0.5f)
        morning -> mix(Color.WHITE, light, 0.6f)
        else -> mix(Color.WHITE, warm, 0.5f)
    }

    // ----- pines and ferns -----

    /** A pine: jagged tiers down to a trunk. [trunk] is the share of the height below the crown. */
    private fun pine(into: Path, x: Float, base: Float, h: Float, w: Float, tiers: Int, trunk: Float = 0.14f) {
        val top = base - h
        val crown = 1 - trunk
        val right = ArrayList<FloatArray>()
        val left = ArrayList<FloatArray>()
        for (i in 1..tiers) {
            val y = top + h * crown * i / tiers
            val wi = w / 2 * (0.3f + 0.7f * i / tiers)
            right.add(floatArrayOf(x + wi, y))
            left.add(0, floatArrayOf(x - wi, y))
            if (i < tiers) {
                right.add(floatArrayOf(x + wi * 0.42f, y - 4f))
                left.add(0, floatArrayOf(x - wi * 0.42f, y - 4f))
            }
        }
        val t = w * (if (trunk > 0.14f) 0.05f else 0.06f)
        val yl = top + h * crown
        into.moveTo(x, top)
        for (p in right) into.lineTo(p[0], p[1])
        into.lineTo(x + t, yl); into.lineTo(x + t, base); into.lineTo(x - t, base); into.lineTo(x - t, yl)
        for (p in left) into.lineTo(p[0], p[1])
        into.close()
    }

    /** Ferns: fronds of leaflets along a bending stem. Each frond is x, y, angle, length and bend, in degrees. */
    private fun fern(vararg fronds: FloatArray) = Path().also { d ->
        val n = 17
        for ((x0, y0, angle, length, bend) in fronds) {
            val xs = FloatArray(n + 1)
            val ys = FloatArray(n + 1)
            val turns = FloatArray(n + 1)
            var x = x0
            var y = y0
            for (i in 0..n) {
                val a = (angle + bend * i / n) * PI.toFloat() / 180f
                xs[i] = x; ys[i] = y; turns[i] = a
                x += cos(a) * length / n
                y += sin(a) * length / n
            }
            // The stem as a thin band that narrows towards the tip.
            for (i in 0..n) {
                val w = 3.2f * (1 - i / (n + 2f))
                val px = xs[i] - sin(turns[i]) * w
                val py = ys[i] + cos(turns[i]) * w
                if (i == 0) d.moveTo(px, py) else d.lineTo(px, py)
            }
            for (i in n downTo 0) {
                val w = 3.2f * (1 - i / (n + 2f))
                d.lineTo(xs[i] + sin(turns[i]) * w, ys[i] - cos(turns[i]) * w)
            }
            d.close()
            for (i in 1 until n) {
                val ll = length * 0.19f * (1 - i.toFloat() / n * 0.8f)
                for (side in floatArrayOf(-1f, 1f)) {
                    val b = turns[i] + side * 0.95f
                    val tx = xs[i] + cos(b) * ll
                    val ty = ys[i] + sin(b) * ll
                    val nx = -sin(b) * ll * 0.3f
                    val ny = cos(b) * ll * 0.3f
                    val mx = (xs[i] + tx) / 2
                    val my = (ys[i] + ty) / 2
                    d.moveTo(xs[i], ys[i])
                    d.quadTo(mx + nx, my + ny, tx, ty)
                    d.quadTo(mx - nx, my - ny, xs[i], ys[i])
                    d.close()
                }
            }
        }
    }

    /** One firefly: where it hangs, how large it is, the seconds of its blink and how far into it it starts. */
    private class Fly(val x: Float, val y: Float, val r: Float, val seconds: Float, val ahead: Float)

    /**
     * Everything the dice place, thrown in the artboard's order from one die, so that the forest
     * here is the forest of the artboard, tree for tree. Cheap enough to be made for the ground
     * and again for the pieces.
     */
    private class Layout {
        val hill = Path()
        val far = Path()
        val mid = Path()
        val side = Path()
        val sideLit = Path()
        val sideFeet = Path()
        val nearLeft = Path()
        val nearRight = Path()
        /** Each x from, x to, y, width and how much shows. */
        val shimmer = ArrayList<FloatArray>()
        val reeds = Path()
        val cattails = ArrayList<RectF>()
        val grass = Path()
        /** Each a shaft and how much of it shows. */
        val rays = ArrayList<Pair<Path, Float>>()
        val flies = ArrayList<Fly>()
        /** Each x, y, radius and how much shows. */
        val stars = ArrayList<FloatArray>()
    }

    private fun hillY(x: Float) = 538f + 16f * sin(x / 270f + 0.6f) + 9f * sin(x / 101f + 2f)

    private fun layout(): Layout {
        val lay = Layout()
        val dice = Dice(13)
        // A far hill line with tiny pines, almost the color of the sky.
        lay.hill.moveTo(-40f, 640f)
        var x = -40f
        while (x <= 1980f) {
            lay.hill.lineTo(x, hillY(x))
            x += 40f
        }
        lay.hill.lineTo(1980f, 640f)
        lay.hill.close()
        x = -30f
        while (x < 1980f) {
            pine(lay.hill, x, hillY(x) + 6f, 18f + dice.next() * 16f, 11f + dice.next() * 5f, 3)
            x += 13f + dice.next() * 12f
        }
        // The far row, smaller and paler than the ones in front.
        x = -40f
        while (x < 1980f) {
            pine(lay.far, x, 612f, 62f + dice.next() * 58f, 34f + dice.next() * 16f, 4)
            x += 26f + dice.next() * 22f
        }
        // The middle row around the clearing, lower where the pond lies.
        x = -60f
        while (x < 1990f) {
            val clear = x > 600f && x < 1420f
            val h = if (clear) 108f + dice.next() * 52f else 150f + dice.next() * 96f
            pine(lay.mid, x, 664f, h, 66f + dice.next() * 30f, 6)
            x += 56f + dice.next() * 38f
        }
        // Big pines at the edge of the clearing with their trunks showing, and the light on their tips.
        for ((sx, base, h, w) in listOf(
            floatArrayOf(150f, 754f, 392f, 150f), floatArrayOf(392f, 744f, 318f, 120f), floatArrayOf(560f, 734f, 236f, 92f),
            floatArrayOf(1430f, 738f, 270f, 100f), floatArrayOf(1610f, 750f, 360f, 138f),
        )) {
            pine(lay.side, sx, base, h, w, 7, 0.3f)
            lay.sideLit.moveTo(sx - w * 0.12f, base - h + 30f)
            lay.sideLit.lineTo(sx, base - h + 4f)
            lay.sideFeet.addOval(sx + 8f - w * 0.42f, base - 6f, sx + 8f + w * 0.42f, base + 6f, Path.Direction.CW)
        }
        pine(lay.nearLeft, -20f, 900f, 780f, 340f, 9)
        pine(lay.nearRight, 1830f, 900f, 820f, 340f, 9)
        // The light of the hour on the water.
        val cx0 = place[0].coerceIn(760f, 1250f)
        for (i in 0 until 7) {
            val half = (70f - i * 6f) * (0.8f + dice.next() * 0.5f)
            val cx = cx0 + (dice.next() - 0.5f) * 30f
            lay.shimmer.add(floatArrayOf(cx - half, cx + half, 674f + i * 10f, 4f - i * 0.4f, (if (Look.light) 0.5f else 0.4f) - i * 0.04f))
        }
        // Reeds at both ends of the pond, with a few cattails.
        for ((rx, ry, side) in listOf(floatArrayOf(662f, 716f, 1f), floatArrayOf(1342f, 716f, -1f))) {
            for (k in 0 until 9) {
                val rxk = rx + (dice.next() - 0.5f) * 50f
                val h = 40f + dice.next() * 50f
                val lean = side * (dice.next() * 14f - 4f)
                lay.reeds.moveTo(rxk, ry)
                lay.reeds.quadTo(rxk + lean * 0.3f, ry - h * 0.6f, rxk + lean, ry - h)
                if (k % 3 == 0) lay.cattails.add(RectF(rxk + lean - 3.5f, ry - h - 6f, rxk + lean + 3.5f, ry - h + 16f))
            }
        }
        // Grass along the near bank, open where the path comes in.
        x = 0f
        while (x < 1920f) {
            if (x <= 860f || x >= 970f) {
                val by = when {
                    x < 760f -> 772f - x / 760f * 16f
                    x < 1300f -> 757f
                    else -> 756f + (x - 1300f) / 620f * 16f
                }
                val h = 8f + dice.next() * 12f
                val lean = (dice.next() - 0.5f) * 10f
                lay.grass.moveTo(x, by + 2f)
                lay.grass.quadTo(x + lean * 0.4f, by - h * 0.5f, x + lean, by - h)
            }
            x += 9f + dice.next() * 10f
        }
        // Shafts of light, only in the light hours.
        if (Look.light) {
            val (lx, ly) = place
            for (i in 0 until 5) {
                val a = (60f + i * 14f + if (morning) -10f else 0f) * PI.toFloat() / 180f
                val spread = 0.05f
                val ray = Path().apply {
                    moveTo(lx, ly)
                    lineTo(lx + cos(a - spread) * 900f, ly + sin(a - spread) * 900f)
                    lineTo(lx + cos(a + spread) * 900f, ly + sin(a + spread) * 900f)
                    close()
                }
                lay.rays.add(ray to 0.5f + dice.next() * 0.5f)
            }
        }
        for (i in 0 until (if (night) 22 else 12)) {
            val r = 1.8f + dice.next() * 1.6f
            lay.flies.add(Fly(380f + dice.next() * 1240f, 540f + dice.next() * 240f, r, floatArrayOf(4f, 6f, 8f)[i % 3], i * 0.7f))
        }
        for (i in 0 until 70) lay.stars.add(floatArrayOf(dice.next() * 1920f, dice.next() * 440f, 0.8f + dice.next() * 1.5f, 0.3f + dice.next() * 0.6f))
        return lay
    }

    // ----- the ground: sky, light, the far planes -----

    override fun ground(canvas: Canvas) {
        val lay = layout()
        val p = paint()
        val sky0 = if (Look.light) mix(Look.wall2, Look.wallBase, 0.35f) else mix(Look.wall3, Look.wallBase, if (night) 0.5f else 0.7f)
        val sky1 = mix(Look.wall4, Look.wallBase, if (Look.light) 0.4f else 0.45f)
        val sky2 = mix(light, air, if (Look.light) 0.5f else 0.3f)
        p.shader = LinearGradient(0f, 0f, 0f, 1080f, intArrayOf(sky0, sky1, sky2), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null

        if (night) for ((sx, sy, r, shown) in lay.stars) {
            p.color = alpha(0xFFECEEFF.toInt(), shown)
            canvas.drawCircle(sx, sy, r, p)
        }

        // The light of the hour: a wide glow, and the disc as soft as the farthest hill, which
        // stands in front of it. A sharp sun over a soft distance looked pasted on (06.12.2026).
        val (lx, ly, lr) = place
        val halo = lr * (if (night) 5.5f else 7f)
        p.shader = RadialGradient(
            lx, ly, halo,
            intArrayOf(alpha(light, glare * 0.95f), alpha(light, glare * 0.55f), alpha(light, glare * 0.12f), alpha(light, 0f)),
            floatArrayOf(0f, 0.08f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(lx, ly, halo, p)
        p.shader = null
        p.color = light
        canvas.drawCircle(lx, ly, lr, Depth.soft(p, Depth.FAR))
        p.maskFilter = null

        for ((ray, shown) in lay.rays) {
            p.shader = LinearGradient(0f, ly, 0f, ly + 900f, alpha(light, 0.22f * shown), alpha(light, 0f), Shader.TileMode.CLAMP)
            canvas.drawPath(ray, p)
        }
        p.shader = null

        canvas.drawPath(lay.hill, Depth.soft(paint().apply { color = hillColor }, Depth.FAR))
        air(canvas, 470f, 140f)
        canvas.drawPath(lay.far, Depth.soft(paint().apply { color = farColor }, 1.2f))
    }

    /** A breath of the air of the hour between two planes, so they part. */
    private fun air(canvas: Canvas, top: Float, height: Float) {
        val c = mistColor
        val p = paint()
        p.shader = LinearGradient(0f, top, 0f, top + height, intArrayOf(alpha(c, 0f), alpha(c, 0.16f), alpha(c, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-40f, top, 1960f, top + height, p)
    }

    /**
     * Towards the bottom, where the shelf of favorites lies, the picture darkens a little and
     * calms down. Drawn into each sheet that reaches down there, clipped to what the sheet holds,
     * instead of as a sheet of its own the size of the screen's lower third.
     */
    private fun calm(canvas: Canvas) {
        val c = floorNear
        val p = paint()
        p.shader = LinearGradient(0f, 770f, 0f, 1080f, intArrayOf(alpha(c, 0f), alpha(c, 0.32f), alpha(c, 0.55f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-80f, 770f, 2000f, 1080f, p)
    }

    // ----- the clearing: middle row, floor, pond, the big pines, the near bank -----

    private val pond = Path().apply {
        moveTo(640f, 706f)
        cubicTo(656f, 676f, 840f, 664f, 1000f, 664f)
        cubicTo(1180f, 664f, 1350f, 676f, 1362f, 704f)
        cubicTo(1372f, 732f, 1190f, 748f, 1000f, 748f)
        cubicTo(810f, 748f, 626f, 736f, 640f, 706f)
        close()
    }

    /** The water mirrors what stands behind it, upside down and flattened, as a pond seen from a little above. */
    private val mirror = Matrix().apply { setValues(floatArrayOf(1f, 0f, 0f, 0f, -0.42f, 943f, 0f, 0f, 1f)) }

    private fun drawClearing(canvas: Canvas, lay: Layout) {
        val p = paint()
        // The middle row is soft as a whole, together with its shadow, as the artboard's group.
        Depth.softly(canvas, RectF(-80f, 392f, 2000f, 672f), 0.7f) {
            Wallpaper.shadow(it, lay.mid, 0f, -8f, 6f, Look.wallShadow * 0.6f)
            it.drawPath(lay.mid, paint().apply { color = midColor })
        }
        air(canvas, 500f, 160f)

        val floor = Path().apply {
            moveTo(-40f, 652f)
            cubicTo(400f, 640f, 800f, 650f, 1200f, 646f)
            cubicTo(1600f, 642f, 1700f, 652f, 1960f, 646f)
            lineTo(1960f, 1120f); lineTo(-40f, 1120f); close()
        }
        p.shader = LinearGradient(0f, 645f, 0f, 1120f, floorFar, floorNear, Shader.TileMode.CLAMP)
        canvas.drawPath(floor, p)

        Wallpaper.shadow(canvas, pond, 0f, -6f, 6f, Look.wallShadow * 0.7f)
        val pondTop = mix(light, air, 0.35f)
        val pondBottom = mix(Look.wall3, air, 0.6f)
        p.shader = LinearGradient(0f, 664f, 0f, 748f, pondTop, pondBottom, Shader.TileMode.CLAMP)
        canvas.drawPath(pond, p)
        p.shader = null
        canvas.save()
        canvas.clipPath(pond)
        canvas.concat(mirror)
        canvas.drawPath(lay.mid, paint().apply { color = alpha(midColor, 0.45f) })
        canvas.restore()

        canvas.drawPath(Path().apply { moveTo(664f, 694f); cubicTo(740f, 674f, 870f, 667f, 1000f, 667f); cubicTo(1140f, 667f, 1270f, 674f, 1336f, 694f) }, line(2.5f, alpha(light, 0.35f)))
        val shimmer = line(1f, light)
        for ((x1, x2, y, w, shown) in lay.shimmer) {
            shimmer.strokeWidth = w
            shimmer.color = alpha(light, shown)
            canvas.drawLine(x1, y, x2, y, shimmer)
        }
        val reed = mix(deep, Look.wall2, 0.75f)
        canvas.drawPath(lay.reeds, line(3f, reed))
        p.color = reed
        for (c in lay.cattails) canvas.drawRoundRect(c, 3.5f, 3.5f, p)

        // The big pines, their shadows on the floor first.
        Wallpaper.shadow(canvas, lay.sideFeet, 0f, 0f, 6f, Look.wallShadow * 1.1f)
        Wallpaper.shadow(canvas, lay.side, 10f, 6f, 6f, Look.wallShadow * 0.7f)
        p.color = sideColor
        canvas.drawPath(lay.side, p)
        canvas.drawPath(lay.sideLit, line(2f, alpha(light, 0.28f)).apply { strokeCap = Paint.Cap.BUTT })

        // The near bank: a path leads in and fades out under the shelf, grass and stones at its edge.
        p.color = bankColor
        canvas.drawPath(Path().apply {
            moveTo(-40f, 772f)
            cubicTo(300f, 764f, 560f, 756f, 760f, 756f)
            cubicTo(900f, 755f, 1100f, 758f, 1300f, 756f)
            cubicTo(1500f, 756f, 1700f, 766f, 1960f, 772f)
            lineTo(1960f, 1120f); lineTo(-40f, 1120f); close()
        }, p)
        val way = mix(mix(Look.wall3, air, 0.45f), light, 0.82f)
        p.shader = LinearGradient(0f, 757f, 0f, 880f, alpha(way, 0.9f), alpha(way, 0f), Shader.TileMode.CLAMP)
        canvas.drawPath(Path().apply {
            moveTo(884f, 757f)
            cubicTo(878f, 790f, 830f, 850f, 700f, 1080f)
            lineTo(1160f, 1080f)
            cubicTo(1030f, 850f, 960f, 790f, 944f, 757f)
            close()
        }, p)
        p.shader = null
        canvas.drawPath(lay.grass, line(2.5f, bankColor))
        val stone = mix(mix(Color.rgb(150, 146, 140), Look.wall3, 0.5f), Color.BLACK, if (Look.light) 0.85f else 0.6f)
        val lit = line(2f, alpha(light, 0.4f))
        for ((sx, sy, w, h) in listOf(floatArrayOf(600f, 774f, 26f, 14f), floatArrayOf(640f, 778f, 15f, 9f), floatArrayOf(1268f, 770f, 20f, 11f), floatArrayOf(1050f, 790f, 12f, 7f))) {
            Wallpaper.shadow(canvas, Path().apply { addOval(sx - w * 1.1f, sy - 3f, sx + w * 1.1f, sy + 5f, Path.Direction.CW) }, 0f, 0f, 6f, Look.wallShadow * 1.4f)
            p.color = stone
            canvas.drawPath(Path().apply { moveTo(sx - w, sy); cubicTo(sx - w, sy - h * 1.2f, sx + w * 0.6f, sy - h * 1.3f, sx + w, sy); close() }, p)
            canvas.drawPath(Path().apply { moveTo(sx - w * 0.7f, sy - h * 0.6f); cubicTo(sx - w * 0.4f, sy - h, sx + w * 0.1f, sy - h, sx + w * 0.4f, sy - h * 0.95f) }, lit)
        }
        calm(canvas)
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
        // Where its feet meet the ground the shadow is darkest and sharp, so the boar stands rather than floats.
        p.color = alpha(Color.BLACK, (Look.wallShadow * 1.3f).coerceAtMost(1f))
        canvas.drawOval(6f - 78f, 1f - 4f, 6f + 78f, 1f + 4f, p)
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
        // The bristles along the back.
        val bristle = line(3f, boarDark)
        val ridge = floatArrayOf(-70f, -90f, -62f, -100f, -54f, -92f, -46f, -104f, -38f, -95f, -28f, -106f, -18f, -97f, -8f, -107f, 2f, -98f, 12f, -106f, 22f, -97f, 32f, -103f, 40f, -96f)
        canvas.drawPath(Path().apply { moveTo(ridge[0], ridge[1]); var i = 2; while (i < ridge.size) { lineTo(ridge[i], ridge[i + 1]); i += 2 } }, bristle)
        canvas.drawPath(Path().apply { moveTo(80f, -60f); cubicTo(90f, -58f, 92f, -48f, 86f, -44f) }, bristle)
        canvas.drawPath(Path().apply { moveTo(-72f, -88f); cubicTo(-50f, -104f, -10f, -106f, 30f, -98f) }, line(2.5f, alpha(light, 0.62f)))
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
        canvas.drawPath(Path().apply { moveTo(-134f, -38f); cubicTo(-140f, -48f, -136f, -56f, -128f, -55f) }, line(3.5f, mix(Color.WHITE, Look.wall1, 0.85f)))
        // The light along the snout, as along the back.
        canvas.drawPath(Path().apply { moveTo(-74f, -90f); cubicTo(-96f, -88f, -117f, -70f, -136f, -53f) }, line(2.5f, alpha(light, 0.5f)))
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
        val lay = layout()
        val out = ArrayList<Piece>()
        // A shooting star now and then, high in the sky, right of the clock (20.11.2026).
        if (night) out.add(shootingStar())
        val m = mists
        // The mist between the ridges stays at every hour now: it is what parts the far rows from the middle one.
        if (m[0] > 0.01f) out.add(mist(520f, 160f, m[0], 70f, 120f))
        out.add(Sheet(RectF(-80f, 340f, 2000f, 1080f)) { drawClearing(it, lay) })
        out.add(fish())
        if (m[1] > 0.01f) out.add(mist(640f, 110f, m[1], 55f, -140f))
        out.add(Sheet(RectF(1400f, 670f, 1640f, 810f)) { drawBoar(it) })
        out.add(Sheet(RectF(1360f, 660f, 1480f, 770f), move = { t, mx -> mx.setRotate(root(t), 1460f, 720f) }) { drawBoarHead(it) })
        for ((tree, left) in listOf(lay.nearLeft to true, lay.nearRight to false)) {
            val b = RectF()
            tree.computeBounds(b, true)
            val pivotX = if (left) -20f else 1830f
            val seconds = if (left) 9f else 11f
            out.add(
                Sheet(RectF(b.left - 40f, b.top - 20f, b.right + 40f, 1080f), move = { t, mx -> mx.setRotate(Scene.swing(t, seconds, 0.5f), pivotX, 900f) }) {
                    Wallpaper.shadow(it, tree, if (left) 16f else -16f, 10f, 12f, Look.wallShadow * 0.9f)
                    it.drawPath(tree, paint().apply { color = deep })
                    it.save()
                    it.clipPath(tree)
                    calm(it)
                    it.restore()
                },
            )
        }
        if (!Look.light) out.add(glowing(lay.flies))
        if (m[2] > 0.01f) out.add(mist(730f, 110f, m[2], 85f, 100f))
        // The ferns, nearest of all, rooted below the edge, sway around their roots.
        val ferns = listOf(
            Triple(fern(floatArrayOf(30f, 910f, -60f, 300f, 44f), floatArrayOf(40f, 915f, -90f, 330f, 30f), floatArrayOf(16f, 915f, -116f, 240f, -26f), floatArrayOf(70f, 910f, -32f, 250f, 34f), floatArrayOf(110f, 920f, -74f, 220f, 46f)), 40f, 8f),
            Triple(fern(floatArrayOf(1890f, 910f, -120f, 300f, -44f), floatArrayOf(1880f, 915f, -90f, 320f, -30f), floatArrayOf(1904f, 915f, -64f, 240f, 26f), floatArrayOf(1850f, 910f, -148f, 250f, -34f)), 1880f, 10f),
        )
        for ((fern, pivotX, seconds) in ferns) {
            val b = RectF()
            fern.computeBounds(b, true)
            val color = fernColor
            out.add(
                Sheet(RectF(b.left.coerceAtLeast(-20f) - 4f, b.top - 4f, b.right.coerceAtMost(1940f) + 4f, b.bottom + 4f), move = { t, mx -> mx.setRotate(Scene.swing(t, seconds, 0.5f), pivotX, 900f) }) {
                    it.drawPath(fern, paint().apply { this.color = color })
                },
            )
        }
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
    private fun glowing(flies: List<Fly>): Live {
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
        val flyHalos = flies.map { f ->
            Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(f.x, f.y, f.r * 6f, alpha(glow, 0.7f), alpha(glow, 0f), Shader.TileMode.CLAMP) }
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
            flies.forEachIndexed { i, f ->
                val shown = 0.1f + 0.9f * (1 + cos(turn * (t + f.ahead) / f.seconds)) / 2
                flyHalos[i].alpha = (shown * 255).toInt()
                canvas.drawCircle(f.x, f.y, f.r * 6f, flyHalos[i])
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
