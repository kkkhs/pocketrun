package io.github.kkkhs.pocketrun

import android.app.Application
import android.os.Build

class MainApplication : Application() {
    internal val runtime: PocketRunRuntime by lazy {
        PocketRunRuntime(applicationContext)
    }

    override fun onCreate() {
        super.onCreate()
        if (!isDisplayDemoProcess()) {
            // Eagerly register BinderTaskHostDisplayPort before UI starts.
            runtime.adb.getBackendStatus()
        }
    }

    private fun isDisplayDemoProcess(): Boolean {
        val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            null
        }
        return name?.endsWith(":display_demo") == true
    }
}
