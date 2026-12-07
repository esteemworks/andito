package io.github.esteemworks.andito

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Updates from GitHub, and the family's app manager (EsteemWorks.Kit, STANDARD.md, section 10, "The family on
 * the TV"). The one connection Andito makes of its own: it asks for the newest release of its repository, reads
 * the release's esteemworks-app.json, and sends nothing about the user. A download is checked twice before it is
 * installed: its SHA-256 against the release file, and its signing certificate against Andito's own (for the
 * manager, against the certificate below once it is known, until then the one its release names).
 *
 * With the manager installed, Andito installs nothing itself: it says "Update ready" and opens the manager on its
 * page, so the manager stays the installer of record and keeps the silent updates of Android 12 and later.
 * Without it, Andito installs its own updates in the background while the TV rests, see [UpdateJob].
 */
object Updates {
    const val ID = "andito"
    const val REPO = "esteemworks/andito"
    const val MANAGER = "io.github.esteemworks.apps"
    const val MANAGER_REPO = "esteemworks/app-manager"

    /** How the family's apps and the manager find each other: an app answers it with its About page. */
    const val ACTION_APP = "io.github.esteemworks.action.APP"

    /** Sent to the manager with [ACTION_APP]: the catalog id of the app whose page it shall show. */
    const val EXTRA_APP = "io.github.esteemworks.extra.APP"

    /**
     * SHA-256 of the manager's signing certificate (CN=EsteemWorks Apps), as its release workflow checks it. Null would
     * fall back to the certificate its release names.
     */
    private val MANAGER_CERT: String? = "e935c07eec4d13b6882dc5a45ece89a79dbd16cdb233fc4d832ee8f079312690"

    private const val EVERY = 6 * 60 * 60 * 1000L

    /** One installable build of a release, as its esteemworks-app.json describes it. */
    class Release(val version: String, val code: Long, val apk: String, val sha256: String, val cert: String, val notes: String)

    fun managerInstalled(context: Context) = try {
        context.packageManager.getPackageInfo(MANAGER, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /** Opens the manager on Andito's page. False when it is not there or does not answer. */
    fun openManager(activity: Activity): Boolean = try {
        activity.startActivity(Intent(ACTION_APP).setPackage(MANAGER).putExtra(EXTRA_APP, ID))
        true
    } catch (e: Exception) {
        false
    }

    fun ownCode(context: Context): Long = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

    /** Due when switched on and the last look is 6 hours old (Kit, STANDARD.md, section 10). */
    fun due(prefs: Prefs) = prefs.updates && System.currentTimeMillis() - prefs.updateChecked > EVERY

    /**
     * Asks GitHub for the newest release of [repo] and remembers what it found. Null when there is none or GitHub
     * cannot be reached; the remembered state stays as it was then.
     */
    fun check(context: Context, prefs: Prefs, repo: String = REPO): Release? {
        val release = latest(repo) ?: return null
        if (repo == REPO) {
            prefs.updateChecked = System.currentTimeMillis()
            prefs.updateName = release.version
            prefs.updateCode = release.code
        }
        return release
    }

    /** True when a newer Andito than this one was found at the last look. */
    fun ready(context: Context, prefs: Prefs) = prefs.updateCode > ownCode(context)

    private fun latest(repo: String): Release? = try {
        val text = fetch("https://github.com/$repo/releases/latest/download/esteemworks-app.json").toString(Charsets.UTF_8)
        val json = JSONObject(text)
        val notes = json.optJSONObject("notes")?.optString("en").orEmpty()
        val builds = json.getJSONArray("builds")
        var found: Release? = null
        for (i in 0 until builds.length()) {
            val build = builds.getJSONObject(i)
            if (build.optString("os") != "android") continue
            val android = build.getJSONObject("android")
            val files = android.getJSONArray("files")
            // One APK for every processor: the launcher is Kotlin only, nothing native.
            val file = (0 until files.length()).map { files.getJSONObject(it) }
                .firstOrNull { it.optString("abi", "universal") == "universal" } ?: files.getJSONObject(0)
            found = Release(
                json.getString("version"), android.getLong("versionCode"),
                "https://github.com/$repo/releases/download/v${json.getString("version")}/${file.getString("asset")}",
                file.getString("sha256").lowercase(), android.getString("certificateSha256").lowercase(), notes,
            )
            break
        }
        found
    } catch (e: Exception) {
        null
    }

    private fun fetch(address: String, into: File? = null): ByteArray {
        var url = URL(address)
        // GitHub answers a release download with a redirect to its storage, on another host.
        repeat(5) {
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "Andito")
            try {
                when (connection.responseCode) {
                    in 300..399 -> url = URL(url, connection.getHeaderField("Location"))
                    200 -> {
                        if (into == null) return connection.inputStream.use { it.readBytes() }
                        connection.inputStream.use { input -> into.outputStream().use { input.copyTo(it) } }
                        return ByteArray(0)
                    }
                    else -> throw IllegalStateException("HTTP ${connection.responseCode}")
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return hex(digest.digest())
    }

    /** SHA-256 of the certificates a package is signed with: of an installed one, or of an APK file. */
    @Suppress("DEPRECATION")
    private fun certs(context: Context, pkg: String? = null, apk: File? = null): Set<String> {
        val pm = context.packageManager
        val info = if (apk != null) pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
        else pm.getPackageInfo(pkg!!, PackageManager.GET_SIGNING_CERTIFICATES)
        val signing = info?.signingInfo ?: return emptySet()
        val signers = if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
        return signers.orEmpty().map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }.toSet()
    }

    /** Whether Android lets Andito install apps. If not, the TV's page to allow it is opened, and false returned. */
    fun mayInstall(activity: Activity): Boolean {
        if (activity.packageManager.canRequestPackageInstalls()) return true
        try {
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
        } catch (e: Exception) {
            // Some TVs leave this page out; then the user finds it under Apps, Special app access.
        }
        return false
    }

    /** Why a found update waits, kept in [Prefs.updateWaits]: Android asks once, as Andito was put on another way. */
    const val WAITS_CONFIRM = "confirm"

    /** Andito may not install apps on this TV. */
    const val WAITS_ALLOW = "allow"

    /** Android 11 and older ask before every update an app installs. */
    const val WAITS_ANDROID = "android"

    /** The last quiet try went wrong; the next look tries again. */
    const val WAITS_FAILED = "failed"

    /** Marks Android's answer to a quiet install, see [InstallResult]. */
    const val EXTRA_QUIET = "io.github.esteemworks.andito.extra.QUIET"

    /**
     * Downloads [release], checks it and hands it to Android's installer. Runs off the main thread and returns
     * what went wrong, in words for the user, or null when Android took it.
     */
    fun install(context: Context, release: Release, pkg: String): String? = deliver(context, release, pkg, quiet = false, local = null)

    /**
     * Installs Andito's own [release] without a question, for [UpdateJob]: Android 12 and later let an app update
     * itself so. Where Android would ask, nothing is started and the reason is kept for About. [local] is a file
     * to take instead of the download, for a debuggable build on the workbench.
     */
    fun installQuietly(context: Context, release: Release, local: File? = null): String? {
        val prefs = Prefs(context)
        val waits = when {
            android.os.Build.VERSION.SDK_INT < 31 -> WAITS_ANDROID
            !context.packageManager.canRequestPackageInstalls() -> WAITS_ALLOW
            else -> null
        }
        if (waits != null) {
            prefs.updateWaits = waits
            return waits
        }
        prefs.keysBeforeUpdate = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.any { it.startsWith("${context.packageName}/") } == true
        val problem = deliver(context, release, context.packageName, quiet = true, local = local)
        if (problem != null) {
            prefs.keysBeforeUpdate = false
            prefs.updateWaits = WAITS_FAILED
        }
        return problem
    }

    /** A release made of an APK on the device, signed like this build: only for trying the quiet install. */
    fun local(context: Context, file: File): Release? {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageArchiveInfo(file.path, 0) ?: return null
        val cert = certs(context, pkg = context.packageName).firstOrNull() ?: return null
        return Release(info.versionName ?: "test", info.longVersionCode, file.path, sha256(file), cert, "")
    }

    private fun deliver(context: Context, release: Release, pkg: String, quiet: Boolean, local: File?): String? {
        val file = local ?: File(context.cacheDir, "update.apk")
        try {
            if (local == null) {
                file.delete()
                fetch(release.apk, file)
            }
            if (sha256(file) != release.sha256) return context.getString(R.string.update_mismatch)
            val signed = certs(context, apk = file)
            val expected = when (pkg) {
                context.packageName -> certs(context, pkg = context.packageName)
                MANAGER -> setOf(MANAGER_CERT ?: release.cert)
                else -> return context.getString(R.string.update_unknown_app)
            }
            if (release.cert !in signed || signed.intersect(expected).isEmpty()) {
                return context.getString(R.string.update_other_key)
            }
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(pkg)
                if (quiet && android.os.Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                file.inputStream().use { input ->
                    session.openWrite("app.apk", 0, file.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                val result = Intent(context, InstallResult::class.java).putExtra(EXTRA_QUIET, quiet)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(context, id, result, flags).intentSender)
            }
            return null
        } catch (e: Exception) {
            return context.getString(R.string.update_failed)
        }
    }
}

/** Android's answer to an installation. When it wants the user to confirm, its screen is shown. */
class InstallResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (intent.getBooleanExtra(Updates.EXTRA_QUIET, false)) {
            // Installed while the TV rests: nothing is shown. Where Android wants a confirmation after all, the
            // session is given up and the update waits under About with the reason.
            if (status == PackageInstaller.STATUS_SUCCESS) return
            val prefs = Prefs(context)
            prefs.keysBeforeUpdate = false
            prefs.updateWaits = if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) Updates.WAITS_CONFIRM else Updates.WAITS_FAILED
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
                if (id >= 0) try {
                    context.packageManager.packageInstaller.abandonSession(id)
                } catch (e: Exception) {
                    // Already gone.
                }
            }
            android.util.Log.i("Andito", "quiet update did not install: ${prefs.updateWaits}, ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
            return
        }
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> android.widget.Toast.makeText(
                context, context.getString(R.string.not_installed, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: context.getString(R.string.tv_said_no)),
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }
}
