package com.example.search.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.File

object NetworkStatus {
    fun isOnline(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            true // Fail open if system service check throws on unusual OEM builds
        }
    }
}

object GlobalCrashGuard {
    private const val CRASH_FILE_NAME = "last_crash.txt"

    @Volatile
    private var installed = false

    fun crashFile(context: Context): File = File(context.filesDir, CRASH_FILE_NAME)

    fun install(context: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            val appCtx = context.applicationContext
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                AppErrorHandler.writeCrashReport(
                    crashFile = crashFile(appCtx),
                    threadName = thread.name,
                    throwable = throwable
                )
                previous?.uncaughtException(thread, throwable)
            }
            installed = true
        }
    }
}
