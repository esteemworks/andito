package io.github.esteemworks.andito

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

/**
 * The background pictures, drawn once in code from the colors in [Look]. Each one takes the
 * colors of the time of day. They are drawn at the size of the screen and then only shown, so
 * what is spent here costs nothing while the screen is in use.
 *
 * What makes them hold up on a large screen, learned on the TV:
 * - A shadow is drawn as a step of its own, a dark blurred copy of the shape. Android's shadow
 *   layer takes the colors of the shape's gradient instead of the shadow color, which turns every
 *   shadow into a colored glow.
 * - A shape has more than one gradient: its color along its length, a light side and a dark
 *   side across it, and a thin edge of light where it faces up.
 * - Wide gradients show steps on a TV panel. A fine grain over the whole picture hides them.
 * - The upper left stays calm for the clock. The lower part lies under glass, so what matters
 *   in a picture happens in the upper right.
 * - Depth comes from haze and color first, from the scenery second and from mild blur last, and
 *   all blur is paid while drawing, never per frame: see [Depth].
 */
object Wallpaper {

    /** The pictures drawn the new way, as sheets (see [Picture]), and those still drawn the old way here. */
    val kinds: List<String> get() = (listOf("bloom", "flow", "glow", "plain").filter { Pictures.of(it) == null } + Pictures.all.map { it.id })

    /** Every picture with the name the settings show for it. */
    val names: List<Pair<String, String>> get() = kinds.map { id -> id to (Pictures.of(id)?.name ?: id.replaceFirstChar { it.uppercase() }) }

    fun render(kind: String, width: Int, height: Int): Bitmap {
        Pictures.of(kind)?.let { return Pictures.still(it, width, height) }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val s = width / 1920f
        canvas.save()
        canvas.scale(s, s)
        when (kind) {
            "flow" -> flow(canvas)
            "dunes" -> dunes(canvas)
            "glow" -> glow(canvas)
            "plain" -> plain(canvas)
            else -> bloom(canvas)
        }
        canvas.restore()
        grain(canvas, width, height)
        return bitmap
    }

    // ----- shared -----

    fun fill() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    /** The ground of a picture: the base color with a breath of its own colors, so it is never flat. */
    private fun ground(canvas: Canvas, x: Float, y: Float) {
        canvas.drawColor(Look.wallBase)
        field(canvas, x, y, 1400f, Look.wall2, if (Look.light) 0.20f else 0.16f)
        field(canvas, 0.05f, 1.0f, 1100f, Look.wall3, if (Look.light) 0.14f else 0.12f)
    }

    fun field(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int, strength: Float) {
        val paint = fill()
        paint.shader = RadialGradient(
            1920f * x, 1080f * y, radius,
            intArrayOf(alpha(color, strength), alpha(color, strength * 0.5f), alpha(color, 0f)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, paint)
    }

    /** The shadow a shape casts on what lies behind it: the shape again, dark, blurred and moved. */
    fun shadow(canvas: Canvas, path: Path, dx: Float, dy: Float, blur: Float, strength: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = alpha(Color.BLACK, strength.coerceIn(0f, 1f))
        paint.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        canvas.save()
        canvas.translate(dx, dy)
        canvas.drawPath(path, paint)
        canvas.restore()
    }

    /** A fine grain in light and dark specks. It breaks up the steps a panel shows in wide gradients. */
    fun grain(canvas: Canvas, width: Int, height: Int, onlyOnWhatIsThere: Boolean = false) {
        val paint = Paint()
        paint.shader = BitmapShader(grainTile(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        // A part of a scene has clear surroundings, and those stay clear.
        if (onlyOnWhatIsThere) paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    fun grainTile(): Bitmap {
        // Large enough that the eye finds no repeat in it: a small tile showed as a faint check in a calm sky.
        val size = 512
        val random = Random(7)
        val pixels = IntArray(size * size) {
            val v = random.nextInt(256)
            // Around the middle nothing, towards the ends a speck of white or black, never more than 3.5 percent.
            val amount = (kotlin.math.abs(v - 128) / 128f) * 0.035f
            alpha(if (v > 128) Color.WHITE else Color.BLACK, amount)
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    // ----- Bloom -----

    private const val LEAF_LEFT = 1150f
    private const val LEAF_TOP = 25f
    private const val LEAF_RIGHT = 1850f

    // The fan is drawn around a point far below its leaves, in a measure of its own, and then
    // set into the window the screen leaves open: above the shelf, right of the clock, below the
    // bar. FAN is the turning point in the fan's measure, SET where it lies on the screen.
    private const val FAN_X = 1500f
    private const val FAN_Y = 1150f
    private const val SET_X = 1290f
    private const val SET_Y = 790f
    private const val FAN_SIZE = 0.62f

    private class Leaf(val angle: Float, val colors: IntArray, val stops: FloatArray)

    private fun leafShape() = Path().apply {
        val split = LEAF_TOP + 775f
        arcTo(RectF(LEAF_LEFT, LEAF_TOP, LEAF_RIGHT, LEAF_TOP + 1550f), 180f, 180f)
        arcTo(RectF(LEAF_LEFT, split - 475f, LEAF_RIGHT, split + 475f), 0f, 180f)
        close()
    }

    private fun leaves() = listOf(
        Leaf(-64f, intArrayOf(Look.wall2, Look.wall3, Look.wall3), floatArrayOf(0f, 0.7f, 1f)),
        Leaf(-41f, intArrayOf(Look.wall1, Look.wall2, Look.wall3), floatArrayOf(0f, 0.45f, 1f)),
        Leaf(-18f, intArrayOf(Look.wall4, Look.wall1, Look.wall2), floatArrayOf(0f, 0.4f, 0.85f)),
        Leaf(5f, intArrayOf(Look.wall1, Look.wall2, Look.wall3), floatArrayOf(0f, 0.5f, 1f)),
        Leaf(28f, intArrayOf(Look.wall4, Look.wall2, Look.wall3), floatArrayOf(0f, 0.55f, 1f)),
    )

    /** One leaf, standing upright in the fan's own measure, with the shadow it casts. */
    private fun leaf(canvas: Canvas, shape: Path, it: Leaf) {
        val paint = fill()
        // The shadow falls to the left, onto the leaf before this one.
        shadow(canvas, shape, -64f, 28f, 110f, Look.wallShadow)
        shadow(canvas, shape, -18f, 8f, 28f, Look.wallShadow * 0.45f)
        paint.shader = LinearGradient(0f, LEAF_TOP, 0f, 1275f, it.colors, it.stops, Shader.TileMode.CLAMP)
        canvas.drawPath(shape, paint)
        // Across the leaf: lit where it faces the light, darker where the next leaf will cover it.
        canvas.save()
        canvas.clipPath(shape)
        paint.shader = LinearGradient(
            LEAF_LEFT, 0f, LEAF_RIGHT, 0f,
            intArrayOf(alpha(Color.WHITE, if (Look.light) 0.20f else 0.12f), alpha(Color.WHITE, 0f), alpha(Color.BLACK, if (Look.light) 0.06f else 0.20f)),
            floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(LEAF_LEFT, LEAF_TOP, LEAF_RIGHT, 1300f, paint)
        canvas.restore()
        // A thin edge of light along the upper rim.
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            shader = LinearGradient(0f, LEAF_TOP, 0f, LEAF_TOP + 520f, alpha(Color.WHITE, if (Look.light) 0.55f else 0.30f), alpha(Color.WHITE, 0f), Shader.TileMode.CLAMP)
        }
        canvas.save()
        canvas.clipPath(shape)
        canvas.drawPath(shape, rim)
        canvas.restore()
    }

    /** Leaves fanned out from one point. Each casts a shadow on the one behind and catches light on its upper edge. */
    private fun bloom(canvas: Canvas) {
        ground(canvas, 0.72f, 0.55f)
        val shape = leafShape()
        canvas.save()
        canvas.translate(SET_X - FAN_X * FAN_SIZE, SET_Y - FAN_Y * FAN_SIZE)
        canvas.scale(FAN_SIZE, FAN_SIZE)
        for (it in leaves()) {
            canvas.save()
            canvas.rotate(it.angle, FAN_X, FAN_Y)
            leaf(canvas, shape, it)
            canvas.restore()
        }
        canvas.restore()
    }

    // ----- Flow -----

    private class Band(val path: Path, val colors: IntArray, val stops: FloatArray)

    private fun bands() = listOf(
        Band(Path().apply {
            moveTo(-100f, 600f); cubicTo(500f, 380f, 900f, 760f, 1350f, 400f); cubicTo(1800f, 40f, 1900f, 60f, 2100f, 120f)
            lineTo(2100f, 330f); cubicTo(1800f, 280f, 1500f, 700f, 1000f, 800f); cubicTo(500f, 900f, 300f, 720f, -100f, 860f); close()
        }, intArrayOf(Look.wall3, Look.wall2, Look.wall1, Look.wall4), floatArrayOf(0f, 0.4f, 0.75f, 1f)),
        Band(Path().apply {
            moveTo(-100f, 780f); cubicTo(400f, 540f, 900f, 920f, 1400f, 540f); cubicTo(1900f, 160f, 2000f, 200f, 2100f, 260f)
            lineTo(2100f, 580f); cubicTo(1800f, 440f, 1500f, 920f, 1000f, 1020f); cubicTo(500f, 1120f, 300f, 900f, -100f, 1060f); close()
        }, intArrayOf(Look.wall2, Look.wall1, Look.wall4, Look.wall2), floatArrayOf(0f, 0.35f, 0.7f, 1f)),
        Band(Path().apply {
            moveTo(500f, 1180f); cubicTo(900f, 900f, 1300f, 1000f, 1600f, 640f); cubicTo(1900f, 280f, 1950f, 300f, 2100f, 380f)
            lineTo(2100f, 700f); cubicTo(1900f, 640f, 1700f, 1000f, 1300f, 1180f); close()
        }, intArrayOf(Look.wall3, Look.wall2, Look.wall1), floatArrayOf(0f, 0.5f, 1f)),
    )

    /** One ribbon with its shadow, its light from above and the bright line along its upper edge. */
    private fun band(canvas: Canvas, it: Band) {
        val paint = fill()
        shadow(canvas, it.path, 0f, 36f, 70f, Look.wallShadow * 0.9f)
        paint.shader = LinearGradient(0f, 0f, 1920f, 340f, it.colors, it.stops, Shader.TileMode.CLAMP)
        canvas.drawPath(it.path, paint)
        // Light from above along the whole ribbon, shade towards its lower edge.
        canvas.save()
        canvas.clipPath(it.path)
        paint.shader = LinearGradient(
            0f, 0f, 0f, 1080f,
            intArrayOf(alpha(Color.WHITE, if (Look.light) 0.26f else 0.16f), alpha(Color.WHITE, 0f), alpha(Color.BLACK, Look.wallShadow * 0.5f)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(-200f, -200f, 2200f, 1300f, paint)
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = alpha(Color.WHITE, if (Look.light) 0.5f else 0.22f)
        }
        // Only the upper edge catches light: the stroke is moved down a little and cut by the ribbon.
        canvas.translate(0f, 2f)
        canvas.drawPath(it.path, rim)
        canvas.restore()
    }

    /** Ribbons that cross the screen from the lower left to the upper right, one lying over the other. */
    private fun flow(canvas: Canvas) {
        ground(canvas, 0.80f, 0.20f)
        for (it in bands()) band(canvas, it)
    }

    // ----- Dunes -----

    private class SkyLight(val x: Float, val y: Float, val r: Float, val color: Int)

    /** Where the light stands, how large it looks (larger near the horizon) and its color. */
    private fun skyLight(): SkyLight {
        val (sx, sy, sr) = when (Look.phase) {
            Phase.MORNING -> Triple(1180f, 400f, 92f)
            Phase.DAY -> Triple(1420f, 170f, 64f)
            Phase.EVENING -> Triple(1560f, 380f, 104f)
            Phase.NIGHT -> Triple(1380f, 190f, 54f)
        }
        // A moon is cool and pale. A sun is warm: nearly white high up, the color of the hour when it stands low.
        val warm = mix(Look.wall1, Look.wall4, 0.6f)
        val color = when (Look.phase) {
            Phase.NIGHT -> 0xFFE9ECFF.toInt()
            Phase.DAY -> mix(Color.WHITE, 0xFFFFE2A0.toInt(), 0.55f)
            Phase.MORNING -> mix(Color.WHITE, 0xFFFFC27A.toInt(), 0.40f)
            Phase.EVENING -> mix(Color.WHITE, warm, 0.42f)
        }
        return SkyLight(sx, sy, sr, color)
    }

    /**
     * A scene: ridges one behind the other under a sun or a moon. The light stands where the time
     * of day puts it, low in the morning and evening, high by day, and the far ridges fade into the air.
     * Without [stars] where a moving scene draws them itself, to let them flicker.
     */
    private fun dunes(canvas: Canvas, stars: Boolean = true) {
        val night = Look.phase == Phase.NIGHT
        // Sky: the base color above, the color of the hour towards the horizon.
        val sky = fill()
        sky.shader = LinearGradient(
            0f, 0f, 0f, 760f,
            intArrayOf(Look.wallBase, mix(Look.wall4, Look.wallBase, if (Look.light) 0.55f else 0.42f), mix(Look.wall1, Look.wallBase, if (Look.light) 0.6f else 0.5f)),
            floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, sky)

        val sky0 = skyLight()
        val sx = sky0.x
        val sy = sky0.y
        val sr = sky0.r
        val lightColor = sky0.color
        val warm = mix(Look.wall1, Look.wall4, 0.6f)
        val halo = fill()
        val glare = if (night) 0.22f else if (Look.light) 0.85f else 0.50f
        halo.shader = RadialGradient(
            sx, sy, sr * (if (night) 5f else 7f),
            intArrayOf(alpha(lightColor, glare), alpha(lightColor, glare * 0.32f), alpha(lightColor, 0f)),
            floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 1920f, 1080f, halo)
        if (night && stars) {
            val star = Paint(Paint.ANTI_ALIAS_FLAG)
            val random = Random(11)
            repeat(90) {
                val x = 420f + random.nextFloat() * 1500f
                val y = random.nextFloat() * 420f
                star.color = alpha(Color.WHITE, 0.25f + random.nextFloat() * 0.55f)
                canvas.drawCircle(x, y, 0.8f + random.nextFloat() * 1.4f, star)
            }
        }
        val disc = fill()
        // In a light sky a pale disc would vanish: its rim takes more of the warm color there.
        val rimColor = if (night) mix(lightColor, Look.wall4, 0.82f) else mix(lightColor, if (Look.light) 0xFFFFA860.toInt() else warm, if (Look.light) 0.45f else 0.70f)
        disc.shader = RadialGradient(sx - sr * 0.25f, sy - sr * 0.25f, sr * 1.3f, lightColor, rimColor, Shader.TileMode.CLAMP)
        canvas.drawCircle(sx, sy, sr, disc)

        // Ridges from far to near. Far ones are pale and flat, near ones dark and high in the wave.
        class Ridge(val base: Float, val swing: Float, val waves: Float, val shift: Float, val near: Float)
        val ridges = listOf(
            Ridge(452f, 34f, 1.1f, 0.6f, 0.0f),
            Ridge(520f, 52f, 0.8f, 2.4f, 0.25f),
            Ridge(610f, 70f, 1.3f, 4.1f, 0.5f),
            Ridge(730f, 90f, 0.9f, 1.3f, 0.75f),
            Ridge(880f, 110f, 1.2f, 3.3f, 1.0f),
        )
        val paint = fill()
        val air = mix(Look.wall4, Look.wallBase, 0.5f)
        for (ridge in ridges) {
            val path = Path()
            path.moveTo(-40f, 1120f)
            var x = -40f
            while (x <= 1960f) {
                val t = x / 1920f
                val y = ridge.base + ridge.swing * sin(t * ridge.waves * 2 * PI.toFloat() + ridge.shift) +
                    ridge.swing * 0.35f * sin(t * ridge.waves * 5.3f * PI.toFloat() + ridge.shift * 2f)
                path.lineTo(x, y)
                x += 12f
            }
            path.lineTo(1960f, 1120f)
            path.close()
            // The nearer a ridge, the deeper its own color; the farther, the more it takes the color of the air.
            val body = mix(mix(Look.wall3, Color.BLACK, if (Look.light) 0.86f else 0.62f), air, 0.25f + ridge.near * 0.75f)
            val crest = mix(mix(Look.wall2, lightColor, 0.7f), air, 0.2f + ridge.near * 0.6f)
            // The haze that lies in front of the ridge behind: the ridge again, a little higher each
            // time and nearly clear. A blurred copy of a shape this wide came out cut off by the blur.
            val haze = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = alpha(Color.BLACK, Look.wallShadow * 0.035f) }
            for (step in 1..10) {
                canvas.save()
                canvas.translate(0f, -step * 3.5f)
                canvas.drawPath(path, haze)
                canvas.restore()
            }
            paint.shader = LinearGradient(
                0f, ridge.base - ridge.swing * 1.4f, 0f, ridge.base + 300f,
                // Four stops in an even fall: with three, the eye found an edge where the slope changed.
                intArrayOf(crest, mix(crest, body, 0.45f), body, mix(body, Color.BLACK, 0.74f)), floatArrayOf(0f, 0.22f, 0.58f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawPath(path, paint)
            // The side turned to the light is brighter: a wide glow from where the sun stands, cut by the ridge.
            canvas.save()
            canvas.clipPath(path)
            paint.shader = RadialGradient(sx, ridge.base, 900f, alpha(lightColor, if (night) 0.10f else 0.22f), alpha(lightColor, 0f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, 1920f, 1080f, paint)
            canvas.restore()
        }
    }

    // ----- Glow and Plain -----

    /** Soft fields of color that run into each other. */
    private fun glow(canvas: Canvas) {
        canvas.drawColor(Look.wallBase)
        field(canvas, 0.78f, 0.28f, 900f, Look.wall1, 1f)
        field(canvas, 0.56f, 0.96f, 1000f, Look.wall4, 1f)
        field(canvas, 1.0f, 0.86f, 900f, Look.wall3, 1f)
        field(canvas, 0.34f, 0.64f, 760f, Look.wall2, 0.7f)
        field(canvas, 0.96f, 0.04f, 620f, Look.wall4, 0.55f)
    }

    /** The plain surface of the mode, with a breath of the accent so the glass has something to hold. */
    private fun plain(canvas: Canvas) {
        canvas.drawColor(Look.PLAIN)
        field(canvas, 0.12f, 0.08f, 1100f, Look.wall1, 0.22f)
        field(canvas, 0.92f, 0.38f, 1200f, Look.wall3, 0.20f)
    }

    // ----- the same pictures, moving -----

    /**
     * A picture as a [Scene]: its ground, and the parts of it that move, each with an idea of
     * its own of how. Bloom's leaves sway around the point they grow from. Flow's ribbons drift
     * against each other. Over the dunes mist passes, the sun or the moon breathes and the stars
     * flicker. Glow's and Plain's fields of color wander.
     *
     * Takes a second or two, and room for the parts: call it away from the screen, and be ready
     * for it not to fit in memory.
     */
    fun scene(kind: String, width: Int, height: Int, glass: String): Scene = Pictures.of(kind)?.let { Pictures.scene(it, width, height, glass) } ?: when (kind) {
        "flow" -> flowScene(width, height, glass)
        "dunes" -> dunesScene(width, height, glass)
        "glow" -> PaintedScene(
            Look.wallBase,
            listOf(
                wandering(0.78f, 0.28f, 900f, Look.wall1, 1f, 150f, 90f, 29f, 43f),
                wandering(0.56f, 0.96f, 1000f, Look.wall4, 1f, -170f, 60f, 37f, 31f),
                wandering(1.0f, 0.86f, 900f, Look.wall3, 1f, 110f, -80f, 41f, 27f),
                wandering(0.34f, 0.64f, 760f, Look.wall2, 0.7f, -130f, 100f, 23f, 47f),
                wandering(0.96f, 0.04f, 620f, Look.wall4, 0.55f, 90f, 70f, 33f, 39f),
            ),
            grainTile(),
        )
        "plain" -> PaintedScene(
            Look.PLAIN,
            listOf(
                wandering(0.12f, 0.08f, 1100f, Look.wall1, 0.22f, 220f, 120f, 47f, 61f),
                wandering(0.92f, 0.38f, 1200f, Look.wall3, 0.20f, -200f, 140f, 53f, 43f),
            ),
            grainTile(),
        )
        else -> bloomScene(width, height, glass)
    }

    /** The ground of a scene at the size of the screen: what [draw] paints, with the grain over it. */
    fun groundOf(width: Int, height: Int, draw: (Canvas) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val k = width / 1920f
        canvas.save()
        canvas.scale(k, k)
        draw(canvas)
        canvas.restore()
        grain(canvas, width, height)
        return bitmap
    }

    /**
     * A part of a scene: what [draw] paints inside [at], on clear ground, as sharp as the screen,
     * or [softness] soft (see [Depth]), blurred here once. Leave room inside [at] for the blur to
     * run out into. The grain comes after the blur, so a soft part has the same grain as a sharp one.
     */
    fun part(at: RectF, k: Float, softness: Float = 0f, grain: Boolean = true, draw: (Canvas) -> Unit): Bitmap {
        val w = kotlin.math.ceil(at.width() * k).toInt().coerceAtLeast(1)
        val h = kotlin.math.ceil(at.height() * k).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.save()
        canvas.scale(k, k)
        canvas.translate(-at.left, -at.top)
        draw(canvas)
        canvas.restore()
        if (softness > 0f) Depth.soften(bitmap, softness * k)
        if (grain) grain(canvas, w, h, onlyOnWhatIsThere = true)
        return bitmap
    }

    /**
     * The same part as glass shows it: small and blurred, with room around it for the blur to run
     * out into. Says which place of the design the small picture covers.
     */
    fun softPart(sharp: Bitmap, at: RectF, glass: String): Pair<Bitmap, RectF> {
        val (across, radius) = softness(glass)
        val d = across / 1920f
        val pad = radius * 3 + 2
        val w = kotlin.math.ceil(at.width() * d).toInt() + 2 * pad
        val h = kotlin.math.ceil(at.height() * d).toInt() + 2 * pad
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(sharp, null, RectF(pad.toFloat(), pad.toFloat(), pad + at.width() * d, pad + at.height() * d), Paint(Paint.FILTER_BITMAP_FLAG))
        val pixels = IntArray(w * h)
        out.getPixels(pixels, 0, w, 0, 0, w, h)
        repeat(3) { boxBlurClear(pixels, w, h, radius) }
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        val room = pad / d
        return out to RectF(at.left - room, at.top - room, at.left - room + w / d, at.top - room + h / d)
    }

    /** A box blur for pictures with clear parts: colors count by how much of them is there, and past the edge lies nothing. */
    private fun boxBlurClear(px: IntArray, w: Int, h: Int, radius: Int) {
        val line = IntArray(maxOf(w, h))
        for (y in 0 until h) {
            for (x in 0 until w) line[x] = px[y * w + x]
            for (x in 0 until w) px[y * w + x] = averageClear(line, x, radius, w)
        }
        for (x in 0 until w) {
            for (y in 0 until h) line[y] = px[y * w + x]
            for (y in 0 until h) px[y * w + x] = averageClear(line, y, radius, h)
        }
    }

    private fun averageClear(line: IntArray, at: Int, radius: Int, size: Int): Int {
        var a = 0
        var r = 0
        var g = 0
        var b = 0
        for (i in (at - radius).coerceAtLeast(0)..(at + radius).coerceAtMost(size - 1)) {
            val c = line[i]
            val there = c ushr 24
            a += there
            r += ((c shr 16) and 0xFF) * there
            g += ((c shr 8) and 0xFF) * there
            b += (c and 0xFF) * there
        }
        if (a == 0) return 0
        return ((a / (2 * radius + 1)) shl 24) or ((r / a) shl 16) or ((g / a) shl 8) or (b / a)
    }

    /** A round field of one color that runs out to nothing, as a small picture to be shown at any size. */
    private fun fieldPicture(color: Int, strength: Float): Bitmap {
        val size = 160
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val paint = fill()
        paint.shader = RadialGradient(
            size / 2f, size / 2f, size / 2f,
            intArrayOf(alpha(color, strength), alpha(color, strength * 0.5f), alpha(color, 0f)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
        Canvas(bitmap).drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        return bitmap
    }

    private fun wandering(x: Float, y: Float, radius: Float, color: Int, strength: Float, reachX: Float, reachY: Float, secondsX: Float, secondsY: Float) =
        PaintedScene.Field(fieldPicture(color, strength), 1920f * x, 1080f * y, radius, reachX, reachY, secondsX, secondsY)

    /** Bloom: every leaf is a part of its own and sways a degree or two around the point the fan grows from, each in its own time. */
    private fun bloomScene(width: Int, height: Int, glass: String): Scene {
        val k = width / 1920f
        val ground = groundOf(width, height) { ground(it, 0.72f, 0.55f) }
        val shape = leafShape()
        fun onScreen(l: Float, t: Float, r: Float, b: Float) = RectF(
            SET_X + (l - FAN_X) * FAN_SIZE, SET_Y + (t - FAN_Y) * FAN_SIZE, SET_X + (r - FAN_X) * FAN_SIZE, SET_Y + (b - FAN_Y) * FAN_SIZE,
        )
        // An upright leaf with the room its shadows take.
        val at = onScreen(LEAF_LEFT - 190f, LEAF_TOP - 120f, LEAF_RIGHT + 110f, 1420f)
        val swings = listOf(13f to 1.5f, 17f to -1.3f, 11f to 1.7f, 19f to -1.4f, 15f to 1.6f)
        val layers = leaves().mapIndexed { i, leaf ->
            val whole = part(at, k) { c ->
                c.translate(SET_X - FAN_X * FAN_SIZE, SET_Y - FAN_Y * FAN_SIZE)
                c.scale(FAN_SIZE, FAN_SIZE)
                leaf(c, shape, leaf)
            }
            val (soft, softAt) = softPart(whole, at, glass)
            // The whole leaf: the shelf rests low on the screen, and then the fan shows down to its foot.
            val sharp = whole
            val (seconds, reach) = swings[i]
            Layer(
                sharp, RectF(at.left, at.top, at.left + sharp.width / k, at.top + sharp.height / k), soft, softAt,
                { t, m -> m.setRotate(leaf.angle + Scene.swing(t, seconds, reach), SET_X, SET_Y) },
            )
        }
        return LayerScene(ground, blur(ground, glass), layers)
    }

    /** Flow: the ribbons drift against each other, a few pixels to and fro and up and down. */
    private fun flowScene(width: Int, height: Int, glass: String): Scene {
        val k = width / 1920f
        val ground = groundOf(width, height) { ground(it, 0.80f, 0.20f) }
        val drifts = listOf(Triple(23f, 26f, 14f), Triple(31f, -22f, 18f), Triple(19f, 18f, -12f))
        val layers = bands().mapIndexed { i, it ->
            val bounds = RectF()
            it.path.computeBounds(bounds, true)
            // The ribbon with its shadow, and no further out than a drifting ribbon can show.
            val at = RectF(
                maxOf(bounds.left - 90f, -70f), maxOf(bounds.top - 90f, -70f),
                minOf(bounds.right + 90f, 1990f), minOf(bounds.bottom + 130f, 1150f),
            )
            val sharp = part(at, k) { c -> band(c, it) }
            val (soft, softAt) = softPart(sharp, at, glass)
            val (seconds, reachX, reachY) = drifts[i]
            Layer(
                sharp, RectF(at.left, at.top, at.left + sharp.width / k, at.top + sharp.height / k), soft, softAt,
                { t, m -> m.setTranslate(Scene.swing(t, seconds, reachX), Scene.swing(t, seconds * 1.37f, reachY)) },
            )
        }
        return LayerScene(ground, blur(ground, glass), layers)
    }

    /**
     * Dunes: the land stands still. The light breathes, slowly, two veils of mist pass between
     * the ridges, and at night each star flickers in its own time.
     */
    private fun dunesScene(width: Int, height: Int, glass: String): Scene {
        val night = Look.phase == Phase.NIGHT
        val ground = groundOf(width, height) { dunes(it, stars = false) }
        val sky = skyLight()
        val layers = ArrayList<Layer>()
        val reach = sky.r * (if (night) 5.5f else 6.5f)
        val glowAt = RectF(sky.x - reach, sky.y - reach, sky.x + reach, sky.y + reach)
        val glow = fieldPicture(sky.color, if (night) 0.30f else 0.50f)
        layers.add(Layer(glow, glowAt, glow, glowAt, { t, m ->
            val s = 1f + Scene.breath(t, 11f, 0.12f)
            m.setScale(s, s, sky.x, sky.y)
        }, { t -> Scene.breath(t, 11f, 1f) }))
        val mist = fieldPicture(mix(sky.color, mix(Look.wall4, Look.wallBase, 0.5f), 0.40f), if (Look.light) 0.55f else 0.30f)
        fun veil(x: Float, y: Float, wide: Float, high: Float, seconds: Float, far: Float): Layer {
            val place = RectF(x - wide, y - high, x + wide, y + high)
            // It comes up out of nothing in the first seconds, so that starting to move is no jump.
            return Layer(mist, place, mist, place, { t, m -> m.setTranslate(Scene.swing(t, seconds, far), 0f) }, { t -> (t / 6f).coerceAtMost(1f) })
        }
        layers.add(veil(700f, 470f, 640f, 70f, 83f, 320f))
        layers.add(veil(1350f, 560f, 720f, 90f, 109f, -280f))

        class Star(val x: Float, val y: Float, val r: Float, val light: Float, val seconds: Float, val start: Float)
        val stars = ArrayList<Star>()
        if (night) {
            // The same stars as in the still picture, each with a time of its own to flicker in.
            val random = Random(11)
            val times = Random(12)
            repeat(90) {
                val x = 420f + random.nextFloat() * 1500f
                val y = random.nextFloat() * 420f
                val light = 0.25f + random.nextFloat() * 0.55f
                val r = 0.8f + random.nextFloat() * 1.4f
                // Lower ones would stand in front of the first ridge, which the still picture draws over them.
                // And none in front of the moon, which the still picture draws after the stars.
                val nearMoon = (x - sky.x) * (x - sky.x) + (y - sky.y) * (y - sky.y) < sky.r * sky.r * 1.6f
                if (y < 395f && !nearMoon) stars.add(Star(x, y, r, light, 3f + times.nextFloat() * 6f, times.nextFloat() * 6.28f))
            }
        }
        val point = Paint(Paint.ANTI_ALIAS_FLAG)
        val fresh: ((Canvas, Float) -> Unit)? = if (stars.isEmpty()) null else { canvas, t ->
            for (star in stars) {
                point.color = alpha(Color.WHITE, star.light * (0.62f + 0.38f * sin(2 * PI.toFloat() * t / star.seconds + star.start)))
                canvas.drawCircle(star.x, star.y, star.r, point)
            }
        }
        return LayerScene(ground, blur(ground, glass), layers, fresh)
    }

    // ----- glass -----

    /** How wide the small copy for the glass is, and how far its blur reaches in it. */
    private fun softness(glass: String) = when (glass) {
        "soft" -> 224 to 3
        "clear" -> 320 to 2
        else -> 160 to 4
    }

    /**
     * A small, strongly blurred copy for the glass. Scaled up with filtering it reads as a wide
     * blur, and it is made once instead of on every frame.
     */
    fun blur(source: Bitmap, glass: String = "frosted"): Bitmap {
        // The width of the small copy decides how wide the blur reads, whatever size the picture
        // has: frosted loses every shape, soft keeps the large ones, clear shows where they lie.
        val (across, radius) = softness(glass)
        val w = across.coerceAtMost(source.width)
        val h = (w * source.height / source.width).coerceAtLeast(9)
        val small = Bitmap.createScaledBitmap(source, w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        repeat(3) { boxBlur(pixels, w, h, radius) }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== source) small.recycle()
        return out
    }

    private fun boxBlur(px: IntArray, w: Int, h: Int, radius: Int) {
        val line = IntArray(maxOf(w, h))
        for (y in 0 until h) {
            for (x in 0 until w) line[x] = px[y * w + x]
            for (x in 0 until w) px[y * w + x] = average(line, x, radius, w)
        }
        for (x in 0 until w) {
            for (y in 0 until h) line[y] = px[y * w + x]
            for (y in 0 until h) px[y * w + x] = average(line, y, radius, h)
        }
    }

    private fun average(line: IntArray, at: Int, radius: Int, size: Int): Int {
        var r = 0
        var g = 0
        var b = 0
        var n = 0
        for (i in (at - radius).coerceAtLeast(0)..(at + radius).coerceAtMost(size - 1)) {
            val c = line[i]
            r += (c shr 16) and 0xFF
            g += (c shr 8) and 0xFF
            b += c and 0xFF
            n++
        }
        return (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
    }
}
