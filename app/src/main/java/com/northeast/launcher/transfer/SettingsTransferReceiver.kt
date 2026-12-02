package com.northeast.launcher.transfer

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.northeast.launcher.data.SettingsTransfer

/**
 * Export and import of pinned apps and settings, for ADB only.
 *
 * The manifest protects this receiver with android.permission.DUMP. ADB's shell user holds that
 * permission and ordinary apps can't, so only someone at a connected computer can read or change the
 * setup this way. Used by tools/device.sh export-settings / import-settings:
 *
 *   adb shell am broadcast -n <pkg>/com.northeast.launcher.transfer.SettingsTransferReceiver -a <pkg>.EXPORT_SETTINGS
 *   adb shell am broadcast -n <pkg>/com.northeast.launcher.transfer.SettingsTransferReceiver -a <pkg>.IMPORT_SETTINGS --es data <text>
 *
 * A running launcher picks up an import straight away (ImportSignal). Don't force-stop NorthEast
 * afterwards: force-stopping an app also switches off its accessibility service.
 */
class SettingsTransferReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val action = intent.action ?: return
        when {
            action.endsWith(EXPORT) -> {
                val entries = prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
                resultCode = Activity.RESULT_OK
                resultData = SettingsTransfer.encode(entries)
            }
            action.endsWith(IMPORT) -> {
                val data = intent.getStringExtra(EXTRA_DATA)
                if (data.isNullOrBlank()) {
                    fail("missing --es $EXTRA_DATA <text>")
                    return
                }
                val entries = try {
                    SettingsTransfer.decode(data)
                } catch (e: IllegalArgumentException) {
                    fail(e.message ?: "invalid data")
                    return
                }
                val editor = prefs.edit()
                entries.forEach { (k, v) -> editor.putString(k, v) }
                val saved = editor.commit()
                if (!saved) {
                    fail("couldn't save")
                    return
                }
                Log.i(TAG, "Imported ${entries.size} values")
                ImportSignal.notifyImported()
                resultCode = Activity.RESULT_OK
                resultData = "imported ${entries.size}"
            }
        }
    }

    private fun fail(message: String) {
        Log.w(TAG, "Settings transfer failed: $message")
        resultCode = Activity.RESULT_CANCELED
        resultData = "error: $message"
    }

    private companion object {
        const val TAG = "NorthEastTransfer"
        const val PREFS = "launcher"
        const val EXPORT = ".EXPORT_SETTINGS"
        const val IMPORT = ".IMPORT_SETTINGS"
        const val EXTRA_DATA = "data"
    }
}
