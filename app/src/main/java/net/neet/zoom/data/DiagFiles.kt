package net.neet.zoom.data

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.nio.charset.Charset
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import net.neet.zoom.BuildConfig
import net.neet.zoom.core.common.Diag

/**
 * 诊断日志落盘和分享。
 *
 * 写两份同样的内容：
 * - 应用专属外部目录，电脑 `adb pull` 就能拿，连上手机后不用先在 App 里导出
 * - 内部 files/diag，外部目录不可用时的兜底
 *
 * 每行同时打到 logcat，tag 是 [LOGCAT_TAG]。
 */
object DiagFiles {
    const val LOGCAT_TAG = "zoom.diag"

    private const val MAX_BYTES = 256 * 1024L
    private val utf8: Charset = Charsets.UTF_8
    private val lock = Any()

    private var internal: File? = null
    private var external: File? = null

    fun install(context: Context) {
        val app = context.applicationContext
        internal = File(app.filesDir, "diag").also { it.mkdirs() }
        external = app.getExternalFilesDir("diag")?.also { it.mkdirs() }
        Diag.install(::append)
        Diag.i(
            "app",
            "start v${BuildConfig.VERSION_NAME} sdk=${Build.VERSION.SDK_INT} " +
                "android=${Build.VERSION.RELEASE} device=${Build.MANUFACTURER}/${Build.MODEL} " +
                "build=${Build.ID} ext=${if (external != null) "yes" else "no"}",
        )
    }

    fun hint(): String {
        val bytes = synchronized(lock) { bytesLocked() }
        val n = Diag.lines()
        return if (n == 0 && bytes == 0L) "还没有记录"
        else "最近 ${n} 条 · ${sizeText(bytes)} · 不含 PIN / token"
    }

    fun clear() {
        Diag.clear()
        synchronized(lock) {
            wipe(internal)
            wipe(external)
        }
        Diag.i("app", "log cleared")
    }

    fun share(context: Context): String {
        val exported = synchronized(lock) { exportLocked(context) }
            ?: return "还没有可导出的记录"
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", exported)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "zoom 诊断日志")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            context.startActivity(Intent.createChooser(send, "导出诊断日志"))
            "已打开系统分享"
        } catch (t: Throwable) {
            Diag.w("app", "share failed ${t.message}")
            "没有可分享的应用"
        }
    }

    private fun append(line: String) {
        Log.i(LOGCAT_TAG, line)
        synchronized(lock) {
            writeLine(internal, line)
            writeLine(external, line)
        }
    }

    private fun writeLine(dir: File?, line: String) {
        if (dir == null) return
        dir.mkdirs()
        val cur = File(dir, "zoom.log")
        cur.appendText(line + "\n", utf8)
        if (cur.length() > MAX_BYTES) {
            val old = File(dir, "zoom.log.1")
            old.delete()
            cur.renameTo(old)
        }
    }

    private fun wipe(dir: File?) {
        if (dir == null) return
        File(dir, "zoom.log").delete()
        File(dir, "zoom.log.1").delete()
    }

    private fun bytesLocked(): Long {
        var n = 0L
        listOfNotNull(internal, external).forEach { d ->
            n += File(d, "zoom.log").length()
            n += File(d, "zoom.log.1").length()
        }
        return n
    }

    private fun exportLocked(context: Context): File? {
        val src = external ?: internal ?: return null
        val older = File(src, "zoom.log.1")
        val cur = File(src, "zoom.log")
        if (!older.exists() && !cur.exists()) return null
        val outDir = File(context.cacheDir, "diag").also { it.mkdirs() }
        val out = File(outDir, "zoom-diag-" + STAMP.format(LocalDateTime.now()) + ".txt")
        out.writeText(header() + "\n", utf8)
        if (older.exists()) out.appendText(older.readText(utf8))
        if (cur.exists()) out.appendText(cur.readText(utf8))
        return out.takeIf { it.length() > 0L }
    }

    private fun header(): String = buildString {
        appendLine("zoom diag")
        appendLine("version=${BuildConfig.VERSION_NAME}")
        appendLine("sdk=${Build.VERSION.SDK_INT}")
        appendLine("exported=${STAMP.format(LocalDateTime.now())}")
    }

    private fun sizeText(bytes: Long): String = when {
        bytes < 1024 -> "${bytes} B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> "${"%.1f".format(bytes / 1024.0 / 1024.0)} MB"
    }

    private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")
}
