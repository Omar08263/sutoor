package app.sutoor.admin

import android.content.Context
import android.util.Log
import java.io.File

/** Records unexpected fatal errors in Sutoor Panel without interfering with normal crash handlers. */
object AdminCrashGuard {
    private const val TAG = "SutoorAdminCrash"

    fun install(ctx: Context) {
        val appCtx = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val f = File(appCtx.filesDir, "admin_last_crash.txt")
                f.writeText("${System.currentTimeMillis()} | ${thread.name} | ${Log.getStackTraceString(throwable)}")
            }
            prev?.uncaughtException(thread, throwable)
        }
    }
}
