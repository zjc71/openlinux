package org.openlinux.app

import android.app.Application

class OpenLinuxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Live.init(this)
    }
}
