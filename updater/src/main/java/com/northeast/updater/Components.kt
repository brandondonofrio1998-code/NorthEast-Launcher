package com.northeast.updater

import android.app.Activity
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Runs [Updater.check] off the main thread when the job fires. */
class UpdateJobService : JobService() {

    private val executor = Executors.newSingleThreadExecutor()

    override fun onStartJob(params: JobParameters): Boolean {
        executor.execute {
            val result = try {
                Updater(this).check()
            } catch (e: Exception) {
                Log.w(Updater.TAG, "Update check failed", e)
                "Check failed: ${e.message}"
            }
            Log.i(Updater.TAG, result)
            Status.record(this, result)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}

/** The daily job, plus a one-off "check now" for ADB. Both wait for a network connection. */
object Schedule {
    private const val DAILY = 1
    private const val NOW = 2

    fun ensureDaily(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (scheduler.getPendingJob(DAILY) != null) return
        val job = JobInfo.Builder(DAILY, ComponentName(context, UpdateJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(TimeUnit.HOURS.toMillis(24), TimeUnit.HOURS.toMillis(4))
            .setPersisted(true)
            .build()
        scheduler.schedule(job)
        Log.i(Updater.TAG, "Daily update check scheduled")
    }

    fun checkNow(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val job = JobInfo.Builder(NOW, ComponentName(context, UpdateJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .build()
        scheduler.schedule(job)
    }
}

/** Last check time and result, for `tools/device.sh updater-status`. */
object Status {
    private const val PREFS = "updater"

    fun record(context: Context, result: String) {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("last", "$time  $result")
            .apply()
    }

    fun last(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("last", null) ?: "No check yet"
}

/** Re-arms the daily job after a reboot or after the updater has updated itself. */
class StartupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Schedule.ensureDaily(context)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Status.record(context, "Updater updated to its new version")
    }
}

/** Result of an install session. Never opens a confirmation screen: if Android wants one, we just report it. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val pkg = intent.getStringExtra(EXTRA_PACKAGE)
        val result = when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> "installed"
            PackageInstaller.STATUS_PENDING_USER_ACTION -> "Android asked for confirmation; skipped (see docs/UPDATES.md)"
            else -> "failed ($status: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)})"
        }
        Log.i(Updater.TAG, "Install of $pkg: $result")
        Updater.onResult(sessionId, result)
    }

    companion object {
        const val ACTION = "com.northeast.updater.INSTALL_RESULT"
        const val EXTRA_PACKAGE = "package"
    }
}

/**
 * ADB-only controls, protected by android.permission.DUMP (held by the adb shell, not by apps):
 *
 *   am broadcast -f 32 -n com.northeast.updater/.AdbReceiver -a com.northeast.updater.SETUP
 *   am broadcast -f 32 -n com.northeast.updater/.AdbReceiver -a com.northeast.updater.CHECK_NOW
 *   am broadcast -f 32 -n com.northeast.updater/.AdbReceiver -a com.northeast.updater.STATUS
 */
class AdbReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            "com.northeast.updater.SETUP" -> {
                Schedule.ensureDaily(context)
                resultData = "scheduled"
            }
            "com.northeast.updater.CHECK_NOW" -> {
                Schedule.ensureDaily(context)
                Schedule.checkNow(context)
                resultData = "check queued"
            }
            "com.northeast.updater.STATUS" -> resultData = Status.last(context)
            else -> return
        }
        resultCode = Activity.RESULT_OK
    }
}
