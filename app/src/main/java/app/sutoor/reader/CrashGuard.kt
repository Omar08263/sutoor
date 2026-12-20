package app.sutoor.reader

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local-only crash recorder (v1.1.1). Never sends data anywhere; writes the last uncaught or startup
 * error to `filesDir/last_crash.txt` so device-specific issues can be diagnosed cleanly.
 */
object CrashGuard {
    private const val FILE_NAME = "last_crash.txt"
    @Volatile private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appCtx = context.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            record(appCtx, "uncaught:${thread.name}", throwable)
            prev?.uncaughtException(thread, throwable)
        }
    }

    fun record(context: Context, stage: String, error: Throwable) {
        runCatching {
            val sw = StringWriter()
            error.printStackTrace(PrintWriter(sw))
            val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            val report = buildString {
                appendLine("Sutoor ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · $ts")
                appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine("Stage: $stage")
                appendLine("---")
                append(sw.toString().take(8_000))
            }
            File(context.filesDir, FILE_NAME).writeText(report)
        }
    }

    fun lastReport(context: Context): String? = runCatching {
        val f = File(context.filesDir, FILE_NAME)
        if (f.exists() && f.length() > 0) f.readText() else null
    }.getOrNull()

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE_NAME).delete() }
    }
}
