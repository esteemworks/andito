package io.github.esteemworks.andito

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Lisboa ("Telhados"): the roofs of Lisbon at dusk, with a grey tomcat lying on the ridge of the near roof and a
 * black cat sitting beside him (01.12.2026: a black cat, a grey tomcat, something Portuguese; a first
 * version with a car was dropped). Strings of paper flags of the Santos Populares run from a white chimney across
 * the roofs. Behind, in sheets: three rows of houses of the Alfama running down to the river, the church of São
 * Vicente with its two towers and dome, the castle of São Jorge on its green hill, the Tagus and the red bridge
 * small before the light.
 *
 * What moves: the cloud drifts, the river glints, every flag sways on its own, the black cat blinks, two gulls fly
 * by. After dark the windows, the castle, the bridge and little bulbs on the strings are lit, and the cats' eyes glow.
 *
 * Paper with depth (artboard LisboaPaper, 12.2026): the depth comes from haze and from the city itself. The sky with
 * its light and the far shore with the Tagus are the softest (2), the bridge 1.5, the castle hill 1.3; then the
 * city steps down to the river in four terraces, small, pale and plain far up (1, then 0.6) and big and full of
 * colour near, the nearest with shutters, canal tiles and azulejos, standing only at the sides so the view stays
 * open. A band of the horizon's air lies between the layers. Everything far sits a little higher than before; the
 * morning sun stands low on the left, the evening sun low on the right. The rows of tiles on the near roof grow
 * towards the bottom, and under the shelf the roof's own gradient settles over them. The cats and the gulls are
 * as they were.
 *
 * The cats are traced from public-domain silhouettes on Wikimedia Commons ("Sitting cat silhouette with eye",
 * "House Cat Silhouette (NIH BioArt 207 - 630537)"). Drawn first in Claude Design (artboard Lisboa).
 */
object Lisboa : Picture("lisboa", "Lisboa") {

    private val night get() = Look.phase == Phase.NIGHT
    private val dark get() = !Look.light
    private val warm get() = mix(Look.wall1, Look.wall4, 0.6f)
    private val air get() = mix(Look.wall4, Look.wallBase, 0.5f)
    private val skyAir get() = mix(Look.wall4, Look.wallBase, if (Look.light) 0.55f else 0.42f)
    private val horizon get() = mix(Look.wall1, Look.wallBase, if (Look.light) 0.6f else 0.5f)

    private val light: Int
        get() = when (Look.phase) {
            Phase.NIGHT -> 0xFFE9ECFF.toInt()
            Phase.DAY -> mix(Color.WHITE, 0xFFFFE2A0.toInt(), 0.55f)
            Phase.MORNING -> mix(Color.WHITE, 0xFFFFC27A.toInt(), 0.40f)
            Phase.EVENING -> mix(Color.WHITE, warm, 0.42f)
        }

    private val place: FloatArray
        get() = when (Look.phase) {
            Phase.MORNING -> floatArrayOf(720f, 318f, 70f)
            Phase.DAY -> floatArrayOf(1350f, 170f, 56f)
            Phase.EVENING -> floatArrayOf(1300f, 356f, 84f)
            Phase.NIGHT -> floatArrayOf(1320f, 200f, 48f)
        }

    /** A thing of its own colour in that city: lit by the hour, and the farther ([near] 0), the more of the air. */
    private fun seen(c: Int, near: Float): Int {
        val lit = when {
            Look.light -> mix(c, light, 0.82f)
            night -> mix(c, Look.wall3, 0.3f)
            else -> mix(c, mix(Look.wall3, warm, 0.45f), 0.6f)
        }
        return mix(lit, air, 0.25f + near * 0.75f)
    }

    private val lamp get() = mix(Color.WHITE, Color.rgb(255, 196, 120), 0.45f)
    private val terracotta = Color.rgb(200, 92, 56)
    private val tile get() = seen(terracotta, 1f)

    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private fun stroke(width: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }

    private fun poly(vararg xy: Float) = Path().apply {
        moveTo(xy[0], xy[1])
        var i = 2
        while (i < xy.size) { lineTo(xy[i], xy[i + 1]); i += 2 }
        close()
    }

    // ----- the ground -----

    /** Air between the layers: a band of the horizon's colour 160 high from [top], 0 to 16 % to 0, times [strength]. */
    private fun airBand(canvas: Canvas, top: Float, strength: Float = 1f) {
        val p = paint()
        p.shader = LinearGradient(0f, top, 0f, top + 160f, intArrayOf(alpha(horizon, 0f), alpha(horizon, 0.16f * strength), alpha(horizon, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(-20f, top, 1940f, top + 160f, p)
    }

    override fun ground(canvas: Canvas) {
        val p = paint()
        p.shader = LinearGradient(0f, 0f, 0f, 1080f, intArrayOf(Look.wallBase, skyAir, horizon), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        val (lx, ly, lr) = Triple(place[0], place[1], place[2])
        val glare = if (night) 0.16f else if (Look.light) 0.5f else 0.34f
        val glareR = lr * (if (night) 5f else 7f)
        p.shader = RadialGradient(lx, ly, glareR, intArrayOf(alpha(light, glare), alpha(light, glare * 0.3f), alpha(light, 0f)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1920f, 1080f, p)
        p.shader = null
        if (night) {
            val dice = Dice(41)
            for (i in 0 until 70) {
                val x = dice.next() * 1920f
                val y = dice.next() * 380f
                val r = 0.8f + dice.next() * 1.5f
                p.color = alpha(0xFFECEEFF.toInt(), 0.3f + dice.next() * 0.6f)
                canvas.drawCircle(x, y, r, p)
            }
        }
        // The light: a paper disc before three larger sheets, each casting its shadow on the sky. Sheets
        // and disc are as soft as the farthest things (2); the glow laid over them is bright at the disc
        // and falls away fast.
        val ring = if (Look.light) mix(light, horizon, 0.55f) else mix(light, skyAir, 0.3f)
        val rim = if (night) mix(light, Look.wall4, 0.82f) else mix(light, if (Look.light) Color.rgb(255, 168, 96) else warm, if (Look.light) 0.45f else 0.7f)
        val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        val far = Depth.soft(paint(), Depth.FAR)
        for ((k, o) in listOf(3.6f to 0.36f, 2.5f to 0.5f, 1.65f to 0.7f)) {
            shade.maskFilter = BlurMaskFilter(24f, BlurMaskFilter.Blur.NORMAL)
            shade.color = alpha(Color.BLACK, (Look.wallShadow * 0.5f).coerceIn(0f, 1f))
            canvas.drawCircle(lx, ly + 14f, lr * k, shade)
            far.color = alpha(ring, o)
            canvas.drawCircle(lx, ly, lr * k, far)
        }
        p.shader = RadialGradient(
            lx, ly, glareR,
            intArrayOf(alpha(light, glare * 1.9f), alpha(light, glare * 1.1f), alpha(light, glare * 0.24f), alpha(light, 0f)),
            floatArrayOf(0f, 0.08f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(lx, ly, glareR, p)
        p.shader = null
        shade.maskFilter = BlurMaskFilter(12f, BlurMaskFilter.Blur.NORMAL)
        shade.color = alpha(Color.BLACK, (Look.wallShadow * 0.9f).coerceIn(0f, 1f))
        canvas.drawCircle(lx, ly + 8f, lr, shade)
        // The gradient's middle is kept off the middle of a pixel: a pixel exactly there came out black or
        // white on the Chromecast, a speck in the disc on the workbench's half-size sheets.
        far.shader = RadialGradient(lx - lr * 0.25f + 0.3f, ly - lr * 0.25f + 0.3f, lr * 1.3f, light, rim, Shader.TileMode.CLAMP)
        canvas.drawCircle(lx, ly, lr, far)

        // Everything far sits a little higher, so the terraces have room to step down to the river:
        // the far shore and the river as soft as the sky, the bridge, a thin motif, a little less.
        canvas.save()
        canvas.translate(0f, -36f)
        Depth.softly(canvas, RectF(880f, 444f, 1940f, 574f), Depth.FAR) { c ->
            val q = paint()
            q.color = mix(mix(Look.wall2, Look.wall3, 0.5f), air, 0.3f)
            c.drawPath(Path().apply { moveTo(900f, 470f); cubicTo(1100f, 452f, 1300f, 458f, 1500f, 450f); cubicTo(1700f, 444f, 1840f, 452f, 1940f, 448f); lineTo(1940f, 486f); lineTo(900f, 486f); close() }, q)
            q.shader = LinearGradient(0f, 484f, 0f, 574f, mix(mix(light, horizon, 0.3f), skyAir, 0.7f), mix(Look.wall3, air, 0.55f), Shader.TileMode.CLAMP)
            c.drawRect(880f, 484f, 1940f, 574f, q)
        }
        Depth.softly(canvas, RectF(1030f, 398f, 1530f, 506f), 1.5f) { drawBridge(it) }
        airBand(canvas, 480f)
        canvas.restore()

        canvas.save()
        canvas.translate(0f, -30f)
        Depth.softly(canvas, RectF(220f, 360f, 1140f, 742f), 1.3f) { castleHill(it) }
        canvas.restore()
        airBand(canvas, 510f)

        // The terraces, far to near: each as soft as its distance, with the air laid over it.
        for (row in terraces()) {
            val plan = row.plan
            val b = RectF()
            row.outline.computeBounds(b, true)
            val area = RectF(b.left - 30f, b.top - 24f, b.right, b.bottom + 24f)
            if (plan.soft > 0.5f) Depth.softly(canvas, area, plan.soft) { drawRow(it, row) } else drawRow(canvas, row)
            if (plan.airO > 0f) airBand(canvas, plan.airY, plan.airO)
        }
    }

    private fun drawBridge(canvas: Canvas) {
        val p = paint()
        val bridge = seen(Color.rgb(206, 64, 42), 0.15f)
        canvas.drawPath(Path().apply { moveTo(1040f, 496f); quadTo(1095f, 470f, 1150f, 406f); quadTo(1275f, 520f, 1400f, 406f); quadTo(1460f, 470f, 1520f, 496f) }, stroke(2.6f, bridge))
        val hangers = Path()
        var hx = 1160f
        while (hx < 1400f) { val t = (hx - 1150f) / 250f; hangers.moveTo(hx, 406f + (1 - (2 * t - 1).pow(2)) * 57f); hangers.lineTo(hx, 496f); hx += 12f }
        canvas.drawPath(hangers, stroke(1f, alpha(bridge, 0.6f)))
        p.color = bridge
        canvas.drawRect(1040f, 496f, 1520f, 503f, p)
        for (x in floatArrayOf(1150f, 1400f)) {
            canvas.drawPath(poly(x - 7, 500f, x - 5, 404f, x - 1, 404f, x - 3, 500f), p)
            canvas.drawPath(poly(x + 3, 500f, x + 1, 404f, x + 5, 404f, x + 7, 500f), p)
            canvas.drawRect(x - 7, 412f, x + 7, 417f, p)
            canvas.drawRect(x - 7, 450f, x + 7, 455f, p)
        }
        if (dark) {
            p.color = lamp
            var bx = 1050f
            while (bx <= 1510f) { canvas.drawCircle(bx, 494f, 1.8f, p); bx += 24f }
        }
    }

    /** The castle's hill, before it is lifted by 30. It runs down to 740, behind the terraces. */
    private fun hillPath() = Path().apply {
        moveTo(260f, 620f); cubicTo(340f, 560f, 420f, 480f, 520f, 456f); cubicTo(600f, 440f, 820f, 438f, 920f, 452f)
        cubicTo(1000f, 466f, 1060f, 520f, 1120f, 600f); lineTo(1120f, 740f); lineTo(260f, 740f); close()
    }

    private fun castleHill(canvas: Canvas) {
        val hill = hillPath()
        Wallpaper.shadow(canvas, hill, -10f, -8f, 12f, Look.wallShadow * 0.6f)
        val p = paint()
        p.shader = LinearGradient(0f, 440f, 0f, 740f, seen(Color.rgb(96, 128, 84), 0.35f), seen(Color.rgb(60, 84, 60), 0.45f), Shader.TileMode.CLAMP)
        canvas.drawPath(hill, p)
        p.shader = null
        val castle = Path()
        val edge = Path()
        fun crenels(x0: Float, x1: Float, y: Float) { var x = x0; while (x < x1 - 4) { castle.addRect(x, y - 6, x + 5, y, Path.Direction.CW); x += 10f } }
        castle.addRect(560f, 432f, 900f, 458f, Path.Direction.CW)
        crenels(560f, 900f, 432f)
        edge.moveTo(560f, 432f); edge.lineTo(900f, 432f)
        for ((x, w, y) in listOf(Triple(580f, 28f, 404f), Triple(660f, 34f, 392f), Triple(770f, 30f, 398f), Triple(860f, 26f, 408f))) {
            castle.addRect(x, y, x + w, 440f, Path.Direction.CW)
            crenels(x, x + w, y)
            edge.moveTo(x, y); edge.lineTo(x + w, y)
        }
        p.color = seen(Color.rgb(214, 196, 168), 0.35f)
        canvas.drawPath(castle, p)
        canvas.drawPath(edge, stroke(2f, alpha(light, 0.55f)))
        if (dark) {
            p.shader = RadialGradient(720f, 470f, 230f, alpha(lamp, 0.4f), alpha(lamp, 0f), Shader.TileMode.CLAMP)
            canvas.save(); canvas.scale(1f, 60f / 230f, 720f, 470f); canvas.drawCircle(720f, 470f, 230f, p); canvas.restore()
            p.shader = null
        }
    }

    private val facades = intArrayOf(Color.rgb(246, 242, 234), Color.rgb(244, 214, 150), Color.rgb(236, 196, 196), Color.rgb(214, 226, 236), Color.rgb(250, 236, 206), Color.rgb(226, 236, 214))
    private val shutTones = intArrayOf(Color.rgb(54, 120, 92), Color.rgb(52, 94, 150), Color.rgb(150, 70, 52), Color.rgb(70, 110, 120))

    /**
     * One terrace: its foot runs from [b0] at the left edge down to [b1] at the right, so the rows
     * step down to the river; houses [h0] to [h1] high and [w0] to [w1] wide, from [x0]. [near] says
     * how much colour and detail they carry. With [church], São Vicente stands there, [cs] its size;
     * with [shut], the houses are the nearest, with shutters and sills, and stand only at the sides.
     */
    private class Plan(
        val b0: Float, val b1: Float, val h0: Float, val h1: Float, val w0: Float, val w1: Float, val near: Float, val x0: Float,
        val soft: Float, val airY: Float, val airO: Float, val church: Float = 0f, val cs: Float = 0f, val shut: Boolean = false,
    ) {
        fun baseAt(x: Float) = b0 + (b1 - b0) * (x / 1920f).coerceIn(0f, 1f)
    }

    private val plans = listOf(
        Plan(506f, 560f, 13f, 22f, 15f, 26f, 0.1f, 300f, soft = 1f, airY = 450f, airO = 1f),
        Plan(560f, 604f, 22f, 36f, 26f, 42f, 0.36f, -40f, soft = 0.6f, airY = 500f, airO = 0.8f, church = 1470f, cs = 0.55f),
        // The artboard makes this row 0.3 soft, which the platform cannot show; it stays sharp.
        Plan(618f, 654f, 38f, 58f, 42f, 66f, 0.66f, -40f, soft = 0f, airY = 560f, airO = 0.4f),
        Plan(720f, 720f, 166f, 196f, 150f, 190f, 1f, -60f, soft = 0f, airY = 0f, airO = 0f, shut = true),
    )

    /** Where the nearest terrace leaves the view to the river open. */
    private const val GAP_FROM = 250f
    private const val GAP_TO = 1650f

    private class House(val x: Float, val w: Float, val y: Float, val base: Float, val ridge: Float, val hip: Boolean, val fill: Int, val lit: Boolean, val shutter: Int)

    private class Row(val plan: Plan, val houses: List<House>, val outline: Path, val church: Float)

    /**
     * The terraces of houses, laid out from the artboard's dice. It draws the river's glints and the
     * trees on the hill (hidden behind the houses, so not drawn here) from the same dice first.
     */
    private fun terraces(): List<Row> {
        val dice = Dice(37)
        repeat(52) { dice.next() }
        return plans.map { plan ->
            val houses = ArrayList<House>()
            val outline = Path().apply { moveTo(plan.x0, plan.baseAt(plan.x0) + 40f) }
            var church = -1f
            var x = plan.x0
            while (x < 1960f) {
                if (plan.shut && x > GAP_FROM && x < GAP_TO) {
                    outline.lineTo(x, plan.b0 + 40f); outline.lineTo(GAP_TO, plan.b0 + 40f)
                    x = GAP_TO
                    continue
                }
                if (plan.church > 0f && church < 0f && abs(x - plan.church) < 40f) {
                    church = x
                    val top = plan.baseAt(x) - 162f * plan.cs
                    outline.lineTo(x, top); outline.lineTo(x + 150f * plan.cs, top)
                    x += 150f * plan.cs
                    continue
                }
                val base = plan.baseAt(x)
                val w = plan.w0 + dice.next() * (plan.w1 - plan.w0)
                val h = plan.h0 + dice.next() * (plan.h1 - plan.h0)
                val y = base - h
                val fill = seen(facades[(dice.next() * facades.size).toInt().coerceAtMost(facades.size - 1)], plan.near)
                val hip = dice.next() < 0.55f
                val ridge = y - (6f + 16f * plan.near) - dice.next() * 8f * plan.near
                val lit = dark && dice.next() < 0.55f
                val shutter = seen(shutTones[(dice.next() * shutTones.size).toInt().coerceAtMost(shutTones.size - 1)], plan.near)
                houses.add(House(x, w, y, base, ridge, hip, fill, lit, shutter))
                outline.lineTo(x, ridge); outline.lineTo(x + w, ridge)
                x += w
            }
            outline.lineTo(1960f, plan.b1 + 40f)
            outline.close()
            Row(plan, houses, outline, church)
        }
    }

    /** The blue and white tiles one of the near houses wears. */
    private fun azulejos(): Shader {
        val tile = Bitmap.createBitmap(14, 14, Bitmap.Config.ARGB_8888)
        val c = Canvas(tile)
        val p = paint()
        val white = seen(Color.rgb(238, 242, 248), 1f)
        p.color = white; c.drawRect(0f, 0f, 14f, 14f, p)
        p.color = seen(Color.rgb(46, 96, 178), 1f); c.drawPath(poly(7f, 1.5f, 12.5f, 7f, 7f, 12.5f, 1.5f, 7f), p)
        p.color = white; c.drawCircle(7f, 7f, 1.6f, p)
        return BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    /**
     * One terrace: walls, a shaded side, windows, terracotta roofs lit on one side; on the near ones
     * the canal tiles of the roofs, on the nearest shutters, sills and azulejos; and São Vicente.
     */
    private fun drawRow(canvas: Canvas, row: Row) {
        val plan = row.plan
        val near = plan.near
        Wallpaper.shadow(canvas, row.outline, -10f, -10f, 12f, Look.wallShadow * 0.7f)
        val p = paint()
        val roofFill = seen(terracotta, near)
        val roofDark = mix(roofFill, Color.BLACK, 0.72f)
        val edgeAlpha = if (Look.light) 0.55f else 0.4f
        val edge = stroke(1.8f, alpha(light, edgeAlpha))
        val dim = alpha(mix(Look.wall3, Color.BLACK, 0.5f), (if (Look.light) 0.6f else 0.85f) * (0.55f + near * 0.45f))
        val ribs = stroke(1.6f, alpha(roofDark, 0.45f)).apply { strokeCap = Paint.Cap.BUTT }
        val sill = stroke(2f, alpha(light, 0.6f)).apply { strokeCap = Paint.Cap.BUTT }
        for (hs in row.houses) {
            val x = hs.x
            val w = hs.w
            val y = hs.y
            val base = hs.base
            p.color = hs.fill
            canvas.drawRect(x, y, x + w, base + 60f, p)
            p.color = alpha(Color.BLACK, if (Look.light) 0.1f else 0.25f)
            canvas.drawRect(x + w - 6f, y, x + w, base + 60f, p)
            if (plan.shut && x < 0f) {
                val tiles = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = azulejos(); alpha = (0.85f * 255).toInt() }
                canvas.drawRect(x, y, x + w - 6f, base, tiles)
            }
            if (near > 0.2f) {
                val ww = 3f + near * 9f
                val wh = 5f + near * 13f
                val per = if (plan.shut) ww * 2 + 30f else ww + 6f + near * 10f
                val cols = maxOf(1, ((w - 12f) / per).toInt())
                val step = (w - 12f) / cols
                val gapY = if (plan.shut) 22f else 5f + near * 8f
                val sills = Path()
                var wy = y + 6f + near * 12f
                while (wy < base - wh - 8f - (if (plan.shut) 30f else 0f)) {
                    for (c in 0 until cols) {
                        val wx = x + 6f + c * step + (step - ww) / 2
                        p.color = if (hs.lit) alpha(lamp, 0.95f) else dim
                        canvas.drawRoundRect(wx, wy, wx + ww, wy + wh, 1f, 1f, p)
                        if (plan.shut) {
                            p.color = hs.shutter
                            canvas.drawRect(wx - ww * 0.55f - 2f, wy, wx - 2f, wy + wh, p)
                            canvas.drawRect(wx + ww + 2f, wy, wx + ww * 1.55f + 2f, wy + wh, p)
                            sills.moveTo(wx - 4f, wy + wh + 2f); sills.lineTo(wx + ww + 4f, wy + wh + 2f)
                        }
                    }
                    wy += wh + gapY
                }
                if (plan.shut) canvas.drawPath(sills, sill)
            }
            val ridge = hs.ridge
            p.color = roofFill
            if (hs.hip) canvas.drawPath(poly(x - 4, y + 2, x + w * 0.24f, ridge, x + w * 0.76f, ridge, x + w + 4, y + 2), p)
            else canvas.drawPath(poly(x - 4, y + 2, x + w / 2, ridge - 4, x + w + 4, y + 2), p)
            if (near > 0.6f) {
                // Canal tiles on the near roofs: ribs from the ridge down to the eave.
                val lines = Path()
                var tx = x + 3f
                while (tx < x + w) {
                    val ty = if (hs.hip) {
                        if (tx < x + w * 0.24f) y + 2 + (ridge - y - 2) * (tx - x + 4) / (w * 0.24f + 4)
                        else if (tx > x + w * 0.76f) ridge + (y + 2 - ridge) * (tx - x - w * 0.76f) / (w * 0.24f + 4)
                        else ridge
                    } else {
                        if (tx < x + w / 2) y + 2 + (ridge - 4 - y - 2) * (tx - x + 4) / (w / 2 + 4)
                        else ridge - 4 + (y + 2 - ridge + 4) * (tx - x - w / 2) / (w / 2 + 4)
                    }
                    if (y + 2 - ty > 4) { lines.moveTo(tx, ty + 2); lines.lineTo(tx, y + 1) }
                    tx += if (plan.shut) 9f else 7f
                }
                canvas.drawPath(lines, ribs)
            }
            p.color = roofDark
            if (hs.hip) {
                canvas.drawPath(poly(x + w * 0.76f, ridge, x + w + 4, y + 2, x + w * 0.6f, y + 2), p)
                canvas.drawPath(Path().apply { moveTo(x - 4, y + 2); lineTo(x + w * 0.24f, ridge); lineTo(x + w * 0.76f, ridge) }, edge)
            } else {
                canvas.drawPath(poly(x + w / 2, ridge - 4, x + w + 4, y + 2, x + w * 0.55f, y + 2), p)
                canvas.drawPath(Path().apply { moveTo(x - 4, y + 2); lineTo(x + w / 2, ridge - 4) }, edge)
            }
        }
        if (row.church >= 0f) {
            // São Vicente de Fora, up on its hill: a white front between two square towers, a dome behind.
            val k = plan.cs
            val cx = row.church
            val w = 150f * k
            val base = plan.baseAt(cx)
            val top = base - 96f * k
            val dome = cx + w / 2
            val front = Path().apply {
                moveTo(cx, base); lineTo(cx, top - 50 * k); lineTo(cx + 34 * k, top - 50 * k); lineTo(cx + 34 * k, top); lineTo(cx + w - 34 * k, top)
                lineTo(cx + w - 34 * k, top - 50 * k); lineTo(cx + w, top - 50 * k); lineTo(cx + w, base); close()
                addArc(RectF(dome - 34 * k, top - 30 * k, dome + 34 * k, top + 30 * k), 180f, 180f)
                addRect(dome - 3 * k, top - 44 * k, dome + 3 * k, top - 30 * k, Path.Direction.CW)
                addPath(poly(cx + 4 * k, top - 50 * k, cx + 17 * k, top - 66 * k, cx + 30 * k, top - 50 * k))
                addPath(poly(cx + w - 30 * k, top - 50 * k, cx + w - 17 * k, top - 66 * k, cx + w - 4 * k, top - 50 * k))
            }
            p.color = seen(Color.rgb(246, 244, 238), near + 0.12f)
            canvas.drawPath(front, p)
            val lit = Path().apply {
                moveTo(cx, top - 50 * k); lineTo(cx + 34 * k, top - 50 * k)
                arcTo(RectF(dome - 34 * k, top - 30 * k, dome + 34 * k, top + 30 * k), 180f, 90f, true)
            }
            canvas.drawPath(lit, stroke(2f, alpha(light, edgeAlpha)))
        }
    }

    // ----- the near roof, the chimney, the cats -----

    private fun drawRoof(canvas: Canvas) {
        Wallpaper.shadow(canvas, Path().apply { addRect(-20f, 700f, 1940f, 1120f, Path.Direction.CW) }, 0f, -12f, 12f, Look.wallShadow * 0.8f)
        val p = paint()
        val roofShader = { LinearGradient(0f, 700f, 0f, 1120f, mix(tile, light, 0.85f), mix(tile, Color.BLACK, 0.55f), Shader.TileMode.CLAMP) }
        p.shader = roofShader()
        canvas.drawRect(-20f, 700f, 1940f, 1120f, p)
        p.shader = null
        // The rows of round tiles grow towards the bottom: the roof comes nearer.
        val rows = Path()
        val lit = Path()
        var y = 720f
        var r = 0
        var k = 1f
        while (y < 1000f) {
            val tw = 30f * k
            val th = 9f * k
            var x = -20f - (r % 2) * tw / 2
            while (x < 1950f) {
                rows.moveTo(x, y); rows.arcTo(RectF(x, y - th, x + tw, y + th), 180f, -180f)
                lit.moveTo(x + tw * 0.2f, y - 14f * k); lit.lineTo(x + tw * 0.2f, y - 4f * k)
                x += tw
            }
            r++
            k *= 1.2f
            y += 20f * k
        }
        canvas.drawPath(rows, stroke(3f, alpha(mix(tile, Color.BLACK, 0.6f), 0.7f)))
        canvas.drawPath(lit, stroke(2f, alpha(light, 0.35f)))
        p.color = mix(tile, light, 0.75f)
        canvas.drawRoundRect(-20f, 690f, 1940f, 706f, 8f, 8f, p)
        canvas.drawLine(-20f, 692f, 1940f, 692f, stroke(2.4f, alpha(light, 0.6f)))
        // The chimney, white with a little tiled cap and two slits.
        val chimney = poly(1388f, 704f, 1388f, 612f, 1468f, 612f, 1468f, 704f)
        Wallpaper.shadow(canvas, chimney, 10f, 4f, 6f, Look.wallShadow * 0.9f)
        val white = seen(Color.rgb(246, 242, 234), 1f)
        p.color = white; canvas.drawPath(chimney, p)
        p.color = mix(white, Color.BLACK, 0.8f); canvas.drawRect(1452f, 612f, 1468f, 704f, p)
        p.color = alpha(mix(Look.wall3, Color.BLACK, 0.3f), 0.55f)
        canvas.drawRect(1396f, 626f, 1460f, 632f, p); canvas.drawRect(1396f, 640f, 1460f, 644f, p)
        p.color = mix(tile, light, 0.9f)
        canvas.drawPath(Path().apply { moveTo(1374f, 616f); cubicTo(1394f, 600f, 1410f, 590f, 1428f, 584f); cubicTo(1446f, 590f, 1462f, 600f, 1482f, 616f); close() }, p)
        p.color = mix(tile, Color.BLACK, 0.55f); canvas.drawRect(1374f, 616f, 1482f, 621f, p)
        // Calm under the shelf: the roof's own gradient settles over the lowest tile rows. Nothing but
        // the roof lies down there, so it is laid on the roof's sheet.
        val fade = LinearGradient(0f, 780f, 0f, 1120f, intArrayOf(0x00FFFFFF, alpha(Color.WHITE, 0.85f), alpha(Color.WHITE, 0.92f)), floatArrayOf(0f, 0.26f, 1f), Shader.TileMode.CLAMP)
        p.shader = ComposeShader(roofShader(), fade, PorterDuff.Mode.DST_IN)
        canvas.drawRect(-20f, 780f, 1940f, 1120f, p)
        p.shader = null
    }

    private val SIT = floatArrayOf(0.459f, 0f, 0.4642f, 0.0052f, 0.4642f, 0.0297f, 0.459f, 0.0558f, 0.4852f, 0.0663f, 0.5009f, 0.0803f, 0.5305f, 0.1291f, 0.5515f, 0.1501f, 0.5567f, 0.164f, 0.555f, 0.1798f, 0.5445f, 0.1955f, 0.5305f, 0.2024f, 0.4904f, 0.2094f, 0.4747f, 0.2182f, 0.4607f, 0.2356f, 0.4887f, 0.2845f, 0.4974f, 0.3159f, 0.5026f, 0.3595f, 0.5009f, 0.3962f, 0.4904f, 0.4415f, 0.4764f, 0.4782f, 0.4625f, 0.5009f, 0.4485f, 0.5393f, 0.4398f, 0.5794f, 0.4346f, 0.63f, 0.4346f, 0.6928f, 0.4415f, 0.7609f, 0.4485f, 0.7923f, 0.4695f, 0.8255f, 0.4729f, 0.8464f, 0.4642f, 0.8517f, 0.4328f, 0.8517f, 0.4154f, 0.8394f, 0.2653f, 0.8394f, 0.1431f, 0.8499f, 0.1222f, 0.8569f, 0.1117f, 0.8691f, 0.1187f, 0.8883f, 0.1501f, 0.9162f, 0.1885f, 0.9389f, 0.2286f, 0.9511f, 0.2862f, 0.9581f, 0.3665f, 0.9581f, 0.4101f, 0.9529f, 0.445f, 0.9442f, 0.4817f, 0.9284f, 0.4991f, 0.9162f, 0.5271f, 0.8796f, 0.5445f, 0.8674f, 0.5532f, 0.8709f, 0.5515f, 0.8918f, 0.5428f, 0.9145f, 0.5288f, 0.9354f, 0.4904f, 0.9668f, 0.4468f, 0.986f, 0.4188f, 0.993f, 0.356f, 1f, 0.3141f, 1f, 0.2531f, 0.9948f, 0.2059f, 0.986f, 0.1606f, 0.9721f, 0.1099f, 0.9459f, 0.0838f, 0.925f, 0.0663f, 0.9058f, 0.0541f, 0.8883f, 0.0384f, 0.8534f, 0.0332f, 0.829f, 0.0332f, 0.7976f, 0.0209f, 0.7714f, 0.0052f, 0.7173f, 0f, 0.6771f, 0f, 0.6387f, 0.0087f, 0.5812f, 0.0279f, 0.5131f, 0.0576f, 0.4468f, 0.0785f, 0.4136f, 0.0908f, 0.3979f, 0.1291f, 0.363f, 0.2373f, 0.2949f, 0.2757f, 0.26f, 0.3037f, 0.2234f, 0.3211f, 0.1902f, 0.3298f, 0.1675f, 0.3386f, 0.1152f, 0.349f, 0.0873f, 0.37f, 0.0646f, 0.3997f, 0.0506f, 0.4241f, 0.0262f)
    private val LIE = floatArrayOf(1.6279f, 0f, 1.6512f, 0f, 1.6512f, 0.0969f, 1.6318f, 0.2558f, 1.6008f, 0.3217f, 1.6047f, 0.3876f, 1.6124f, 0.4109f, 1.6085f, 0.5155f, 1.593f, 0.5659f, 1.5775f, 0.5853f, 1.5775f, 0.6047f, 1.562f, 0.6124f, 1.5543f, 0.6318f, 1.5426f, 0.6357f, 1.4922f, 0.7054f, 1.4729f, 0.7752f, 1.4729f, 0.8333f, 1.4845f, 0.845f, 1.5853f, 0.8605f, 1.6318f, 0.8876f, 1.6434f, 0.9109f, 1.6434f, 0.938f, 1.624f, 0.9729f, 1.5969f, 0.9845f, 1.4922f, 0.9845f, 1.4264f, 0.9729f, 1.407f, 0.9845f, 1.2868f, 1f, 1.1008f, 1f, 0.2713f, 0.9496f, 0.1705f, 0.9419f, 0.1085f, 0.9225f, 0.0078f, 0.8178f, 0f, 0.7558f, 0.0155f, 0.7093f, 0.0581f, 0.6434f, 0.0969f, 0.5116f, 0.1628f, 0.4109f, 0.2054f, 0.3605f, 0.2752f, 0.3217f, 0.3411f, 0.2636f, 0.4496f, 0.2054f, 0.5155f, 0.1822f, 0.5194f, 0.1667f, 0.5543f, 0.1705f, 0.5775f, 0.1667f, 0.593f, 0.155f, 0.624f, 0.155f, 0.6395f, 0.1357f, 0.6705f, 0.1357f, 0.7209f, 0.1628f, 0.7248f, 0.1357f, 0.7519f, 0.1357f, 0.7636f, 0.155f, 0.7791f, 0.155f, 0.7946f, 0.1705f, 0.7984f, 0.1512f, 0.8217f, 0.1512f, 0.9225f, 0.2442f, 0.9767f, 0.2752f, 1.0039f, 0.2829f, 1.0116f, 0.2752f, 1.0116f, 0.1938f, 1f, 0.1434f, 1f, 0.0969f, 1.0116f, 0.0388f, 1.0233f, 0.0155f, 1.0736f, 0.0194f, 1.1047f, 0.0388f, 1.1473f, 0.0775f, 1.155f, 0.0775f, 1.2132f, 0.1434f, 1.2403f, 0.1473f, 1.3023f, 0.1395f, 1.4225f, 0.155f, 1.4961f, 0.1085f, 1.5465f, 0.0581f)

    /** A traced outline at [x], [y], [size] high. With [flatTail] the tail in front of the paws is laid flat. */
    private fun outline(pts: FloatArray, x: Float, y: Float, size: Float, flatTail: Boolean) = Path().apply {
        var i = 0
        while (i < pts.size) {
            val px = pts[i]
            var py = pts[i + 1]
            if (flatTail && py > 0.85f) py = 0.85f + (py - 0.85f) * 0.25f
            if (i == 0) moveTo(x + px * size, y + py * size) else lineTo(x + px * size, y + py * size)
            i += 2
        }
        close()
    }

    /**
     * The cats sit right in front of the nearest houses, and in the evening light they were hardly to be told
     * from them (seen on a Grundig, 05.12.2026). So each has a soft halo that sets it off from the walls behind,
     * dark around the grey tomcat and of the sky's light around the black cat, and the light of the sky runs
     * further down its outline.
     */
    private fun catHalo(canvas: Canvas, path: Path, glow: Boolean) {
        val halo = Paint(Paint.ANTI_ALIAS_FLAG)
        halo.color = if (glow) alpha(light, if (Look.light) 0.35f else 0.3f) else alpha(Color.BLACK, if (Look.light) 0.3f else 0.6f)
        halo.maskFilter = android.graphics.BlurMaskFilter(12f, android.graphics.BlurMaskFilter.Blur.OUTER)
        canvas.drawPath(path, halo)
    }

    private fun catRim(canvas: Canvas, path: Path, top: Float, size: Float) {
        val rim = stroke(2.6f, light)
        rim.shader = LinearGradient(0f, top, 0f, top + size * 0.6f, alpha(light, 0.95f), alpha(light, 0f), Shader.TileMode.CLAMP)
        canvas.drawPath(path, rim)
    }

    private fun drawTomcat(canvas: Canvas) {
        val x = 520f; val y = 621f; val s = 72f
        val body = outline(LIE, x, y, s, false)
        catHalo(canvas, body, glow = false)
        Wallpaper.shadow(canvas, body, 2f, 4f, 4f, Look.wallShadow * 0.9f)
        val p = paint()
        // A plain grey of his own, lighter than the walls behind him, with only a touch of the picture's
        // colors: mixed far into them he took on the tone of the houses and vanished among them. The
        // share in mix() is that of the grey (in 0.20.1 it was read the other way, and he came out lilac).
        val grey0 = if (Look.light) mix(Color.rgb(150, 154, 162), light, 0.7f) else mix(Color.rgb(178, 180, 190), Look.wall3, if (night) 0.7f else 0.6f)
        val grey1 = if (Look.light) Color.rgb(70, 74, 82) else mix(Color.rgb(84, 86, 96), Look.wall3, 0.55f)
        p.shader = LinearGradient(0f, y, 0f, y + s, grey0, grey1, Shader.TileMode.CLAMP)
        canvas.drawPath(body, p)
        p.shader = null
        canvas.save()
        canvas.clipPath(body)
        val bands = Path()
        for ((a, b) in listOf(0.42f to 0.46f, 0.62f to 0.64f, 0.82f to 0.84f, 1.02f to 1.04f, 0.24f to 0.28f)) {
            bands.moveTo(x + a * s, y + 0.2f * s); bands.cubicTo(x + (a - 0.04f) * s, y + 0.45f * s, x + (a - 0.02f) * s, y + 0.7f * s, x + b * s, y + 0.97f * s)
        }
        canvas.drawPath(bands, stroke(5f, alpha(grey1, 0.5f)))
        canvas.restore()
        catRim(canvas, body, y, s)
        val line = stroke(1.8f, grey1)
        canvas.drawPath(Path().apply {
            moveTo(x + 1.43f * s, y + 0.43f * s); quadTo(x + 1.465f * s, y + 0.46f * s, x + 1.5f * s, y + 0.43f * s)
            moveTo(x + 1.53f * s, y + 0.43f * s); quadTo(x + 1.565f * s, y + 0.46f * s, x + 1.6f * s, y + 0.43f * s)
        }, line)
        val whisker = stroke(1f, alpha(Color.WHITE, 0.55f))
        canvas.drawLine(x + 1.5f * s, y + 0.56f * s, x + 1.36f * s, y + 0.53f * s, whisker)
        canvas.drawLine(x + 1.5f * s, y + 0.58f * s, x + 1.37f * s, y + 0.6f * s, whisker)
        canvas.drawLine(x + 1.58f * s, y + 0.56f * s, x + 1.72f * s, y + 0.52f * s, whisker)
        canvas.drawLine(x + 1.58f * s, y + 0.58f * s, x + 1.72f * s, y + 0.6f * s, whisker)
    }

    private const val CAT_X = 700f
    private const val CAT_Y = 590f
    private const val CAT_S = 120f

    private fun drawBlackCat(canvas: Canvas) {
        val body = outline(SIT, CAT_X, CAT_Y, CAT_S, true)
        catHalo(canvas, body, glow = true)
        Wallpaper.shadow(canvas, body, 6f, 2f, 5f, Look.wallShadow * 0.9f)
        canvas.drawPath(body, paint().apply { color = Color.rgb(18, 18, 22) })
        catRim(canvas, body, CAT_Y, CAT_S)
    }

    // ----- the pieces -----

    override fun pieces(): List<Piece> {
        val out = ArrayList<Piece>()
        // The cloud is 2 soft, as the sky behind it, as a whole sheet.
        out.add(Sheet(RectF(840f, 190f, 1440f, 320f), move = { t, m -> m.setTranslate(Scene.breath(t, 110f, 90f), 0f) }, soft = Depth.FAR) { drawCloud(it) })
        out.addAll(glints())
        out.add(flags())
        out.add(Sheet(RectF(-20f, 570f, 1940f, 1080f)) { drawRoof(it) })
        // Room around the cats for their halo.
        out.add(Sheet(RectF(490f, 590f, 670f, 716f)) { drawTomcat(it) })
        out.add(Sheet(RectF(676f, 566f, 796f, 716f)) { drawBlackCat(it) })
        out.add(eye())
        // The two gulls climb gently over the moon, below the bar at the top right, and leave the
        // picture at its top edge, right of the clock. Their way used to end in the middle, short
        // of the clock, and they vanished there in the open sky (seen on a Grundig, 05.12.2026).
        out.add(
            flock(
                listOf(Bird(0f, 0f, 20f), Bird(46f, -20f, 16f, 0.84f, 4.7f)),
                if (Look.light) mix(Look.wall3, Color.BLACK, 0.5f) else mix(Color.WHITE, Look.wall3, 0.6f),
                50f, 8f, fromX = 1980f, fromY = 300f, toX = 700f, toY = -70f,
            ),
        )
        return out
    }

    private fun drawCloud(canvas: Canvas) {
        val c0 = 880f; val cy = 290f; val w = 520f
        val path = Path()
        fun bar(x: Float, y: Float, bw: Float, h: Float) = path.addRoundRect(x, y, x + bw, y + h, h / 2, h / 2, Path.Direction.CW)
        bar(c0, cy - 28, w, 28f); bar(c0 + w * 0.14f, cy - 48, w * 0.56f, 28f); bar(c0 + w * 0.36f, cy - 66, w * 0.26f, 26f); bar(c0 + w * 0.62f, cy - 36, w * 0.3f, 22f)
        Wallpaper.shadow(canvas, path, 0f, 14f, 12f, Look.wallShadow * 0.55f)
        val p = paint()
        p.color = mix(Color.WHITE, mix(light, skyAir, 0.6f), if (Look.light) 0.9f else 0.35f)
        canvas.drawPath(path, p)
        p.color = mix(light, skyAir, if (Look.light) 0.8f else 0.42f)
        canvas.save(); canvas.translate(0f, 3f); canvas.drawPath(path, p); canvas.restore()
    }

    /**
     * The glints on the river below the light, in two groups that come and go. They lie as far as
     * the shore and are as soft (2), so each group is a sheet of its own, blurred once, that only
     * fades. As in the artboard they lie behind the hill and the first terrace, and under the bands
     * of air, which take up to a third of the lowest strokes.
     */
    private fun glints(): List<Sheet> {
        // The artboard draws them first from the dice the houses are laid out with.
        val dice = Dice(37)
        val lx = place[0].coerceIn(980f, 1860f)
        val rows = Array(2) { ArrayList<FloatArray>() }
        for (i in 0 until 8) {
            val y = 490f + i * 9f - 36f
            val half = (70f - i * 6f) * (0.6f + dice.next() * 0.5f)
            val c = lx + (dice.next() - 0.5f) * 30f
            rows[i % 2].add(floatArrayOf(c - half, y, c + half, 3.2f - i * 0.2f, (0.7f - i * 0.06f) * (1f - 0.3f * i / 7f)))
        }
        val hill = hillPath().apply { offset(0f, -30f) }
        val first = terraces()[0].outline
        return (0 until 2).map { g ->
            Sheet(
                RectF(lx - 100f, 446f, lx + 100f, 524f),
                shine = { t -> 0.25f + 0.75f * (1 + cos(2 * PI.toFloat() * (t + g * 1.7f) / (if (g == 0) 3.4f else 4.6f))) / 2 },
                soft = Depth.FAR,
            ) { canvas ->
                canvas.save()
                canvas.clipRect(880f, 448f, 1940f, 538f)
                canvas.clipOutPath(hill)
                canvas.clipOutPath(first)
                val line = stroke(3f, light)
                for (l in rows[g]) {
                    line.strokeWidth = l[3]
                    line.color = alpha(light, l[4])
                    canvas.drawLine(l[0], l[1], l[2], l[1], line)
                }
                canvas.restore()
            }
        }
    }

    /** The two strings of flags; every flag sways on its own. Small bulbs glow on them after dark. */
    private fun flags(): Live {
        class Flag(val x: Float, val y: Float, val color: Int, val ahead: Float)
        val tones = intArrayOf(Color.rgb(214, 44, 52), Color.rgb(244, 196, 44), Color.rgb(44, 150, 92), Color.rgb(44, 112, 196), Color.rgb(246, 244, 238))
        val dice = Dice(61)
        val lines = ArrayList<Path>()
        val list = ArrayList<Flag>()
        val bulbs = ArrayList<FloatArray>()
        fun string(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float, n: Int) {
            fun at(t: Float) = floatArrayOf((1 - t) * (1 - t) * x0 + 2 * (1 - t) * t * cx + t * t * x1, (1 - t) * (1 - t) * y0 + 2 * (1 - t) * t * cy + t * t * y1)
            lines.add(Path().apply { moveTo(x0, y0); quadTo(cx, cy, x1, y1) })
            for (i in 1 until n) {
                val q = at(i.toFloat() / n)
                list.add(Flag(q[0], q[1], seen(tones[i % tones.size], 0.95f), dice.next() * 3f))
                if (i % 3 == 0) { val b = at((i + 0.5f) / n); bulbs.add(floatArrayOf(b[0], b[1] + 2f)) }
            }
        }
        string(1390f, 618f, 900f, 690f, -20f, 548f, 34)
        string(1466f, 618f, 1720f, 676f, 1940f, 590f, 12)
        val cord = stroke(1.6f, alpha(mix(Look.wall3, Color.BLACK, 0.4f), 0.8f))
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val tri = Path()
        val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        val bulb = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lamp }
        val halo = alpha(lamp, 0.8f)
        val turn = 2 * PI.toFloat()
        return Live { canvas, t ->
            for (l in lines) canvas.drawPath(l, cord)
            for (f in list) {
                val a = 7f * sin(turn * (t + f.ahead) / 3.2f)
                tri.rewind(); tri.moveTo(-11f, 0f); tri.lineTo(11f, 0f); tri.lineTo(0f, 30f); tri.close()
                fill.color = f.color
                canvas.save(); canvas.translate(f.x, f.y); canvas.rotate(a); canvas.drawPath(tri, fill); canvas.restore()
            }
            if (dark) {
                val shown = 0.6f + 0.4f * (1 + cos(turn * t / 4f)) / 2
                for (b in bulbs) {
                    glow.shader = RadialGradient(b[0], b[1], 14f, alpha(halo, 0.8f * shown), alpha(halo, 0f), Shader.TileMode.CLAMP)
                    canvas.drawCircle(b[0], b[1], 14f, glow)
                    canvas.drawCircle(b[0], b[1], 3f, bulb)
                }
            }
        }
    }

    /** The black cat's eye, which blinks now and then. */
    private fun eye(): Live {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (dark) Color.rgb(214, 240, 110) else Color.rgb(176, 206, 74) }
        val cx = CAT_X + 0.508f * CAT_S
        val cy = CAT_Y + 0.104f * CAT_S
        return Live { canvas, t ->
            val k = (t % 7f) / 7f
            val open = if (k in 0.96f..1f) (kotlin.math.abs(k - 0.98f) / 0.02f).coerceIn(0.1f, 1f) else 1f
            canvas.drawOval(cx - 0.02f * CAT_S, cy - 0.011f * CAT_S * open, cx + 0.02f * CAT_S, cy + 0.011f * CAT_S * open, p)
        }
    }
}
