package com.northeast.launcher.data

import java.util.Base64

/**
 * Packs the launcher's pinned apps and settings into one line of text, and back.
 *
 * Used to move a setup between NorthEast installs over ADB: from the test build to the release
 * build, or from one TV to another (tools/device.sh export-settings / import-settings).
 * The text is URL-safe base64, so it passes through `adb shell` without quoting problems.
 *
 * Only launcher keys are accepted on import: the pinned-app list and `setting.*` values.
 */
object SettingsTransfer {

    const val HEADER = "northeast-settings-v1"
    private const val SETTING_PREFIX = "setting."

    fun isTransferable(key: String): Boolean =
        key == PinnedAppsRepository.KEY_PINNED ||
            (key.startsWith(SETTING_PREFIX) && key.length > SETTING_PREFIX.length && key.none { it.isWhitespace() })

    /** Encodes the transferable entries of [entries], in a stable (sorted) order. */
    fun encode(entries: Map<String, String>): String {
        val text = buildString {
            append(HEADER)
            entries.filterKeys(::isTransferable).toSortedMap().forEach { (key, value) ->
                append('\n').append(key).append('\t').append(escape(value))
            }
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))
    }

    /**
     * Decodes text made by [encode]. Throws [IllegalArgumentException] if it isn't a NorthEast
     * settings export. Unknown or non-launcher keys are dropped.
     */
    fun decode(encoded: String): Map<String, String> {
        val text = try {
            String(Base64.getUrlDecoder().decode(encoded.trim()), Charsets.UTF_8)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("not valid base64", e)
        }
        val lines = text.split('\n')
        require(lines.firstOrNull() == HEADER) { "not a NorthEast settings export" }
        val result = LinkedHashMap<String, String>()
        for (line in lines.drop(1)) {
            if (line.isEmpty()) continue
            val tab = line.indexOf('\t')
            require(tab > 0) { "malformed line" }
            val key = line.substring(0, tab)
            if (isTransferable(key)) result[key] = unescape(line.substring(tab + 1))
        }
        return result
    }

    /** Copies the transferable values from [entries] into [store]. Returns how many were written. */
    fun importInto(store: KeyValueStore, entries: Map<String, String>): Int {
        var count = 0
        entries.filterKeys(::isTransferable).forEach { (key, value) ->
            store.putString(key, value)
            count++
        }
        return count
    }

    private fun escape(value: String): String = buildString {
        for (c in value) {
            when (c) {
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\t' -> append("\\t")
                '\r' -> append("\\r")
                else -> append(c)
            }
        }
    }

    private fun unescape(value: String): String = buildString {
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when (value[i + 1]) {
                    'n' -> append('\n')
                    't' -> append('\t')
                    'r' -> append('\r')
                    else -> append(value[i + 1])
                }
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }
}
