package com.notrckr.screenout

import android.content.Context
import android.content.SharedPreferences

/** Persists [LauncherCatalog] order and shortcut records in app preferences. */
internal class LauncherStore(private val prefs: SharedPreferences) {
    fun read(): LauncherCatalog =
        LauncherCatalog.fromEntries(LauncherCatalog.decodeEntries(prefs.getString(KEY, null)))

    fun readShortcuts(): List<ShortcutRecord> = ShortcutRecords.decode(prefs.getString(SHORTCUTS, null))

    fun write(catalog: LauncherCatalog) {
        prefs.edit().putString(KEY, LauncherCatalog.encode(catalog.entries())).apply()
    }

    fun writeShortcuts(records: List<ShortcutRecord>) {
        prefs.edit().putString(SHORTCUTS, ShortcutRecords.encode(records)).apply()
    }

    fun register(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregister(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        private const val PREFS = "screenout_launcher"
        private const val KEY = "packages"
        private const val SHORTCUTS = "shortcuts"

        fun create(context: Context): LauncherStore {
            return LauncherStore(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
        }
    }
}
