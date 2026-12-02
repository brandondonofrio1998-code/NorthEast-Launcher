package com.northeast.launcher.home

/**
 * Edits Android's `enabled_accessibility_services` value: a ':'-separated list of components
 * ("package/class" or "package/.ShortClass"). Pure logic, so it's unit-tested without Android.
 */
object EnabledServices {

    /** Splits the setting into normalized "package/full.Class" entries, dropping blanks and "null". */
    fun parse(value: String?): List<String> =
        value.orEmpty().split(':').map { it.trim() }.filter { it.isNotEmpty() && it != "null" }.map(::normalize)

    fun contains(value: String?, component: String): Boolean = normalize(component) in parse(value)

    /** Adds [component] if missing, keeping every other service and their order. */
    fun add(value: String?, component: String): String {
        val list = parse(value)
        val me = normalize(component)
        return (if (me in list) list else list + me).joinToString(":")
    }

    /** Removes [component]; returns null when nothing is left (so the caller can clear the setting). */
    fun remove(value: String?, component: String): String? {
        val me = normalize(component)
        return parse(value).filterNot { it == me }.joinToString(":").ifEmpty { null }
    }

    /** "pkg/.Short" → "pkg/pkg.Short"; anything else unchanged. */
    fun normalize(component: String): String {
        val slash = component.indexOf('/')
        if (slash <= 0) return component
        val pkg = component.substring(0, slash)
        val cls = component.substring(slash + 1)
        return if (cls.startsWith(".")) "$pkg/$pkg$cls" else component
    }
}
