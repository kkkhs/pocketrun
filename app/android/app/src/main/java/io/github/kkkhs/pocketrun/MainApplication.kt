package io.github.kkkhs.pocketrun

import android.app.Application
import android.os.Build
import com.facebook.react.PackageList
import com.facebook.react.ReactApplication
import com.facebook.react.ReactHost
import com.facebook.react.ReactNativeApplicationEntryPoint.loadReactNative
import com.facebook.react.defaults.DefaultReactHost.getDefaultReactHost

class MainApplication : Application(), ReactApplication {

  override val reactHost: ReactHost by lazy {
    getDefaultReactHost(
      context = applicationContext,
      packageList =
        PackageList(this).packages.apply {
          add(DeviceInfoPackage())
        },
    )
  }

  override fun onCreate() {
    super.onCreate()
    if (!isDisplayDemoProcess()) {
      loadReactNative(this)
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
