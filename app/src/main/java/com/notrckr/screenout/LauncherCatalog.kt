package com.notrckr.screenout

/**
 * Ordered package names for the bubble launcher.
 * Persistence and installed-package checks stay outside this type.
 */
internal class LauncherCatalog(initial: List<String> = emptyList()) {
    private val packages = decode(encode(initial)).toMutableList()

    fun packages(): List<String> = packages.toList()

    fun add(packageName: String): Boolean {
        val name = packageName.trim()
        if (name.isEmpty() || name in packages) return false
        packages.add(name)
        return true
    }

    fun remove(packageName: String): Boolean = packages.remove(packageName)

    /** Drops packages that are no longer installed. Returns the names removed. */
    fun retainInstalled(installed: Set<String>): List<String> {
        val removed = packages.filter { it !in installed }
        if (removed.isNotEmpty()) packages.removeAll(removed.toSet())
        return removed
    }

    companion object {
        fun encode(packages: List<String>): String {
            return packages.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")
        }

        fun decode(raw: String?): List<String> {
            if (raw.isNullOrBlank()) return emptyList()
            return raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
        }
    }
}
