package com.notrckr.screenout

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** File names and the Pictures album used for saved screenshots. No Android APIs. */
internal object ScreenshotNames {
    const val ALBUM = "Screenout"
    const val RELATIVE_PATH = "Pictures/Screenout"

    private val formatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS")

    private val safeFileName = Regex("Screenout_[0-9_]+\\.png")

    fun displayName(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val stamp = formatter.withZone(zone).format(Instant.ofEpochMilli(epochMillis))
        return "Screenout_$stamp.png"
    }

    fun isSafeFileName(name: String): Boolean = safeFileName.matches(name)
}
