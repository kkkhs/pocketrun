package io.github.kkkhs.pocketrun

import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import com.facebook.react.ReactActivity
import com.facebook.react.ReactActivityDelegate
import com.facebook.react.defaults.DefaultNewArchitectureEntryPoint.fabricEnabled
import com.facebook.react.defaults.DefaultReactActivityDelegate
import com.facebook.react.uimanager.DisplayMetricsHolder

class MainActivity : ReactActivity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    DisplayMetricsHolder.initDisplayMetrics(this)
    val contentView = findViewById<View>(android.R.id.content) ?: return

    // Android 15/16 enforces edge-to-edge so adjustResize no longer resizes the window cleanly.
    // Applying the raw IME bottom inset to android.R.id.content lets react-native-safe-area-context
    // collapse its own bottom nav-bar inset to max(navBar - imeBottom, 0), yielding pixel-exact
    // keyboard avoidance with zero status-bar drift and zero double-padding.
    ViewCompat.setOnApplyWindowInsetsListener(contentView) { view, insets ->
      val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
      if (view.paddingBottom != imeBottom) {
        view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, imeBottom)
      }
      insets
    }
    ViewCompat.setWindowInsetsAnimationCallback(
        contentView,
        object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
          override fun onProgress(
              insets: WindowInsetsCompat,
              runningAnimations: MutableList<WindowInsetsAnimationCompat>,
          ): WindowInsetsCompat {
            val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            if (contentView.paddingBottom != imeBottom) {
              contentView.setPadding(
                  contentView.paddingLeft,
                  contentView.paddingTop,
                  contentView.paddingRight,
                  imeBottom,
              )
            }
            return insets
          }
        },
    )
    ViewCompat.requestApplyInsets(contentView)
  }

  override fun onResume() {
    super.onResume()
    isInForeground = true
    DisplayMetricsHolder.initDisplayMetrics(this)
  }

  override fun onPause() {
    isInForeground = false
    super.onPause()
  }

  override fun onConfigurationChanged(newConfig: Configuration) {
    super.onConfigurationChanged(newConfig)
    DisplayMetricsHolder.initDisplayMetrics(this)
  }

  /**
   * Returns the name of the main component registered from JavaScript. This is used to schedule
   * rendering of the component.
   */
  override fun getMainComponentName(): String = "PocketRun"

  /**
   * Returns the instance of the [ReactActivityDelegate]. We use [DefaultReactActivityDelegate]
   * which allows you to enable New Architecture with a single boolean flags [fabricEnabled]
   */
  override fun createReactActivityDelegate(): ReactActivityDelegate =
      DefaultReactActivityDelegate(this, mainComponentName, fabricEnabled)

  companion object {
    @Volatile
    var isInForeground: Boolean = false
      private set
  }
}
