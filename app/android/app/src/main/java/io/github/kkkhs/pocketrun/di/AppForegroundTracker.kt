package io.github.kkkhs.pocketrun.di

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-scoped Activity lifecycle tracker exposing reactive foreground visibility.
 * Replaces per-Activity static foreground flags without coupling domain logic to Activity classes.
 */
internal class AppForegroundTracker : Application.ActivityLifecycleCallbacks {
    private val startedCount = AtomicInteger(0)
    private val registered = AtomicBoolean(false)

    private val _inForeground = MutableStateFlow(false)
    val inForeground: StateFlow<Boolean> = _inForeground.asStateFlow()

    val currentStartedCount: Int
        get() = startedCount.get()

    fun register(application: Application) {
        if (registered.compareAndSet(false, true)) {
            application.registerActivityLifecycleCallbacks(this)
        }
    }

    fun unregister(application: Application) {
        if (registered.compareAndSet(true, false)) {
            application.unregisterActivityLifecycleCallbacks(this)
            startedCount.set(0)
            _inForeground.value = false
        }
    }

    internal fun onActivityStartedEvent() {
        val next = startedCount.incrementAndGet()
        _inForeground.value = next > 0
    }

    internal fun onActivityStoppedEvent() {
        val next = startedCount.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
        _inForeground.value = next > 0
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityStarted(activity: Activity) {
        onActivityStartedEvent()
    }

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) {
        onActivityStoppedEvent()
    }

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
