package com.notrckr.screenout

/**
 * Ordered apps and pinned shortcuts for the bubble launcher.
 * Persistence and installed-package checks stay outside this type.
 *
 * Stored lines are `app:<package>` or `pin:<id>`. A line with no prefix is an
 * app, so lists saved before shortcuts still load.
 */
internal class LauncherCatalog(initial: List<String> = emptyList()) {
    private val items = decodeEntries(encode(initial.map { LauncherEntry.App(it) })).toMutableList()

    fun packages(): List<String> = items.filterIsInstance<LauncherEntry.App>().map { it.packageName }

    fun shortcutIds(): List<String> = items.filterIsInstance<LauncherEntry.Pin>().map { it.id }

    fun entries(): List<LauncherEntry> = items.toList()

    fun add(packageName: String): Boolean = addEntry(LauncherEntry.App(packageName.trim()))

    fun addPin(id: String): Boolean = addEntry(LauncherEntry.Pin(id.trim()))

    fun remove(packageName: String): Boolean = items.removeAll { it is LauncherEntry.App && it.packageName == packageName }

    fun removePin(id: String): Boolean = items.removeAll { it is LauncherEntry.Pin && it.id == id }

    /** Drops apps that are no longer installed. Pins are left for the caller. */
    fun retainInstalled(installed: Set<String>): List<String> {
        val removed = packages().filter { it !in installed }
        if (removed.isNotEmpty()) items.removeAll { it is LauncherEntry.App && it.packageName in removed }
        return removed
    }

    private fun addEntry(entry: LauncherEntry): Boolean {
        val normalized = when (entry) {
            is LauncherEntry.App -> {
                val name = entry.packageName.trim()
                if (name.isEmpty() || packages().contains(name)) return false
                LauncherEntry.App(name)
            }
            is LauncherEntry.Pin -> {
                val id = entry.id.trim()
                if (id.isEmpty() || shortcutIds().contains(id)) return false
                LauncherEntry.Pin(id)
            }
        }
        items.add(normalized)
        return true
    }

    companion object {
        fun fromEntries(entries: List<LauncherEntry>): LauncherCatalog {
            val catalog = LauncherCatalog()
            catalog.items.clear()
            catalog.items.addAll(decodeEntries(encode(entries)))
            return catalog
        }

        fun encode(entries: List<LauncherEntry>): String = encodeEntries(entries)

        fun decode(raw: String?): List<String> =
            decodeEntries(raw).mapNotNull { (it as? LauncherEntry.App)?.packageName }

        internal fun encodeEntries(entries: List<LauncherEntry>): String {
            val seenApps = mutableSetOf<String>()
            val seenPins = mutableSetOf<String>()
            return entries.mapNotNull { entry ->
                when (entry) {
                    is LauncherEntry.App -> {
                        val name = entry.packageName.trim()
                        if (name.isEmpty() || !seenApps.add(name)) null else "app:$name"
                    }
                    is LauncherEntry.Pin -> {
                        val id = entry.id.trim()
                        if (id.isEmpty() || !seenPins.add(id)) null else "pin:$id"
                    }
                }
            }.joinToString("\n")
        }

        internal fun decodeEntries(raw: String?): List<LauncherEntry> {
            if (raw.isNullOrBlank()) return emptyList()
            val seenApps = mutableSetOf<String>()
            val seenPins = mutableSetOf<String>()
            return raw.lineSequence().mapNotNull { line ->
                val trimmed = line.trim()
                when {
                    trimmed.isEmpty() -> null
                    trimmed.startsWith("pin:") -> {
                        val id = trimmed.removePrefix("pin:").trim()
                        if (id.isEmpty() || !seenPins.add(id)) null else LauncherEntry.Pin(id)
                    }
                    trimmed.startsWith("app:") -> {
                        val name = trimmed.removePrefix("app:").trim()
                        if (name.isEmpty() || !seenApps.add(name)) null else LauncherEntry.App(name)
                    }
                    else -> {
                        if (!seenApps.add(trimmed)) null else LauncherEntry.App(trimmed)
                    }
                }
            }.toList()
        }
    }
}

internal sealed class LauncherEntry {
    data class App(val packageName: String) : LauncherEntry()
    data class Pin(val id: String) : LauncherEntry()
}
