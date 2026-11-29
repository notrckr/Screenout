package com.notrckr.screenout

import android.content.Context
import android.view.ContextThemeWrapper

/**
 * A service context uses the device theme, not the app theme. Overlay views
 * must be inflated and constructed with this wrapper or theme attributes fail.
 */
internal object OverlayTheme {
    fun wrap(base: Context): Context = ContextThemeWrapper(base, R.style.Theme_Screenout)
}
