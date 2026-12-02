package com.northeast.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTransferTest {

    private val pinned = "v1\ncom.google.android.youtube.tv/com.google.android.apps.youtube.tv.activity.ShellActivity\n" +
        "com.spotify.tv.android/com.spotify.app.androidtv.MainActivity"

    @Test
    fun roundTripsPinnedAppsAndSettings() {
        val entries = mapOf(
            PinnedAppsRepository.KEY_PINNED to pinned,
            "setting.tileSize" to "LARGE",
            "setting.pinHash" to "",
            "setting.odd" to "back\\slash\ttab\r\nnewline",
        )
        assertEquals(entries, SettingsTransfer.decode(SettingsTransfer.encode(entries)))
    }

    @Test
    fun encodedTextIsShellSafe() {
        val encoded = SettingsTransfer.encode(mapOf(PinnedAppsRepository.KEY_PINNED to pinned, "setting.a" to "x y 'z' \"q\" \$HOME"))
        assertTrue(encoded.all { it.isLetterOrDigit() || it == '-' || it == '_' })
    }

    @Test
    fun onlyLauncherKeysAreExportedOrImported() {
        val entries = mapOf(
            "setting.showClock" to "true",
            "something_else" to "nope",
            "setting." to "empty name",
            "setting.bad key" to "space",
        )
        assertEquals(mapOf("setting.showClock" to "true"), SettingsTransfer.decode(SettingsTransfer.encode(entries)))
        assertFalse(SettingsTransfer.isTransferable("launcher_internal"))
        assertTrue(SettingsTransfer.isTransferable(PinnedAppsRepository.KEY_PINNED))
    }

    @Test
    fun rejectsTextThatIsNotAnExport() {
        assertThrows(IllegalArgumentException::class.java) { SettingsTransfer.decode("!!!not base64!!!") }
        val wrongHeader = java.util.Base64.getUrlEncoder().encodeToString("hello\nsetting.a\tb".toByteArray())
        assertThrows(IllegalArgumentException::class.java) { SettingsTransfer.decode(wrongHeader) }
    }

    @Test
    fun importWritesIntoStoreAndLoadsBack() {
        val source = InMemoryKeyValueStore()
        val sourceSettings = LauncherSettings(tileSize = TileSize.LARGE, clockFormat = ClockFormat.H24, showDate = true)
        SettingsStore(source).save(sourceSettings)
        val order = listOf(
            AppKey("com.google.android.youtube.tv", "com.google.android.apps.youtube.tv.activity.ShellActivity"),
            AppKey("com.amazon.amazonvideo.livingroom", "com.amazon.ignition.IgnitionActivity"),
        )
        PinnedAppsRepository(source).save(order)

        val keys = listOf(PinnedAppsRepository.KEY_PINNED, "setting.tileSize", "setting.clockFormat", "setting.showDate")
        val exported = SettingsTransfer.encode(keys.associateWith { source.getString(it)!! })

        val target = InMemoryKeyValueStore()
        val written = SettingsTransfer.importInto(target, SettingsTransfer.decode(exported))
        assertEquals(4, written)
        assertEquals(sourceSettings, SettingsStore(target).load())
        assertEquals(order, PinnedAppsRepository(target).load())
    }
}
