package com.rxlabs.app

import android.content.Context

internal object BuildInfo {
    fun name(c: Context): String = try {
        c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "?"
    } catch (_: Throwable) {
        "?"
    }
}
