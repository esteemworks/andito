package io.github.esteemworks.andito

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.os.PersistableBundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

/**
 * Andito keeps itself current without being opened and without a question (Kit, tv/STYLESHEET.md, Rules, "Updates
 * install on their own", Leon 07.12.2026). Every 6 hours with a network it asks its releases on GitHub; a newer one
 * is checked as under About (SHA-256 and signing certificate) and installed through a `PackageInstaller` session that
 * needs no confirmation (Android 12 and later).
 *
 * **Never while it is in use.** A home screen is almost always in front, and an update ends its process, so it waits
 * for the TV to rest: the screen off (the usual case at night and whenever the TV is switched off) or the screen
 * saver on. The moment the screen goes off or the saver starts, the home screen asks for a run ([Rest]); otherwise
 * Android runs it once the TV has been idle a while.
 *
 * With the family's manager on the TV, Andito does nothing here: the manager installs its updates and stays their
 * installer. Where Android insists on asking (Android 11 and older, or Andito not allowed to install apps), the update
 * waits under About with the reason in words, and the one install made there by hand is the last that asks.
 *
 * Only the release build updates itself: a .dev build would fetch the release, which is another app.
 */
class UpdateJob : JobService() {
    private val work = Executors.newSingleThreadExecutor()

    override fun onStartJob(params: JobParameters): Boolean {
        val idle = params.extras.getBoolean(IDLE, false)
        work.execute {
            val again = try {
                run(applicationContext, params.jobId, idle)
            } catch (e: Exception) {
                Log.w(TAG, "update run failed", e)
                false
            }
            jobFinished(params, again)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    override fun onDestroy() {
        work.shutdown()
        super.onDestroy()
    }

    /** Receives what tells the updater when to look: the TV started, Andito was updated. */
    class Wake : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_MY_PACKAGE_REPLACED -> {
                    schedule(context)
                    settle(context)
                }
                Intent.ACTION_BOOT_COMPLETED -> schedule(context)
            }
        }
    }

    /**
     * The TV goes to rest: screen off, or the screen saver on. Registered by the home screen while it lives, so a
     * waiting update installs right away instead of at the next idle window.
     */
    class Rest : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_DREAMING_STARTED -> dreaming = true
                Intent.ACTION_DREAMING_STOPPED -> dreaming = false
                Intent.ACTION_SCREEN_ON -> return
            }
            if (intent.action == Intent.ACTION_SCREEN_OFF || intent.action == Intent.ACTION_DREAMING_STARTED) restingNow(context)
        }

        companion object {
            fun filter() = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_DREAMING_STARTED)
                addAction(Intent.ACTION_DREAMING_STOPPED)
            }
        }
    }

    companion object {
        private const val TAG = "Andito"
        private const val CHECK = 4101
        private const val INSTALL_NOW = 4102
        private const val INSTALL_IDLE = 4103
        private const val IDLE = "idle"
        private const val EVERY = 6 * 60 * 60 * 1000L
        private const val RELEASE = "io.github.esteemworks.andito"

        /** A debuggable build may be updated from this file in its files folder, to see the quiet install on a TV. */
        private const val TEST_FILE = "test-update.apk"

        /** The screen saver runs. Only known while the home screen's process lives; Android's idle covers the rest. */
        @Volatile
        var dreaming = false

        private fun jobs(context: Context) = context.getSystemService(JobScheduler::class.java)

        private fun testFile(context: Context): File? =
            File(context.filesDir, TEST_FILE).takeIf { (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 && it.isFile }

        /**
         * Whether this build looks after itself at all: the release, switched on, and no manager to do it. A test file
         * in a debuggable build stands for all three, so the quiet install can be tried on a TV that has the manager.
         */
        fun mine(context: Context, prefs: Prefs = Prefs(context)): Boolean =
            testFile(context) != null || (prefs.updates && context.packageName == RELEASE && !Updates.managerInstalled(context))

        /** Sets up the look every 6 hours, or takes it away when switched off. Cheap to call often. */
        fun schedule(context: Context) {
            val jobs = jobs(context) ?: return
            if (!mine(context)) {
                jobs.cancel(CHECK)
                jobs.cancel(INSTALL_NOW)
                jobs.cancel(INSTALL_IDLE)
                return
            }
            if (jobs.getPendingJob(CHECK) != null) return
            jobs.schedule(
                JobInfo.Builder(CHECK, ComponentName(context, UpdateJob::class.java))
                    .setPeriodic(EVERY)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build(),
            )
        }

        /** The screen went off or the saver started: if an update waits, install it now. */
        fun restingNow(context: Context) {
            val prefs = Prefs(context)
            if (!Updates.ready(context, prefs) && testFile(context) == null) return
            if (!mine(context, prefs)) return
            jobs(context)?.schedule(
                JobInfo.Builder(INSTALL_NOW, ComponentName(context, UpdateJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build(),
            )
        }

        /** An update waits: once the TV has been idle a while, Android runs it even without the home screen's word. */
        private fun whenIdle(context: Context) {
            jobs(context)?.schedule(
                JobInfo.Builder(INSTALL_IDLE, ComponentName(context, UpdateJob::class.java))
                    .setRequiresDeviceIdle(true)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .setExtras(PersistableBundle().apply { putBoolean(IDLE, true) })
                    .build(),
            )
        }

        /** The TV rests: its screen is off, or the screen saver is on. Then nobody is using the home screen. */
        fun resting(context: Context): Boolean = dreaming || context.getSystemService(PowerManager::class.java)?.isInteractive == false

        /** One run, off the main thread. True asks Android to try again later. */
        private fun run(context: Context, job: Int, idle: Boolean): Boolean {
            val prefs = Prefs(context)
            if (!mine(context, prefs)) return false
            val test = testFile(context)
            val release = when {
                test != null -> Updates.local(context, test)
                // The 6-hourly look, when a run from the home screen's word came shortly before it: nothing new to ask.
                job == CHECK && System.currentTimeMillis() - prefs.updateChecked < EVERY - 60_000L && !Updates.ready(context, prefs) -> return false
                else -> Updates.check(context, prefs)
            }
            if (release == null || release.code <= Updates.ownCode(context)) return false
            if (!idle && !resting(context)) {
                // In use: it waits for the TV to rest.
                whenIdle(context)
                return false
            }
            val problem = Updates.installQuietly(context, release, test)
            if (problem != null) Log.i(TAG, "update waits: $problem")
            return false
        }

        /**
         * After Andito was updated: the reason an update waited is gone, and the Home key service is on again if it
         * was before. Android keeps an accessibility service switched on across an update of its app; this only makes
         * sure, where Andito may write the setting (given over adb). Called on Andito's own update and at every start
         * of the home screen too: the TCL's app start guard keeps MY_PACKAGE_REPLACED from Andito (seen 07.12.2026).
         */
        fun settle(context: Context) {
            val prefs = Prefs(context)
            if (prefs.updateWaits.isNotEmpty() && !Updates.ready(context, prefs)) prefs.updateWaits = ""
            if (!prefs.keysBeforeUpdate) return
            prefs.keysBeforeUpdate = false
            val resolver = context.contentResolver
            val name = "${context.packageName}/${HomeKeyService::class.java.name}"
            val now = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            if (now.split(':').any { it == name }) return
            if (context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Log.w(TAG, "Home key service is off after the update and may not be switched on again from here")
                return
            }
            val list = now.split(':').filter { it.isNotBlank() } + name
            Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list.joinToString(":"))
            Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            Log.i(TAG, "Home key service switched on again after the update")
        }
    }
}
