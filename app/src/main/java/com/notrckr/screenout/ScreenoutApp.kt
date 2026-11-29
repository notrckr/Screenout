package com.notrckr.screenout

import android.app.Application

class ScreenoutApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
