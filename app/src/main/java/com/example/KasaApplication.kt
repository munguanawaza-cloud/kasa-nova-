package com.example

import android.app.Application
import com.example.core.CrashReporter

class KasaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.init(this)
    }
}
