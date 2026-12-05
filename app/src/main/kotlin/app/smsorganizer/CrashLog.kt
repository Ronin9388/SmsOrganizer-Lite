package app.smsorganizer

import android.content.Context
import java.io.File
import java.util.Date

/** Keeps the last crash (or caught failure) as plain text, so Settings → Diagnostics can show and copy it. Stays on the phone. */
object CrashLog {
    private fun file(ctx: Context) = File(ctx.filesDir, "last_crash.txt")

    fun write(ctx: Context, what: String, e: Throwable) {
        runCatching { file(ctx).writeText("${Date()}\n$what\n${e.stackTraceToString().take(6000)}") }
    }
    fun read(ctx: Context): String? = runCatching { file(ctx).takeIf { it.exists() }?.readText() }.getOrNull()
    fun clear(ctx: Context) { runCatching { file(ctx).delete() } }

    /** Records any uncaught exception, then lets Android handle it as usual. */
    fun install(ctx: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            write(ctx, "Crash on thread ${t.name}", e)
            previous?.uncaughtException(t, e)
        }
    }
}
