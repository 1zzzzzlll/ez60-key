package net.neet.zoom.wear

import android.content.Context
import java.io.File
import java.nio.charset.Charset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import net.neet.zoom.core.common.Diag

/**
 * 手表端诊断日志落盘。
 *
 * 以前手表只把日志送进 logcat，正式包里连蓝牙相关的行也不落盘。人在车边试蓝牙时
 * 电脑不在旁边，回来以后 logcat 早被刷掉，蓝牙走到哪一步断的一点记录都没有，
 * 只能靠猜。现在与手机端一样写一份文本文件到应用专属外部目录：adb 连上就能拉，
 * 不用先在手表界面上导出。内容与手机端相同，不含 PIN / token / 钥匙材料。
 */
internal object WearDiagFiles {
    const val LOGCAT_TAG = "zoom"
    const val DIR_NAME = "diag"
    const val FILE_NAME = "zoom.log"
    const val OLD_FILE_NAME = "zoom.log.1"

    /** 单文件上限，写满后把当前文件改名为 .1，与手机端一致。 */
    const val MAX_BYTES = 256 * 1024L

    private val utf8: Charset = Charsets.UTF_8
    private val lock = Any()

    /**
     * 文件写在 IO 协程里：Diag 在任何线程上都会被调用，手表上同步落盘会卡界面。
     * 队列保证顺序；进程被杀时最多丢最后几行。
     */
    private val lines = Channel<String>(Channel.UNLIMITED)
    private var writerStarted = false

    /** 返回是否成功把外部目录挂上；拿不到目录时只有 logcat，不保留文件。 */
    fun install(context: Context): Boolean {
        val dir = context.applicationContext.getExternalFilesDir(DIR_NAME) ?: return false
        synchronized(lock) {
            if (writerStarted) return true
            writerStarted = true
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (line in lines) {
                runCatching { appendLine(dir, line) }
            }
        }
        return true
    }

    fun submit(line: String) {
        lines.trySend(line)
    }

    /** 写一行；超过上限时把当前文件轮换成 .1。单测直接调它。 */
    internal fun appendLine(dir: File, line: String, maxBytes: Long = MAX_BYTES) {
        dir.mkdirs()
        val cur = File(dir, FILE_NAME)
        cur.appendText(line + "\n", utf8)
        if (cur.length() > maxBytes) {
            val old = File(dir, OLD_FILE_NAME)
            old.delete()
            cur.renameTo(old)
        }
    }
}
