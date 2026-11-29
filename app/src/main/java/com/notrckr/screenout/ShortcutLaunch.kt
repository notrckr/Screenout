package com.notrckr.screenout

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.util.Log

/** Launches a stored shortcut from the overlay, after [ShortcutIntentPolicy] allows it. */
internal object ShortcutLaunch {
    fun start(context: Context, record: ShortcutRecord): Outcome {
        checkFlags()
        if (record.hostShortcutId.isNotEmpty()) return startHost(context, record)
        val decision = ShortcutIntentPolicy.decide(record.intentUri, context.packageName) { className ->
            ownComponentExported(context, className)
        }
        val allow = decision as? ShortcutIntentPolicy.Decision.Allow
        if (allow == null) {
            Log.w(TAG, "Refused shortcut ${record.id}: ${(decision as ShortcutIntentPolicy.Decision.Refuse).reason}")
            return Outcome.Blocked
        }
        val intent = try {
            Intent.parseUri(record.intentUri, Intent.URI_INTENT_SCHEME)
        } catch (e: Exception) {
            Log.w(TAG, "Could not parse shortcut ${record.id}", e)
            return Outcome.Failed
        }
        val hadGrant = intent.flags and ShortcutIntentPolicy.GRANT_FLAGS != 0
        intent.flags = allow.flags
        intent.selector = null
        if (hadGrant) intent.clipData = null
        return if (AppLaunch.start(context, intent, record.id.hashCode())) Outcome.Started else Outcome.Failed
    }

    private fun startHost(context: Context, record: ShortcutRecord): Outcome {
        if (record.sourcePackage.isBlank() || record.hostShortcutId.isBlank()) return Outcome.Failed
        val apps = context.getSystemService(LauncherApps::class.java) ?: return Outcome.Failed
        if (!apps.hasShortcutHostPermission()) {
            Log.w(TAG, "Shortcut host permission is not granted")
            return Outcome.Failed
        }
        return try {
            val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ActivityOptions.makeBasic().apply {
                    pendingIntentBackgroundActivityStartMode =
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                }.toBundle()
            } else {
                null
            }
            apps.startShortcut(
                record.sourcePackage,
                record.hostShortcutId,
                null,
                options,
                Process.myUserHandle(),
            )
            Outcome.Started
        } catch (e: Exception) {
            Log.w(TAG, "Could not start host shortcut ${record.id}", e)
            Outcome.Failed
        }
    }

    private fun ownComponentExported(context: Context, className: String): Boolean {
        return try {
            context.packageManager.getActivityInfo(ComponentName(context.packageName, className), 0).exported
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun checkFlags() {
        check(ShortcutIntentPolicy.FLAG_GRANT_READ_URI_PERMISSION == Intent.FLAG_GRANT_READ_URI_PERMISSION)
        check(ShortcutIntentPolicy.FLAG_GRANT_WRITE_URI_PERMISSION == Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        check(ShortcutIntentPolicy.FLAG_GRANT_PERSISTABLE_URI_PERMISSION == Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        check(ShortcutIntentPolicy.FLAG_GRANT_PREFIX_URI_PERMISSION == Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
    }

    enum class Outcome { Started, Blocked, Failed }

    private const val TAG = "ShortcutLaunch"
}
