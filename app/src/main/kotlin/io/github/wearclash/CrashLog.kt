package io.github.wearclash

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 记下闪退原因，下次打开应用时在首页显示，不用连 adb 抓日志。
 * java.txt：Kotlin/Java 层未捕获的异常；go.txt：mihomo 内核（Go 运行时）崩溃时由 Go 自己写入。
 */
object CrashLog {
    private const val MAX = 16 * 1024

    private fun dir(ctx: Context) = File(ctx.filesDir, "crash").apply { mkdirs() }
    fun javaFile(ctx: Context) = File(dir(ctx), "java.txt")
    fun goFile(ctx: Context) = File(dir(ctx), "go.txt")

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                javaFile(app).writeText("$time  线程 ${thread.name}\n${sw.toString().take(MAX)}")
            }
            previous?.uncaughtException(thread, e)
        }
    }

    /** 上次闪退的记录，没有就返回 null。 */
    fun read(ctx: Context): String? {
        val parts = listOf(javaFile(ctx), goFile(ctx))
            .filter { it.exists() && it.length() > 0 }
            .map { f -> f.readText().let { if (it.length > MAX) it.takeLast(MAX) else it } }
        return parts.takeIf { it.isNotEmpty() }?.joinToString("\n\n")
    }

    fun clear(ctx: Context) {
        javaFile(ctx).delete()
        // Go 那边一直开着这个文件追加写入，截断而不是删掉
        runCatching { goFile(ctx).writeText("") }
    }
}
