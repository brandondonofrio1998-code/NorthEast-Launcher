package com.northeast.updater

/**
 * The release list the updater downloads once a day: `northeast-updates.txt` on the repository's
 * `updates` branch (tools/publish-release.sh). Plain text so it's easy to read and to check by eye:
 *
 *     northeast-updates-v1
 *     # package  versionCode  versionName  sha256-of-apk  download-url
 *     com.northeast.launcher 4 0.10.0 3f2a…(64 hex)… https://raw.githubusercontent.com/…/updates/apk/NorthEast-0.10.0.apk
 *
 * Parsing is strict: anything unexpected rejects the whole file, so a damaged list installs nothing.
 */
object UpdateManifest {

    const val HEADER = "northeast-updates-v1"

    /** Downloads may only come from this repository: its `updates` branch, or its GitHub releases. */
    val ALLOWED_URL_PREFIXES = listOf(
        "https://raw.githubusercontent.com/brandondonofrio1998-code/NorthEast-Launcher/updates/",
        "https://github.com/brandondonofrio1998-code/NorthEast-Launcher/releases/download/",
    )

    data class Entry(
        val packageName: String,
        val versionCode: Long,
        val versionName: String,
        val sha256: String,
        val url: String,
    )

    private val PACKAGE = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")
    private val SHA256 = Regex("^[0-9a-f]{64}$")
    private val VERSION_NAME = Regex("^[0-9A-Za-z.+_-]{1,40}$")
    private val URL_TAIL = Regex("^[0-9A-Za-z._/+-]+$")

    fun parse(text: String): List<Entry> {
        val lines = text.lineSequence().map { it.trim() }.toList()
        require(lines.firstOrNull() == HEADER) { "not a NorthEast release list" }
        val entries = mutableListOf<Entry>()
        for (line in lines.drop(1)) {
            if (line.isEmpty() || line.startsWith("#")) continue
            val f = line.split(Regex("\\s+"))
            require(f.size == 5) { "expected 5 fields: $line" }
            val (pkg, code, name, sha, url) = f
            require(PACKAGE.matches(pkg)) { "bad package name: $pkg" }
            val versionCode = code.toLongOrNull()
            require(versionCode != null && versionCode > 0) { "bad version code: $code" }
            require(VERSION_NAME.matches(name)) { "bad version name: $name" }
            require(SHA256.matches(sha)) { "bad sha256 for $pkg" }
            val prefix = ALLOWED_URL_PREFIXES.firstOrNull { url.startsWith(it) }
            require(prefix != null && URL_TAIL.matches(url.removePrefix(prefix)) && !url.contains("..")) {
                "download URL isn't from the NorthEast repository: $url"
            }
            require(entries.none { it.packageName == pkg }) { "$pkg listed twice" }
            entries += Entry(pkg, versionCode, name, sha, url)
        }
        return entries
    }

    /** Writes a list in the same format (used by tests and by tools/publish-release.sh's logic). */
    fun format(entries: List<Entry>): String = buildString {
        append(HEADER).append('\n')
        entries.forEach { append("${it.packageName} ${it.versionCode} ${it.versionName} ${it.sha256} ${it.url}\n") }
    }
}

/** Decides what to install. Pure, so it's unit-tested. */
object UpdatePlanner {

    const val LAUNCHER = "com.northeast.launcher"
    const val UPDATER = "com.northeast.updater"

    /** Installed first to last. The updater comes last because installing itself ends its own process. */
    val MANAGED = listOf(LAUNCHER, UPDATER)

    /**
     * Entries to install: only packages that are already installed (never adds new apps), only when the
     * list has a higher version code (never downgrades), in [MANAGED] order.
     *
     * @param installed installed version code per package, or null if not installed.
     */
    fun plan(manifest: List<UpdateManifest.Entry>, installed: Map<String, Long?>): List<UpdateManifest.Entry> =
        MANAGED.mapNotNull { pkg ->
            val entry = manifest.firstOrNull { it.packageName == pkg } ?: return@mapNotNull null
            val current = installed[pkg] ?: return@mapNotNull null
            entry.takeIf { it.versionCode > current }
        }
}
