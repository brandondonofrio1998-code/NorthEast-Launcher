package com.northeast.updater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManifestTest {

    private val sha = "a".repeat(64)
    private val base = UpdateManifest.ALLOWED_URL_PREFIXES[0]
    private val releases = UpdateManifest.ALLOWED_URL_PREFIXES[1]

    private fun entry(pkg: String, code: Long, name: String = "1.0.$code") =
        UpdateManifest.Entry(pkg, code, name, sha, "${base}v$name/$pkg-$name.apk")

    @Test
    fun roundTrips() {
        val entries = listOf(entry(UpdatePlanner.LAUNCHER, 4, "0.10.0"), entry(UpdatePlanner.UPDATER, 1, "1.0.0"))
        assertEquals(entries, UpdateManifest.parse(UpdateManifest.format(entries)))
    }

    @Test
    fun acceptsTheUpdatesBranchAndGitHubReleases() {
        val text = UpdateManifest.HEADER + "\n" +
            "com.northeast.launcher 4 0.10.0 $sha ${base}apk/NorthEast-0.10.0.apk\n" +
            "com.northeast.updater 2 1.0.1 $sha ${releases}v0.10.0/NorthEast-Updater-1.0.1.apk\n"
        assertEquals(2, UpdateManifest.parse(text).size)
        val otherRepo = UpdateManifest.HEADER + "\ncom.northeast.launcher 4 0.10.0 $sha " +
            "https://raw.githubusercontent.com/someone-else/NorthEast-Launcher/updates/apk/a.apk"
        assertThrows(IllegalArgumentException::class.java) { UpdateManifest.parse(otherRepo) }
    }

    @Test
    fun ignoresCommentsAndBlankLines() {
        val text = UpdateManifest.HEADER + "\n# a comment\n\n" +
            "com.northeast.launcher 4 0.10.0 $sha ${base}v0.10.0/NorthEast-0.10.0.apk\n"
        assertEquals(1, UpdateManifest.parse(text).size)
    }

    @Test
    fun rejectsAnythingUnexpected() {
        val good = "com.northeast.launcher 4 0.10.0 $sha ${base}v0.10.0/NorthEast-0.10.0.apk"
        val bad = listOf(
            "hello\n$good",                                                                      // wrong header
            "${UpdateManifest.HEADER}\ncom.northeast.launcher 4 0.10.0 $sha",                    // missing field
            "${UpdateManifest.HEADER}\ncom.northeast.launcher x 0.10.0 $sha ${base}a.apk",       // bad version code
            "${UpdateManifest.HEADER}\ncom.northeast.launcher 0 0.10.0 $sha ${base}a.apk",       // zero version
            "${UpdateManifest.HEADER}\ncom.northeast.launcher 4 0.10.0 ${"g".repeat(64)} ${base}a.apk", // not hex
            "${UpdateManifest.HEADER}\ncom.northeast.launcher 4 0.10.0 $sha https://evil.example/a.apk", // other host
            "${UpdateManifest.HEADER}\ncom.northeast.launcher 4 0.10.0 $sha http://github.com/brandondonofrio1998-code/NorthEast-Launcher/releases/download/v1/a.apk",
            "${UpdateManifest.HEADER}\ncom.northeast.launcher 4 0.10.0 $sha ${base}../../evil/a.apk", // path tricks
            "${UpdateManifest.HEADER}\n$good\n$good",                                            // listed twice
            "${UpdateManifest.HEADER}\nNot.A.Package 4 0.10.0 $sha ${base}a.apk",                // bad package
        )
        bad.forEach { text -> assertThrows(text, IllegalArgumentException::class.java) { UpdateManifest.parse(text) } }
    }

    @Test
    fun plansOnlyNewerVersionsOfInstalledApps() {
        val list = listOf(entry(UpdatePlanner.UPDATER, 2), entry(UpdatePlanner.LAUNCHER, 4))
        // Both newer: launcher first, updater (itself) last.
        assertEquals(
            listOf(UpdatePlanner.LAUNCHER, UpdatePlanner.UPDATER),
            UpdatePlanner.plan(list, mapOf(UpdatePlanner.LAUNCHER to 3L, UpdatePlanner.UPDATER to 1L)).map { it.packageName },
        )
        // Same version: nothing. Older in the list: never downgrade.
        assertTrue(UpdatePlanner.plan(list, mapOf(UpdatePlanner.LAUNCHER to 4L, UpdatePlanner.UPDATER to 2L)).isEmpty())
        assertTrue(UpdatePlanner.plan(list, mapOf(UpdatePlanner.LAUNCHER to 9L, UpdatePlanner.UPDATER to 5L)).isEmpty())
        // Launcher not installed: never install it from scratch.
        assertEquals(
            listOf(UpdatePlanner.UPDATER),
            UpdatePlanner.plan(list, mapOf(UpdatePlanner.LAUNCHER to null, UpdatePlanner.UPDATER to 1L)).map { it.packageName },
        )
    }

    @Test
    fun ignoresPackagesItDoesNotManage() {
        val list = listOf(entry("com.example.other", 99))
        assertTrue(UpdatePlanner.plan(list, mapOf("com.example.other" to 1L, UpdatePlanner.LAUNCHER to 1L)).isEmpty())
    }
}
