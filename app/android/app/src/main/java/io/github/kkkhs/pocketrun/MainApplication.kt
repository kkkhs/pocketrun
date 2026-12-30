package io.github.kkkhs.pocketrun

import android.app.Application
import android.os.Build
import io.github.kkkhs.pocketrun.di.PocketRunAppContainer

class MainApplication : Application() {
    internal val container: PocketRunAppContainer by lazy {
        PocketRunAppContainer(this)
    }

    internal val runtime: PocketRunRuntime by lazy {
        PocketRunRuntime(container)
    }

    override fun onCreate() {
        super.onCreate()
        if (!isDisplayDemoProcess()) {
            container.initializeProcessComponents()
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
