package com.notrckr.screenout

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Compact app grid drawn beside the bubble.
 * The window itself is the full screen so a tap outside the card closes it,
 * and the card is given an explicit measured size.
 * Call from the main thread.
 */
internal class LauncherPanel(base: Context) {
    private val context: Context = OverlayTheme.wrap(base)
    private val windowManager: WindowManager? = context.getSystemService(WindowManager::class.java)
    private val store = LauncherStore.create(context)
    private var root: View? = null
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        if (root != null) {
            try {
                bindGrid()
            } catch (e: Exception) {
                Log.e(TAG, "Could not refresh the launcher", e)
            }
        }
    }

    val isShowing: Boolean
        get() = root != null

    fun show(anchor: Rect) {
        if (root != null) {
            hide()
            return
        }
        val manager = windowManager
        if (manager == null) {
            Log.e(TAG, "WindowManager is missing")
            return
        }
        val view = try {
            @SuppressLint("InflateParams")
            LayoutInflater.from(context).inflate(R.layout.view_launcher_panel, null)
        } catch (t: Throwable) {
            Log.e(TAG, "Could not inflate the launcher", t)
            CrashLog.record(context, t)
            return
        }
        view.findViewById<View>(R.id.launcherScrim).setOnClickListener { hide() }
        view.findViewById<View>(R.id.launcherCard).setOnClickListener { /* consume */ }
        view.findViewById<View>(R.id.launcherSettings).setOnClickListener {
            hide()
            openScreenout()
        }
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        view.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                hide()
                true
            } else {
                false
            }
        }
        val params = fullScreenParams()
        if (params.width < 1 || params.height < 1) {
            Log.e(TAG, "Launcher window measured as ${params.width}x${params.height}")
            return
        }
        try {
            manager.addView(view, params)
        } catch (e: RuntimeException) {
            Log.e(TAG, "Could not show the app launcher", e)
            return
        }
        root = view
        view.requestFocus()
        placeCard(view, anchor, params)
        store.register(prefsListener)
        try {
            bindGrid()
        } catch (e: Exception) {
            Log.e(TAG, "Could not fill the launcher", e)
        }
        Log.i(TAG, "Launcher shown ${params.width}x${params.height}")
    }

    fun hide() {
        store.unregister(prefsListener)
        val view = root ?: return
        root = null
        view.setOnKeyListener(null)
        try {
            windowManager?.removeView(view)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Launcher was already detached", e)
        }
    }

    private fun bindGrid() {
        val grid = root?.findViewById<GridLayout>(R.id.launcherGrid) ?: return
        val catalog = store.read()
        val records = store.readShortcuts()
        val byId = records.associateBy { it.id }
        val installed = installedPackages(
            catalog.packages() +
                records.map { it.sourcePackage } +
                records.mapNotNull { ShortcutIntentPolicy.targetPackage(it.intentUri) },
        )
        val appsRemoved = catalog.retainInstalled(installed).isNotEmpty()
        val drop = catalog.shortcutIds().filter { id ->
            val record = byId[id]
            record == null || !shortcutUsable(record, installed)
        }
        if (drop.isNotEmpty()) {
            drop.forEach { id ->
                catalog.removePin(id)
                ShortcutIcons.delete(context, byId[id]?.iconFile)
            }
            store.writeShortcuts(records.filter { it.id !in drop.toSet() })
        }
        if (appsRemoved || drop.isNotEmpty()) store.write(catalog)
        grid.removeAllViews()
        val cell = context.resources.getDimensionPixelSize(R.dimen.launcher_cell)
        for (entry in catalog.entries()) {
            when (entry) {
                is LauncherEntry.App -> grid.addView(appCell(entry.packageName, cell))
                is LauncherEntry.Pin -> {
                    val record = byId[entry.id] ?: continue
                    grid.addView(shortcutCell(record, cell))
                }
            }
        }
        grid.addView(addCell(cell))
    }

    private fun appCell(packageName: String, cell: Int): View {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = GridLayout.LayoutParams().apply {
                width = cell
                height = GridLayout.LayoutParams.WRAP_CONTENT
                setMargins(4, 4, 4, 4)
            }
        }
        val icon = ImageView(context).apply {
            val size = context.resources.getDimensionPixelSize(R.dimen.launcher_icon)
            layoutParams = LinearLayout.LayoutParams(size, size)
            try {
                setImageDrawable(context.packageManager.getApplicationIcon(packageName))
            } catch (e: Exception) {
                Log.w(TAG, "Could not load app icon", e)
                setImageResource(R.drawable.ic_stat_bubble)
            }
        }
        val label = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            gravity = Gravity.CENTER_HORIZONTAL
            maxLines = 1
            text = try {
                context.packageManager.getApplicationLabel(
                    context.packageManager.getApplicationInfo(packageName, 0),
                )
            } catch (e: Exception) {
                Log.w(TAG, "Could not load app label", e)
                packageName
            }
            textSize = 11f
            setTextColor(context.getColor(R.color.bubble_icon))
        }
        column.addView(icon)
        column.addView(label)
        column.contentDescription = label.text
        column.setOnClickListener {
            launchPackage(packageName)
        }
        column.setOnLongClickListener {
            val catalog = store.read()
            if (catalog.remove(packageName)) {
                store.write(catalog)
                Toast.makeText(context, R.string.launcher_removed, Toast.LENGTH_SHORT).show()
            }
            true
        }
        return column
    }

    private fun shortcutCell(record: ShortcutRecord, cell: Int): View {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = GridLayout.LayoutParams().apply {
                width = cell
                height = GridLayout.LayoutParams.WRAP_CONTENT
                setMargins(4, 4, 4, 4)
            }
        }
        val iconSize = context.resources.getDimensionPixelSize(R.dimen.launcher_icon)
        val frame = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(iconSize, iconSize)
        }
        val icon = ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(iconSize, iconSize)
            try {
                val bitmap = ShortcutIcons.decode(context, record.iconFile)
                if (bitmap != null) setImageBitmap(bitmap) else setImageResource(R.drawable.ic_stat_bubble)
            } catch (e: Exception) {
                Log.w(TAG, "Could not show shortcut icon", e)
                setImageResource(R.drawable.ic_stat_bubble)
            }
        }
        frame.addView(icon)
        if (record.sourcePackage.isNotEmpty()) {
            val badgeSize = context.resources.getDimensionPixelSize(R.dimen.launcher_badge)
            val badge = ImageView(context).apply {
                layoutParams = FrameLayout.LayoutParams(badgeSize, badgeSize).apply {
                    gravity = Gravity.BOTTOM or Gravity.END
                }
                try {
                    setImageDrawable(context.packageManager.getApplicationIcon(record.sourcePackage))
                } catch (e: Exception) {
                    Log.w(TAG, "Could not load shortcut badge", e)
                    visibility = View.GONE
                }
            }
            frame.addView(badge)
        }
        val label = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            gravity = Gravity.CENTER_HORIZONTAL
            maxLines = 1
            text = record.label
            textSize = 11f
            setTextColor(context.getColor(R.color.bubble_icon))
        }
        column.addView(frame)
        column.addView(label)
        column.contentDescription = record.label
        column.setOnClickListener { launchShortcut(record) }
        column.setOnLongClickListener {
            removeShortcut(record)
            true
        }
        return column
    }

    private fun addCell(cell: Int): View {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = GridLayout.LayoutParams().apply {
                width = cell
                height = GridLayout.LayoutParams.WRAP_CONTENT
                setMargins(4, 4, 4, 4)
            }
            contentDescription = context.getString(R.string.launcher_add)
            setOnClickListener {
                val picker = android.content.Intent(context, AppPickerActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                if (!AppLaunch.start(context, picker)) {
                    Toast.makeText(context, R.string.launcher_open_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
        val plus = TextView(context).apply {
            val size = context.resources.getDimensionPixelSize(R.dimen.launcher_icon)
            layoutParams = LinearLayout.LayoutParams(size, size)
            gravity = Gravity.CENTER
            text = "+"
            textSize = 22f
            setTextColor(context.getColor(R.color.bubble_icon))
        }
        val caption = TextView(context).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            text = context.getString(R.string.launcher_add)
            textSize = 11f
            setTextColor(context.getColor(R.color.bubble_icon))
        }
        column.addView(plus)
        column.addView(caption)
        return column
    }

    private fun launchShortcut(record: ShortcutRecord) {
        when (ShortcutLaunch.start(context, record)) {
            ShortcutLaunch.Outcome.Started -> hide()
            ShortcutLaunch.Outcome.Blocked -> {
                Toast.makeText(context, R.string.launcher_shortcut_blocked, Toast.LENGTH_SHORT).show()
            }
            ShortcutLaunch.Outcome.Failed -> {
                Toast.makeText(context, R.string.launcher_shortcut_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun removeShortcut(record: ShortcutRecord) {
        val catalog = store.read()
        if (!catalog.removePin(record.id)) return
        store.write(catalog)
        store.writeShortcuts(store.readShortcuts().filter { it.id != record.id })
        ShortcutIcons.delete(context, record.iconFile)
        Toast.makeText(context, R.string.launcher_removed, Toast.LENGTH_SHORT).show()
    }

    private fun shortcutUsable(record: ShortcutRecord, installed: Set<String>): Boolean {
        if (record.hostShortcutId.isNotEmpty()) {
            return record.sourcePackage.isNotEmpty() && record.sourcePackage in installed
        }
        if (ShortcutIntentPolicy.parse(record.intentUri) == null) return false
        val target = ShortcutIntentPolicy.targetPackage(record.intentUri) ?: return true
        return target in installed
    }

    private fun launchPackage(packageName: String) {
        val launch = context.packageManager.getLaunchIntentForPackage(packageName)
        if (launch == null || !AppLaunch.start(context, launch)) {
            Toast.makeText(context, R.string.launcher_open_failed, Toast.LENGTH_SHORT).show()
            return
        }
        hide()
    }

    private fun openScreenout() {
        val intent = android.content.Intent(context, MainActivity::class.java)
        if (!AppLaunch.start(context, intent)) {
            Toast.makeText(context, R.string.open_app_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun installedPackages(names: List<String>): Set<String> {
        val manager = context.packageManager
        return names.filter { name ->
            try {
                manager.getApplicationInfo(name, 0)
                true
            } catch (e: PackageManager.NameNotFoundException) {
                false
            }
        }.toSet()
    }

    private fun placeCard(view: View, anchor: Rect, window: WindowManager.LayoutParams) {
        val card = view.findViewById<View>(R.id.launcherCard)
        val width = context.resources.getDimensionPixelSize(R.dimen.launcher_width)
        card.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val cardHeight = card.measuredHeight.coerceAtLeast(1)
        val gap = context.resources.getDimensionPixelSize(R.dimen.bubble_edge_margin)
        val onLeft = anchor.centerX() < window.width / 2
        var left = if (onLeft) anchor.right + gap else anchor.left - width - gap
        var top = anchor.top
        left = left.coerceIn(gap, (window.width - width - gap).coerceAtLeast(gap))
        top = top.coerceIn(gap, (window.height - cardHeight - gap).coerceAtLeast(gap))
        val params = card.layoutParams as FrameLayout.LayoutParams
        params.width = width
        params.height = cardHeight
        @SuppressLint("RtlHardcoded")
        params.gravity = Gravity.TOP or Gravity.LEFT
        params.leftMargin = left
        params.topMargin = top
        card.layoutParams = params
    }

    private fun fullScreenParams(): WindowManager.LayoutParams {
        val metrics = context.resources.displayMetrics
        val width: Int
        val height: Int
        val manager = windowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && manager != null) {
            val bounds = manager.maximumWindowMetrics.bounds
            width = bounds.width().coerceAtLeast(1)
            height = bounds.height().coerceAtLeast(1)
        } else {
            width = metrics.widthPixels.coerceAtLeast(1)
            height = metrics.heightPixels.coerceAtLeast(1)
        }
        return WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            @SuppressLint("RtlHardcoded")
            gravity = Gravity.TOP or Gravity.LEFT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private companion object {
        const val TAG = "LauncherPanel"
    }
}
