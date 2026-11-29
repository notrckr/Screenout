package com.notrckr.screenout

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * A shortcut pinned on the bubble.
 * [intentUri] is `Intent.toUri(Intent.URI_INTENT_SCHEME)` for a legacy
 * create-shortcut result. [hostShortcutId] is set only when this device
 * granted shortcut-host permission and the shortcut was read from LauncherApps.
 */
internal data class ShortcutRecord(
    val id: String,
    val label: String,
    val intentUri: String,
    val iconFile: String,
    val sourcePackage: String,
    val hostShortcutId: String = "",
)

internal object ShortcutRecords {
    fun encode(records: List<ShortcutRecord>): String {
        val seen = mutableSetOf<String>()
        return records.mapNotNull { record ->
            val id = record.id.trim()
            if (id.isEmpty() || !seen.add(id)) return@mapNotNull null
            if (record.intentUri.isBlank() && record.hostShortcutId.isBlank()) return@mapNotNull null
            listOf(
                id,
                record.label,
                record.intentUri,
                safeIconFile(record.iconFile).orEmpty(),
                record.sourcePackage,
                record.hostShortcutId,
            ).joinToString("\t") { field -> URLEncoder.encode(field, CHARSET) }
        }.joinToString("\n")
    }

    fun decode(raw: String?): List<ShortcutRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        val seen = mutableSetOf<String>()
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 6) return@mapNotNull null
            val values = try {
                parts.map { URLDecoder.decode(it, CHARSET) }
            } catch (e: IllegalArgumentException) {
                return@mapNotNull null
            }
            val id = values[0].trim()
            val intentUri = values[2]
            val hostId = values[5].trim()
            if (id.isEmpty() || !seen.add(id)) return@mapNotNull null
            if (intentUri.isBlank() && hostId.isEmpty()) return@mapNotNull null
            ShortcutRecord(
                id = id,
                label = values[1],
                intentUri = intentUri,
                iconFile = safeIconFile(values[3]).orEmpty(),
                sourcePackage = values[4].trim(),
                hostShortcutId = hostId,
            )
        }.toList()
    }

    /** Icon names are a single file in the shortcuts directory, never a path. */
    fun safeIconFile(name: String): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || !ICON_FILE.matches(trimmed)) return null
        return trimmed
    }

    private const val CHARSET = "UTF-8"
    private val ICON_FILE = Regex("[A-Za-z0-9._-]+")
}
