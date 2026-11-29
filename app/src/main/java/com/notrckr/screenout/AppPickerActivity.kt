package com.notrckr.screenout

import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Filter
import android.widget.Filterable
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.tabs.TabLayout
import com.notrckr.screenout.databinding.ActivityAppPickerBinding
import java.util.UUID

/**
 * Adds an app or a shortcut to the bubble.
 * The Pintasan tab lists [Intent.ACTION_CREATE_SHORTCUT] publishers. Dynamic
 * shortcuts such as WhatsApp "New chat" are listed only when this app is the
 * default launcher and [LauncherApps.hasShortcutHostPermission] is true.
 */
class AppPickerActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAppPickerBinding
    private lateinit var apps: AppAdapter
    private lateinit var shortcuts: ShortcutAdapter
    private var showingApps = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAppPickerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.pickerRoot) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val chosen = LauncherStore.create(this).read().packages().toSet()
        val launchable = launchableApps().filter { it.packageName !in chosen && it.packageName != packageName }
        apps = AppAdapter(launchable)
        shortcuts = ShortcutAdapter(shortcutChoices())
        binding.pickerTabs.addTab(binding.pickerTabs.newTab().setText(R.string.launcher_tab_apps))
        binding.pickerTabs.addTab(binding.pickerTabs.newTab().setText(R.string.launcher_tab_shortcuts))
        binding.pickerTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = showTab(tab.position == 0)

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit

            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        binding.pickerList.setOnItemClickListener { _, _, position, _ ->
            if (showingApps) onApp(apps.getItem(position) ?: return@setOnItemClickListener)
            else onShortcut(shortcuts.getItem(position) ?: return@setOnItemClickListener)
        }
        binding.pickerSearch.doAfterTextChanged { text ->
            val query = text?.toString().orEmpty()
            if (showingApps) apps.filter.filter(query) else shortcuts.filter.filter(query)
        }
        showTab(apps = true)
    }

    private fun showTab(apps: Boolean) {
        showingApps = apps
        binding.pickerList.adapter = if (apps) this.apps else shortcuts
        binding.pickerSearch.hint = getString(
            if (apps) R.string.launcher_search else R.string.launcher_search_shortcuts,
        )
        val query = binding.pickerSearch.text?.toString().orEmpty()
        if (apps) this.apps.filter.filter(query) else shortcuts.filter.filter(query)
    }

    private fun onApp(app: LaunchableApp) {
        val store = LauncherStore.create(this)
        val catalog = store.read()
        catalog.add(app.packageName)
        store.write(catalog)
        finish()
    }

    private fun onShortcut(choice: ShortcutChoice) {
        val hostId = choice.hostShortcutId
        if (hostId == null) {
            startActivity(
                Intent(this, ShortcutCreateActivity::class.java)
                    .putExtra(ShortcutCreateActivity.EXTRA_PACKAGE, choice.packageName)
                    .putExtra(ShortcutCreateActivity.EXTRA_CLASS, choice.className),
            )
            finish()
            return
        }
        val id = UUID.randomUUID().toString()
        val iconFile = choice.icon?.let { drawable ->
            val bitmap = ShortcutIcons.bitmapFrom(drawable)
            val name = ShortcutIcons.save(this, id, bitmap)
            bitmap.recycle()
            name
        }.orEmpty()
        val record = ShortcutRecord(
            id = id,
            label = choice.label,
            intentUri = "",
            iconFile = iconFile,
            sourcePackage = choice.packageName,
            hostShortcutId = hostId,
        )
        val store = LauncherStore.create(this)
        val catalog = store.read()
        if (!catalog.addPin(id)) return
        store.writeShortcuts(store.readShortcuts() + record)
        store.write(catalog)
        finish()
    }

    private fun launchableApps(): List<LaunchableApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = query(intent)
        return resolved.map { info ->
            LaunchableApp(
                packageName = info.activityInfo.packageName,
                label = info.loadLabel(packageManager).toString(),
                info = info,
            )
        }.sortedBy { it.label.lowercase() }
    }

    private fun shortcutChoices(): List<ShortcutChoice> {
        val creators = query(Intent(Intent.ACTION_CREATE_SHORTCUT))
            .filter { it.activityInfo.packageName != packageName }
            .map { info ->
                ShortcutChoice(
                    label = info.loadLabel(packageManager).toString(),
                    subtitle = info.activityInfo.packageName,
                    packageName = info.activityInfo.packageName,
                    className = info.activityInfo.name,
                    hostShortcutId = null,
                    icon = info.loadIcon(packageManager),
                )
            }
        return (creators + hostShortcuts()).sortedBy { it.label.lowercase() }
    }

    /**
     * Manifest, dynamic, and pinned shortcuts are visible only to the default
     * launcher. On a normal install this list is empty.
     */
    private fun hostShortcuts(): List<ShortcutChoice> {
        val apps = getSystemService(LauncherApps::class.java) ?: return emptyList()
        if (!apps.hasShortcutHostPermission()) return emptyList()
        val query = LauncherApps.ShortcutQuery().setQueryFlags(
            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
        )
        val shortcuts = try {
            apps.getShortcuts(query, Process.myUserHandle()).orEmpty()
        } catch (e: Exception) {
            Log.w(TAG, "Could not read launcher shortcuts", e)
            emptyList()
        }
        return shortcuts.mapNotNull { shortcut ->
            val packageName = shortcut.`package`
            if (packageName == this.packageName) return@mapNotNull null
            val label = shortcut.shortLabel?.toString().orEmpty().ifBlank { shortcut.id }
            val icon = try {
                apps.getShortcutIconDrawable(shortcut, resources.displayMetrics.densityDpi)
            } catch (e: Exception) {
                null
            }
            ShortcutChoice(
                label = label,
                subtitle = packageName,
                packageName = packageName,
                className = "",
                hostShortcutId = shortcut.id,
                icon = icon,
            )
        }
    }

    private fun query(intent: Intent): List<ResolveInfo> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, 0)
        }
    }

    private fun row(icon: Drawable?, title: String, subtitle: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val pad = resources.getDimensionPixelSize(R.dimen.section_spacing)
            setPadding(pad, pad / 2, pad, pad / 2)
            val image = ImageView(this@AppPickerActivity).apply {
                val size = resources.getDimensionPixelSize(R.dimen.launcher_icon)
                layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = pad / 2 }
                if (icon != null) setImageDrawable(icon) else setImageResource(R.drawable.ic_stat_bubble)
            }
            val text = LinearLayout(this@AppPickerActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            text.addView(TextView(this@AppPickerActivity).apply {
                this.text = title
                textSize = 16f
            })
            if (subtitle.isNotEmpty()) {
                text.addView(TextView(this@AppPickerActivity).apply {
                    this.text = subtitle
                    textSize = 12f
                })
            }
            addView(image)
            addView(text)
        }
    }

    private data class LaunchableApp(
        val packageName: String,
        val label: String,
        val info: ResolveInfo,
    )

    private data class ShortcutChoice(
        val label: String,
        val subtitle: String,
        val packageName: String,
        val className: String,
        val hostShortcutId: String?,
        val icon: Drawable?,
    )

    private inner class AppAdapter(apps: List<LaunchableApp>) : BaseAdapter(), Filterable {
        private val all = apps
        private var shown = apps

        override fun getCount(): Int = shown.size

        override fun getItem(position: Int): LaunchableApp? = shown.getOrNull(position)

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val app = shown[position]
            return row(app.info.loadIcon(packageManager), app.label, "")
        }

        override fun getFilter(): Filter = object : Filter() {
            override fun performFiltering(constraint: CharSequence?): FilterResults {
                val query = constraint?.toString()?.trim().orEmpty()
                val matched = if (query.isEmpty()) all else all.filter { it.label.contains(query, ignoreCase = true) }
                return FilterResults().apply {
                    values = matched
                    count = matched.size
                }
            }

            @Suppress("UNCHECKED_CAST")
            override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
                shown = (results?.values as? List<LaunchableApp>) ?: emptyList()
                notifyDataSetChanged()
            }
        }
    }

    private inner class ShortcutAdapter(choices: List<ShortcutChoice>) : BaseAdapter(), Filterable {
        private val all = choices
        private var shown = choices

        override fun getCount(): Int = shown.size

        override fun getItem(position: Int): ShortcutChoice? = shown.getOrNull(position)

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val choice = shown[position]
            return row(choice.icon, choice.label, choice.subtitle)
        }

        override fun getFilter(): Filter = object : Filter() {
            override fun performFiltering(constraint: CharSequence?): FilterResults {
                val query = constraint?.toString()?.trim().orEmpty()
                val matched = if (query.isEmpty()) {
                    all
                } else {
                    all.filter {
                        it.label.contains(query, ignoreCase = true) ||
                            it.subtitle.contains(query, ignoreCase = true)
                    }
                }
                return FilterResults().apply {
                    values = matched
                    count = matched.size
                }
            }

            @Suppress("UNCHECKED_CAST")
            override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
                shown = (results?.values as? List<ShortcutChoice>) ?: emptyList()
                notifyDataSetChanged()
            }
        }
    }

    private companion object {
        const val TAG = "AppPicker"
    }
}
