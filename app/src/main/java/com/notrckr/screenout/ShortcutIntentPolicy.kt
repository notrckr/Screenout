package com.notrckr.screenout

/**
 * Decides whether a stored shortcut intent may be launched.
 *
 * Grant flags are stripped so a shortcut cannot hand out a URI permission.
 * An intent that targets Screenout is refused unless it names an exported
 * component, so a saved shortcut cannot open a private activity.
 */
internal object ShortcutIntentPolicy {
    const val FLAG_GRANT_READ_URI_PERMISSION = 0x00000001
    const val FLAG_GRANT_WRITE_URI_PERMISSION = 0x00000002
    const val FLAG_GRANT_PERSISTABLE_URI_PERMISSION = 0x00000040
    const val FLAG_GRANT_PREFIX_URI_PERMISSION = 0x00000080

    const val GRANT_FLAGS: Int =
        FLAG_GRANT_READ_URI_PERMISSION or
            FLAG_GRANT_WRITE_URI_PERMISSION or
            FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
            FLAG_GRANT_PREFIX_URI_PERMISSION

    data class Parsed(
        val componentPackage: String?,
        val componentClass: String?,
        val packageName: String?,
        val flags: Int,
    )

    sealed class Decision {
        data class Allow(val flags: Int) : Decision()
        data class Refuse(val reason: String) : Decision()
    }

    fun parse(uri: String): Parsed? {
        if (!uri.startsWith("intent:")) return null
        val marker = uri.indexOf("#Intent;")
        if (marker < 0) return null
        val end = uri.lastIndexOf(";end")
        if (end < marker) return null
        val section = uri.substring(marker + "#Intent;".length, end)
        var component: String? = null
        var packageName: String? = null
        var flags = 0
        for (field in splitFields(section)) {
            val eq = field.indexOf('=')
            if (eq <= 0) continue
            val key = field.substring(0, eq)
            val value = field.substring(eq + 1)
            when (key) {
                "component" -> component = value
                "package" -> packageName = value
                "flags" -> flags = parseFlags(value) ?: return null
            }
        }
        val componentPackage: String?
        val componentClass: String?
        if (component.isNullOrBlank()) {
            componentPackage = null
            componentClass = null
        } else {
            val slash = component.indexOf('/')
            if (slash <= 0 || slash == component.lastIndex) return null
            componentPackage = component.substring(0, slash)
            val classPart = component.substring(slash + 1)
            componentClass = if (classPart.startsWith(".")) componentPackage + classPart else classPart
        }
        return Parsed(
            componentPackage = componentPackage,
            componentClass = componentClass,
            packageName = packageName,
            flags = flags,
        )
    }

    fun decide(
        uri: String,
        ownPackage: String,
        ownComponentExported: (className: String) -> Boolean,
    ): Decision {
        val parsed = parse(uri) ?: return Decision.Refuse("unreadable shortcut intent")
        val stripped = parsed.flags and GRANT_FLAGS.inv()
        val targetPackage = parsed.componentPackage ?: parsed.packageName
        if (targetPackage == ownPackage) {
            val className = parsed.componentClass
            if (className.isNullOrEmpty() || !ownComponentExported(className)) {
                return Decision.Refuse("shortcut targets a private Screenout component")
            }
        }
        return Decision.Allow(stripped)
    }

    /** Package the shortcut will open, when the stored intent names one. */
    fun targetPackage(uri: String): String? {
        val parsed = parse(uri) ?: return null
        return parsed.componentPackage ?: parsed.packageName
    }

    private fun parseFlags(raw: String): Int? {
        return if (raw.startsWith("0x") || raw.startsWith("0X")) {
            raw.substring(2).toLongOrNull(16)?.toInt()
        } else {
            raw.toLongOrNull()?.toInt()
        }
    }

    private fun splitFields(section: String): List<String> {
        val fields = mutableListOf<String>()
        val current = StringBuilder()
        var index = 0
        while (index < section.length) {
            val char = section[index]
            if (char == '\\' && index + 1 < section.length) {
                current.append(section[index + 1])
                index += 2
                continue
            }
            if (char == ';') {
                if (current.isNotEmpty()) fields.add(current.toString())
                current.clear()
            } else {
                current.append(char)
            }
            index++
        }
        if (current.isNotEmpty()) fields.add(current.toString())
        return fields
    }
}
