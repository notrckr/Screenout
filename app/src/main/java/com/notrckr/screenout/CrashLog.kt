package com.notrckr.screenout

import android.app.Application
import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** The most recent uncaught exception, kept in an app-private file. */
internal object CrashLog {
    const val MAX_CHARS = 8_000

    fun install(app: Application) {
        if (installed) return
        installed = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                write(app, thread, error)
            } catch (t: Throwable) {
                Log.e(TAG, "Could not store the crash", t)
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun format(error: Throwable): String {
        val writer = StringWriter()
        error.printStackTrace(PrintWriter(writer))
        return writer.toString().take(MAX_CHARS)
    }

    fun read(context: Context): String? {
        val file = file(context)
        if (!file.isFile) return null
        return try {
            file.readText().trim().take(MAX_CHARS).ifBlank { null }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the crash log", e)
            null
        }
    }

    private fun write(context: Context, thread: Thread, error: Throwable) {
        val body = "thread: ${thread.name}\n${format(error)}"
        file(context).writeText(body.take(MAX_CHARS))
    }

    private fun file(context: Context): File = File(context.applicationContext.filesDir, FILE)

    private const val FILE = "last-crash.txt"
    private const val TAG = "CrashLog"

    @Volatile
    private var installed = false
}
