package com.example

import android.app.Application
import com.example.diagnostics.CrashLogManager

class LudoApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                CrashLogManager.writeCrashLog(
                    context = applicationContext,
                    throwable = throwable,
                    source = "UncaughtException[${thread.name}]"
                )
            } catch (_: Throwable) {
                // Never interfere with default crash propagation
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }
}
