package dev.bulu.veil

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

class VeilApp : Application() {
    /** Created on first use from the UI process only (GeckoView child processes also run Application.onCreate). */
    val browser: Browser by lazy { Browser(this).also { wireLifecycle(it) } }

    private fun wireLifecycle(b: Browser) {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                b.saveNow()
                b.lock.onAppBackground(b.settings.value.lockDelay)
            }

            override fun onStart(owner: LifecycleOwner) {
                b.lock.onAppForeground(b.settings.value.lockDelay)
            }
        })
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_OFF && b.settings.value.lockOnScreenOff) {
                    b.saveNow()
                    b.lock.onScreenOff()
                }
            }
        }
        registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    companion object {
        fun browser(context: Context): Browser = (context.applicationContext as VeilApp).browser
    }
}
