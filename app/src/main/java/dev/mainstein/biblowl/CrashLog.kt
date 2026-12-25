package dev.mainstein.biblowl

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import java.io.File
import kotlin.system.exitProcess

/**
 * Keeps the stack trace of the last crash in app-private storage and shows it on a plain screen that runs in its
 * own process, so the report can be read and copied even when the app fails while starting. Nothing leaves the
 * device unless the user copies it.
 */
object CrashLog {
    private const val NAME = "last_crash.txt"
    private const val MAX_CHARS = 16_000
    const val PROCESS_SUFFIX = ":crash"

    fun processName(): String =
        if (Build.VERSION.SDK_INT >= 28) Application.getProcessName()
        else runCatching { File("/proc/self/cmdline").readText().substringBefore('\u0000') }.getOrDefault("")

    fun isCrashProcess(): Boolean = processName().endsWith(PROCESS_SUFFIX)

    fun install(context: Context) {
        val app = context.applicationContext ?: context
        val file = File(app.filesDir, NAME)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val written = runCatching { file.writeText(format(app, thread, error)) }.isSuccess
            // Android drops screens started from the background: only take over while the app is in front.
            val front = runCatching {
                ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance ==
                    ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
            }.getOrDefault(false)
            val shown = written && front && runCatching {
                app.startActivity(Intent(app, CrashActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }.isSuccess
            if (shown) {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun read(context: Context): String? = runCatching {
        File(context.filesDir, NAME).takeIf { it.isFile }?.readText()?.take(MAX_CHARS)
    }.getOrNull()

    fun clear(context: Context) { runCatching { File(context.filesDir, NAME).delete() } }

    /** The report holds the app and Android versions, the device model and the stack trace: no book titles or paths. */
    internal fun format(context: Context, thread: Thread, error: Throwable): String {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        return buildString {
            append("Biblowl ").append(version).append(" · Android ").append(Build.VERSION.RELEASE)
            append(" (API ").append(Build.VERSION.SDK_INT).append(") · ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
            append("Thread: ").append(thread.name).append("\n\n")
            append(scrub(error.stackTraceToString(), context))
        }.take(MAX_CHARS)
    }

    /** Exception messages can quote file paths, which name the user's books; keep only the file's type. */
    @android.annotation.SuppressLint("SdCardPath")
    internal fun scrub(trace: String, context: Context): String {
        val roots = listOfNotNull(context.filesDir?.parent, context.cacheDir?.parent, "/storage/", "/sdcard/", "content://").distinct()
        var out = trace
        for (root in roots) {
            // Names may hold spaces: a path ends where the message goes on (" (", ": "), at a quote or at the line's end.
            out = Regex(Regex.escape(root) + """[^\n'"]*?(?=\s\(|:\s|['"\n]|$)""", RegexOption.MULTILINE).replace(out) { m ->
                val ext = m.value.substringAfterLast('/', "").substringAfterLast('.', "").take(5)
                "<file${if (ext.isNotEmpty() && ext.all { it.isLetterOrDigit() }) ".$ext" else ""}>"
            }
        }
        return out
    }
}
