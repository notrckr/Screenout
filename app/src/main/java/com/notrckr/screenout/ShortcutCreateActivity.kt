package com.notrckr.screenout

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.util.Log
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.util.UUID

/**
 * Hosts [Intent.ACTION_CREATE_SHORTCUT]. The chosen publisher returns
 * [Intent.EXTRA_SHORTCUT_INTENT], name, and icon. Screenout is not the default
 * launcher, so this is the path that can pin shortcuts such as direct dial.
 */
class ShortcutCreateActivity : AppCompatActivity() {
    private val creator = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            try {
                save(data)
            } catch (t: Throwable) {
                Log.e(TAG, "Could not save the created shortcut", t)
                Toast.makeText(this, R.string.launcher_shortcut_failed, Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val packageName = intent.getStringExtra(EXTRA_PACKAGE)
        val className = intent.getStringExtra(EXTRA_CLASS)
        if (packageName.isNullOrBlank() || className.isNullOrBlank()) {
            finish()
            return
        }
        val create = Intent(Intent.ACTION_CREATE_SHORTCUT).setComponent(ComponentName(packageName, className))
        try {
            creator.launch(create)
        } catch (e: Exception) {
            Log.w(TAG, "Could not open shortcut publisher", e)
            Toast.makeText(this, R.string.launcher_open_failed, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun save(data: Intent) {
        @Suppress("DEPRECATION")
        val shortcut = data.parcelable(Intent.EXTRA_SHORTCUT_INTENT, Intent::class.java)
        @Suppress("DEPRECATION")
        val name = data.getCharSequenceExtra(Intent.EXTRA_SHORTCUT_NAME)?.toString()?.trim().orEmpty()
        if (shortcut == null || name.isEmpty()) {
            Toast.makeText(this, R.string.launcher_shortcut_blocked, Toast.LENGTH_SHORT).show()
            return
        }
        val uri = shortcut.toUri(Intent.URI_INTENT_SCHEME)
        val decision = ShortcutIntentPolicy.decide(uri, packageName) { className ->
            ownComponentExported(className)
        }
        if (decision is ShortcutIntentPolicy.Decision.Refuse) {
            Log.w(TAG, "Blocked created shortcut: ${decision.reason}")
            Toast.makeText(this, R.string.launcher_shortcut_blocked, Toast.LENGTH_SHORT).show()
            return
        }
        val id = UUID.randomUUID().toString()
        val bitmap = try {
            iconBitmap(data)
        } catch (t: Throwable) {
            Log.w(TAG, "Could not read shortcut icon", t)
            null
        }
        val iconFile = bitmap?.let { ShortcutIcons.save(this, id, it) }.orEmpty()
        bitmap?.recycle()
        val record = ShortcutRecord(
            id = id,
            label = name,
            intentUri = uri,
            iconFile = iconFile,
            sourcePackage = intent.getStringExtra(EXTRA_PACKAGE).orEmpty(),
        )
        val store = LauncherStore.create(this)
        val catalog = store.read()
        if (!catalog.addPin(id)) return
        store.writeShortcuts(store.readShortcuts() + record)
        store.write(catalog)
    }

    private fun iconBitmap(data: Intent): Bitmap? {
        @Suppress("DEPRECATION")
        val raw = data.parcelable(Intent.EXTRA_SHORTCUT_ICON, Bitmap::class.java)
        if (raw != null) {
            return try {
                raw.copy(Bitmap.Config.ARGB_8888, false)
            } catch (t: Throwable) {
                Log.w(TAG, "Could not copy shortcut bitmap", t)
                null
            }
        }
        @Suppress("DEPRECATION")
        val resource = data.parcelable(
            Intent.EXTRA_SHORTCUT_ICON_RESOURCE,
            Intent.ShortcutIconResource::class.java,
        ) ?: return null
        return try {
            val resources = packageManager.getResourcesForApplication(resource.packageName)
            val id = resources.getIdentifier(resource.resourceName, null, null)
            if (id == 0) null else ShortcutIcons.bitmapFrom(resources.getDrawable(id, null))
        } catch (e: Exception) {
            Log.w(TAG, "Could not load shortcut icon resource", e)
            null
        }
    }

    private fun ownComponentExported(className: String): Boolean {
        return try {
            packageManager.getActivityInfo(ComponentName(packageName, className), 0).exported
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun <T : Parcelable> Intent.parcelable(name: String, type: Class<T>): T? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                getParcelableExtra(name, type)
            } else {
                @Suppress("DEPRECATION")
                val value = getParcelableExtra<Parcelable>(name)
                if (type.isInstance(value)) type.cast(value) else null
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not read shortcut extra $name", t)
            null
        }
    }

    companion object {
        const val EXTRA_PACKAGE = "com.notrckr.screenout.extra.SHORTCUT_PACKAGE"
        const val EXTRA_CLASS = "com.notrckr.screenout.extra.SHORTCUT_CLASS"
        private const val TAG = "ShortcutCreate"
    }
}
