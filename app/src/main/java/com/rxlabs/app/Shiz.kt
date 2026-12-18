package com.rxlabs.app

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/** Status dan izin Shizuku (dasar untuk fitur booster). */
internal object Shiz {
    const val OFF = 0
    const val DENIED = 1
    const val READY = 2

    @JvmStatic
    fun state(): Int {
        return try {
            if (!Shizuku.pingBinder() || Shizuku.isPreV11()) {
                OFF
            } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                READY
            } else {
                DENIED
            }
        } catch (_: Throwable) {
            OFF
        }
    }

    @JvmStatic
    fun request(done: Runnable) {
        val listener = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(code: Int, result: Int) {
                Shizuku.removeRequestPermissionResultListener(this)
                done.run()
            }
        }
        Shizuku.addRequestPermissionResultListener(listener)
        Shizuku.requestPermission(10)
    }
}
