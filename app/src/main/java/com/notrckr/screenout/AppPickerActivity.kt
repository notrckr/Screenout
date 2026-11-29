package com.notrckr.screenout

import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Filter
import android.widget.Filterable
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import com.notrckr.screenout.databinding.ActivityAppPickerBinding

/** Lists launchable apps so the user can add one to the bubble. */
class AppPickerActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAppPickerBinding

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
        val apps = launchableApps().filter { it.packageName !in chosen && it.packageName != packageName }
        val adapter = AppAdapter(apps)
        binding.pickerList.adapter = adapter
        binding.pickerList.setOnItemClickListener { _, _, position, _ ->
            val app = adapter.getItem(position) ?: return@setOnItemClickListener
            val store = LauncherStore.create(this)
            val catalog = store.read()
            catalog.add(app.packageName)
            store.write(catalog)
            finish()
        }
        binding.pickerSearch.doAfterTextChanged { text ->
            adapter.filter.filter(text?.toString().orEmpty())
        }
    }

    private fun launchableApps(): List<LaunchableApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, 0)
        }
        return resolved.map { info ->
            LaunchableApp(
                packageName = info.activityInfo.packageName,
                label = info.loadLabel(packageManager).toString(),
                info = info,
            )
        }.sortedBy { it.label.lowercase() }
    }

    private data class LaunchableApp(
        val packageName: String,
        val label: String,
        val info: ResolveInfo,
    )

    private inner class AppAdapter(apps: List<LaunchableApp>) : BaseAdapter(), Filterable {
        private val all = apps
        private var shown = apps

        override fun getCount(): Int = shown.size

        override fun getItem(position: Int): LaunchableApp? = shown.getOrNull(position)

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = (convertView as? LinearLayout) ?: LinearLayout(this@AppPickerActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                val pad = resources.getDimensionPixelSize(R.dimen.section_spacing)
                setPadding(pad, pad / 2, pad, pad / 2)
            }
            row.removeAllViews()
            val app = shown[position]
            val icon = ImageView(this@AppPickerActivity).apply {
                val size = resources.getDimensionPixelSize(R.dimen.launcher_icon)
                layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = pad(8) }
                setImageDrawable(app.info.loadIcon(packageManager))
            }
            val label = TextView(this@AppPickerActivity).apply {
                text = app.label
                textSize = 16f
            }
            row.addView(icon)
            row.addView(label)
            return row
        }

        override fun getFilter(): Filter = object : Filter() {
            override fun performFiltering(constraint: CharSequence?): FilterResults {
                val query = constraint?.toString()?.trim().orEmpty()
                val matched = if (query.isEmpty()) {
                    all
                } else {
                    all.filter { it.label.contains(query, ignoreCase = true) }
                }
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

        private fun pad(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()
    }
}
