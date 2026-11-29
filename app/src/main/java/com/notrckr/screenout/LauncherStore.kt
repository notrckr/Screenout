package com.notrckr.screenout

import android.content.Context
import android.content.SharedPreferences

/** Persists [LauncherCatalog] order in app preferences. */
internal class LauncherStore(private val prefs: SharedPreferences) {
    fun read(): LauncherCatalog = LauncherCatalog(LauncherCatalog.decode(prefs.getString(KEY, null)))

    fun write(catalog: LauncherCatalog) {
        prefs.edit().putString(KEY, LauncherCatalog.encode(catalog.packages())).apply()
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

        fun create(context: Context): LauncherStore {
            return LauncherStore(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
        }
    }
}
