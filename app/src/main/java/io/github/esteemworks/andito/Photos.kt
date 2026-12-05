package io.github.esteemworks.andito

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.ExifInterface
import android.os.Build
import android.os.Environment
import android.util.Log
import java.io.File
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Own pictures as the background. They are read from a folder named "Andito" (or "TV Home", the
 * name the app had before, so a folder made then still counts): under Pictures on
 * the TV, or on any stick or drive that is plugged in, there also at its top. Nothing leaves the
 * TV and no account is asked for; how pictures get into the folder is up to the user (a USB stick,
 * or a copy over the network from a PC).
 */
object Photos {
    const val FOLDER = "Andito"
    private val folders = listOf(FOLDER, "TV Home")
    private val kinds = setOf("jpg", "jpeg", "png", "webp")

    fun permission(): String =
        if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_IMAGES" else Manifest.permission.READ_EXTERNAL_STORAGE

    fun allowed(context: Context) = context.checkSelfPermission(permission()) == PackageManager.PERMISSION_GRANTED

    /** Every picture in the folder, on the TV first, then on what is plugged in, each by name. */
    fun list(context: Context): List<File> {
        if (!allowed(context)) return emptyList()
        val roots = LinkedHashSet<File>()
        @Suppress("DEPRECATION")
        roots.add(Environment.getExternalStorageDirectory())
        // Android names one folder of this app on every volume; four levels up is the volume itself.
        for (dir in context.getExternalFilesDirs(null)) {
            var volume: File? = dir
            repeat(4) { volume = volume?.parentFile }
            volume?.let(roots::add)
        }
        val out = ArrayList<File>()
        for (root in roots) {
            for (folder in folders.flatMap { listOf(File(root, "Pictures/$it"), File(root, it)) }) {
                val found = try {
                    folder.listFiles()
                } catch (e: Exception) {
                    null
                } ?: continue
                out.addAll(found.filter { it.isFile && it.extension.lowercase() in kinds }.sortedBy { it.name.lowercase() })
            }
        }
        return out
    }

    /** The turn of the clock: a number that changes whenever the next picture is due. */
    fun turn(everyMinutes: Int): Long = if (everyMinutes <= 0) 0 else System.currentTimeMillis() / 60000 / everyMinutes

    /** Which picture is due. They take turns by the clock, so a restart shows the same one again. */
    fun due(count: Int, everyMinutes: Int): Int = if (count == 0) 0 else (turn(everyMinutes) % count).toInt()

    /**
     * The picture cut to the screen: turned upright, filled to the edges, and shaded at the top,
     * where clock and bar stand, so they can be read on any picture. Null if it cannot be read.
     */
    fun load(file: File, width: Int, height: Int): Bitmap? {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= width && bounds.outHeight / (sample * 2) >= height) sample *= 2
            val source = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            // A phone stores a picture as the sensor saw it and notes beside it how to turn it.
            val turned = when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            val upright = if (turned == 0f) source else Bitmap.createBitmap(source, 0, 0, source.width, source.height, Matrix().apply { postRotate(turned) }, true).also { source.recycle() }
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val scale = maxOf(width.toFloat() / upright.width, height.toFloat() / upright.height)
            val w = upright.width * scale
            val h = upright.height * scale
            canvas.drawBitmap(upright, null, RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG))
            upright.recycle()
            val shade = Paint(Paint.DITHER_FLAG)
            shade.shader = LinearGradient(0f, 0f, 0f, height * 0.42f, alpha(Color.BLACK, 0.46f), alpha(Color.BLACK, 0f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height * 0.42f, shade)
            return out
        } catch (e: Exception) {
            Log.w(TAG, "could not read the picture ${file.name}", e)
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "the picture ${file.name} is too large")
        }
        return null
    }

    /**
     * Light, middle and deep tone of a picture, for accent and glass. Its most colorful parts
     * decide the hue; a picture without color gets the family's slate.
     */
    fun tones(picture: Bitmap): Triple<Int, Int, Int> {
        val small = Bitmap.createScaledBitmap(picture, 32, 18, true)
        val hsv = FloatArray(3)
        var x = 0.0
        var y = 0.0
        var weight = 0.0
        for (py in 0 until small.height) {
            for (px in 0 until small.width) {
                Color.colorToHSV(small.getPixel(px, py), hsv)
                val w = hsv[1] * hsv[1] * (0.3 + hsv[2])
                val angle = Math.toRadians(hsv[0].toDouble())
                x += cos(angle) * w
                y += sin(angle) * w
                weight += w
            }
        }
        small.recycle()
        if (weight < 12.0) return Worlds.of("slate").tones
        val hue = ((Math.toDegrees(atan2(y, x)) + 360) % 360).toFloat()
        return Triple(
            Color.HSVToColor(floatArrayOf(hue, 0.38f, 1f)),
            Color.HSVToColor(floatArrayOf(hue, 0.72f, 0.86f)),
            Color.HSVToColor(floatArrayOf(hue, 0.80f, 0.52f)),
        )
    }
}
