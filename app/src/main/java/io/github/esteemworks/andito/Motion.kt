package io.github.esteemworks.andito

import android.animation.TimeInterpolator
import android.content.Context
import android.provider.Settings
import android.view.animation.PathInterpolator

/**
 * How things move, in one place. The curve and the order of the times are the family's
 * (EsteemWorks design system, "Motion, for every piece"), the times themselves are set for a TV:
 * the remote is the only way to act here, so the focus and the rows may move, short.
 *
 * All times are real milliseconds on the screen. Android stretches or shortens every animation by
 * the "animator duration scale" of the developer settings, and this TV runs at 0.5: a glide written
 * as 160 ms was over after 80 and looked like a jump. [ms] takes the scale out again. Only a scale
 * of zero is obeyed as it stands: that is the user's wish for no motion at all.
 */
object Motion {
    /** Coming in and going out: fast at first, then settling. Never easing in, that delays the answer to a key. */
    val easeOut: TimeInterpolator = PathInterpolator(0.23f, 1f, 0.32f, 1f)

    const val FOCUS_IN = 140
    const val FOCUS_OUT = 100
    const val PRESS = 90
    const val GLIDE = 280
    const val MENU = 160
    const val SWITCH = 160
    const val REVEAL = 180
    const val PAGE = 200
    const val SHEET_IN = 240
    const val SHEET_OUT = 120

    private var scale = 1f

    fun read(context: Context) {
        scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    /** False when the TV is set to no animations. Then things change at once. */
    val allowed get() = scale > 0f

    /** The duration to hand to an animator so that it takes [real] milliseconds on this TV. */
    fun ms(real: Int): Long = if (scale > 0f) (real / scale).toLong() else 0L
}
