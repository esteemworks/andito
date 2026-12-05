package io.github.esteemworks.andito

import android.app.role.RoleManager
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Tells the family's other apps the colors of this home screen, so they can look the same: Laterna takes them from
 * content://io.github.esteemworks.andito.look/look while Andito is the home screen. Read only, one row: whether this is
 * the home screen (in_use), the accent's colors (tone_light, tone_strong, tone_deep, as [Look.set] last wrote them, see
 * [Prefs.shared]) and their name, and glass, motion and color mode. Nothing else goes out, so no permission guards it.
 *
 * Runs in the small process of the Home key service, which lives while this app is the home screen, and reads the
 * settings fresh from there, as that service does.
 */
class LookProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val context = context ?: return null
        val prefs = Prefs(context, fresh = true)
        // Until the home screen has drawn once with this version, the chosen world stands in.
        val fallback = Worlds.of(if (prefs.accent == "picture") prefs.world else prefs.accent)
        val parts = prefs.shared.split(',', limit = 4)
        val tones = parts.take(3).mapNotNull { it.toIntOrNull() }.takeIf { parts.size == 4 && it.size == 3 }
        val serviceOn = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains("${context.packageName}/") == true
        val holdsHome = Build.VERSION.SDK_INT >= 29 && context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_HOME) == true
        val inUse = holdsHome || (serviceOn && prefs.useAsHome)
        return MatrixCursor(arrayOf("in_use", "accent", "name", "tone_light", "tone_strong", "tone_deep", "glass", "motion", "mode")).apply {
            addRow(
                arrayOf<Any>(
                    if (inUse) 1 else 0, prefs.accent, if (tones != null) parts[3] else fallback.name,
                    tones?.get(0) ?: fallback.tones.first, tones?.get(1) ?: fallback.tones.second, tones?.get(2) ?: fallback.tones.third,
                    prefs.glass, if (prefs.motion) 1 else 0, prefs.mode,
                ),
            )
        }
    }

    override fun getType(uri: Uri) = "vnd.android.cursor.item/vnd.io.github.esteemworks.andito.look"

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
