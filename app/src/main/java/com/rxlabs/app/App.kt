package com.rxlabs.app

import android.app.Application
import android.content.Context

class App : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        VBox.attach(base)
    }

    override fun onCreate() {
        super.onCreate()
        VBox.create()
    }
}
