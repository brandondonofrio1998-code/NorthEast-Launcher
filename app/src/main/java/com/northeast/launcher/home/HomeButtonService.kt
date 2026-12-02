package com.northeast.launcher.home

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.northeast.launcher.MainActivity
import com.northeast.launcher.data.SettingsStore
import com.northeast.launcher.data.SharedPrefsKeyValueStore

/**
 * Takes over the remote's Home button on Google TV, where the stock launcher otherwise
 * keeps it even after another launcher is chosen (docs/FEASIBILITY.md §3).
 *
 * It only filters key events: it cannot read the screen (canRetrieveWindowContent=false)
 * and subscribes to no accessibility events. It acts on Home and, optionally, one extra
 * remote button chosen in Settings → Remote button test. Everything else passes through.
 */
class HomeButtonService : AccessibilityService() {

    private val settings by lazy { SettingsStore(SharedPrefsKeyValueStore(this)) }

    /** Debug builds log every key the service receives, to diagnose remotes (adb logcat -s NorthEastHome). */
    private val verbose by lazy { (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i(TAG, "Home-button service connected")
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (verbose) {
            // Info level: some TVs (the Hisense Google TV, for one) drop Log.d output entirely.
            Log.i(
                TAG,
                "key ${KeyLog.nameOf(event.keyCode)} code=${event.keyCode} scan=${event.scanCode} " +
                    "action=${event.action} repeat=${event.repeatCount} source=${event.source} device=${event.deviceId}",
            )
        }
        if (KeyLog.testing) {
            KeyLog.record(event, viaService = true)
            // Swallow Home during the test so it shows up in the list instead of leaving.
            return event.keyCode == KeyEvent.KEYCODE_HOME
        }
        val current = settings.load()
        if (!current.homeTakeover) return false
        val isHomeKey = event.keyCode == KeyEvent.KEYCODE_HOME ||
            (current.extraHomeKey != 0 && event.keyCode == current.extraHomeKey)
        if (!isHomeKey) return false
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
            Log.i(TAG, "Home button (${KeyLog.nameOf(event.keyCode)}): opening NorthEast")
            goHome()
        }
        return true
    }

    private fun goHome() {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setClass(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            startActivity(intent)
        } catch (e: RuntimeException) {
            // Never crash the service: if this fails the system's own Home behaviour is all that's lost.
            Log.w(TAG, "Couldn't open NorthEast", e)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    companion object {
        private const val TAG = "NorthEastHome"

        fun component(context: Context) = ComponentName(context, HomeButtonService::class.java)

        /** Whether the user (or ADB) has turned this service on in the system's accessibility settings. */
        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            val me = component(context)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        /** True when ADB has granted WRITE_SECURE_SETTINGS (tools/device.sh make-default). */
        fun canSelfEnable(context: Context): Boolean =
            context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

        /**
         * Turns this service back on if it's off and we're allowed to (a "Force stop" switches it off).
         * Other accessibility services are kept. Returns true if the service is on afterwards.
         */
        fun ensureEnabled(context: Context): Boolean {
            if (isEnabled(context)) return true
            if (!canSelfEnable(context)) return false
            return try {
                val resolver = context.contentResolver
                val current = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                Settings.Secure.putString(
                    resolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    EnabledServices.add(current, component(context).flattenToString()),
                )
                Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                Log.i(TAG, "Home-button service was off; switched it back on")
                true
            } catch (e: SecurityException) {
                Log.w(TAG, "Couldn't switch the Home-button service back on", e)
                false
            }
        }

        /** The ADB commands that turn the service on, keeping any other accessibility services. */
        fun adbEnableCommands(context: Context): List<String> {
            val me = component(context).flattenToString()
            return listOf(
                "adb shell settings put secure enabled_accessibility_services " +
                    "\"\$(adb shell settings get secure enabled_accessibility_services | sed 's/^null\$//' | tr -d '\\r'):$me\"",
                "adb shell settings put secure accessibility_enabled 1",
            )
        }
    }
}
