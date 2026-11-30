package com.example.diagnostics

import android.content.Context
import com.example.BuildConfig
import com.example.data.SavedGameRepository
import com.example.engine.GameState
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * Global crash diagnostics helper.
 * Records uncaught exceptions and coroutine failures along with app version, timestamp,
 * full stack trace, and a JSON dump of the latest [GameState] into internal storage (`crash_last.txt`).
 */
object CrashLogManager {
    const val CRASH_FILE_NAME: String = "crash_last.txt"

    private val currentGameState = AtomicReference<GameState?>(null)

    fun updateGameState(state: GameState?) {
        currentGameState.set(state)
    }

    fun getCurrentGameState(): GameState? = currentGameState.get()

    fun crashFile(context: Context): File = File(context.applicationContext.filesDir, CRASH_FILE_NAME)

    fun hasCrashLog(context: Context): Boolean {
        val f = crashFile(context)
        return f.exists() && f.length() > 0L
    }

    fun readCrashLog(context: Context): String? {
        return runCatching {
            val f = crashFile(context)
            if (f.exists() && f.length() > 0L) f.readText(Charsets.UTF_8) else null
        }.getOrNull()
    }

    fun deleteCrashLog(context: Context) {
        runCatching {
            val f = crashFile(context)
            if (f.exists()) f.delete()
        }
    }

    fun writeCrashLog(
        context: Context,
        throwable: Throwable,
        source: String = "UncaughtException"
    ) {
        runCatching {
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            val stackTrace = sw.toString()

            val stateJson = runCatching {
                val snapshot = currentGameState.get()
                if (snapshot != null) {
                    SavedGameRepository.encodeGameStateToJson(snapshot)
                } else {
                    "null (no active match)"
                }
            }.getOrElse { err ->
                "failed_to_serialize_game_state: ${err.message}"
            }

            val report = buildString {
                appendLine("=== Games for M Crash Report ===")
                appendLine("App Version: ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE}, debug=${BuildConfig.DEBUG})")
                appendLine("Time: $timestamp")
                appendLine("Source: $source")
                appendLine("Thread: ${Thread.currentThread().name}")
                appendLine()
                appendLine("--- Stack Trace ---")
                appendLine(stackTrace.trimEnd())
                appendLine()
                appendLine("--- GameState JSON ---")
                appendLine(stateJson)
            }

            val target = crashFile(context)
            val tmp = File(context.applicationContext.filesDir, "$CRASH_FILE_NAME.tmp")
            tmp.writeText(report, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(report, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
