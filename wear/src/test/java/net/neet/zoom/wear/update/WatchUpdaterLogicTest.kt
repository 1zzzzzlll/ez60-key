package net.neet.zoom.wear.update

import android.content.pm.PackageInstaller
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WatchUpdaterLogicTest {
    private val mirrors = listOf("", "https://ghfast.top/", "https://gh-proxy.com/")

    @Test
    fun `拿得到摘要时先直连 再依次试镜像`() {
        val urls = candidateUrls("https://github.com/x.apk", mirrors, allowMirrors = true)

        assertEquals(
            listOf(
                "https://github.com/x.apk",
                "https://ghfast.top/https://github.com/x.apk",
                "https://gh-proxy.com/https://github.com/x.apk",
            ),
            urls,
        )
    }

    @Test
    fun `拿不到摘要时只直连 不用镜像`() {
        assertEquals(
            listOf("https://github.com/x.apk"),
            candidateUrls("https://github.com/x.apk", mirrors, allowMirrors = false),
        )
    }

    @Test
    fun `安装失败的原因按系统给出的状态说明`() {
        assertEquals("未获得安装应用权限", installFailureMessage(PackageInstaller.STATUS_FAILURE_BLOCKED))
        assertEquals("安装包与已安装的应用不一致", installFailureMessage(PackageInstaller.STATUS_FAILURE_CONFLICT))
        assertEquals("安装包无效", installFailureMessage(PackageInstaller.STATUS_FAILURE_INVALID))
        assertEquals("存储空间不足", installFailureMessage(PackageInstaller.STATUS_FAILURE_STORAGE))
        assertEquals("安装失败", installFailureMessage(PackageInstaller.STATUS_FAILURE))
    }

    @Test
    fun `系统要求用户确认时 在前台就现在弹出 不在前台就留着以后再弹`() {
        assertEquals(ConfirmStep.Show("intent"), confirmStep(foreground = true, pending = "intent"))
        assertEquals(ConfirmStep.Wait, confirmStep(foreground = false, pending = "intent"))
        assertEquals(ConfirmStep.Fail, confirmStep(foreground = true, pending = null))
        assertEquals(ConfirmStep.Fail, confirmStep(foreground = false, pending = null))
    }

    @Test
    fun `安装结束时按系统给出的状态决定提示 安装包只在失败时删除`() {
        assertEquals(InstallEnd.Success, installEnd(PackageInstaller.STATUS_SUCCESS))
        assertEquals(InstallEnd.Cancelled, installEnd(PackageInstaller.STATUS_FAILURE_ABORTED))
        assertEquals(InstallEnd.Failed("未获得安装应用权限"), installEnd(PackageInstaller.STATUS_FAILURE_BLOCKED))
        assertEquals(InstallEnd.Failed("安装包与已安装的应用不一致"), installEnd(PackageInstaller.STATUS_FAILURE_CONFLICT))
        assertEquals(InstallEnd.Failed("安装包无效"), installEnd(PackageInstaller.STATUS_FAILURE_INVALID))
        assertEquals(InstallEnd.Failed("存储空间不足"), installEnd(PackageInstaller.STATUS_FAILURE_STORAGE))
        assertEquals(InstallEnd.Failed("安装失败"), installEnd(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE))
        assertEquals(InstallEnd.Failed("安装失败"), installEnd(PackageInstaller.STATUS_FAILURE_TIMEOUT))
        assertEquals(InstallEnd.Failed("安装失败"), installEnd(PackageInstaller.STATUS_FAILURE))

        assertTrue(InstallEnd.Success.keepsApk)
        assertTrue(InstallEnd.Cancelled.keepsApk)
        assertFalse(InstallEnd.Failed("安装失败").keepsApk)

        // 成功时不发事件：进程随后会被系统结束。
        assertNull(InstallEnd.Success.event)
        assertEquals(InstallEvent.Cancelled, InstallEnd.Cancelled.event)
        assertEquals(InstallEvent.Failed("安装包无效"), installEnd(PackageInstaller.STATUS_FAILURE_INVALID).event)
    }

    @Test
    fun `下载的内容与 SHA-256 摘要一致`() {
        val out = ByteArrayOutputStream()

        val result = copyWithDigest(ByteArrayInputStream("abc".toByteArray()), out, totalBytes = 3L, onProgress = {})

        assertContentEquals("abc".toByteArray(), out.toByteArray())
        assertEquals(3L, result.bytes)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", result.sha256)
    }

    @Test
    fun `进度按已下载的比例上报 下载完成后到 100`() {
        val data = ByteArray(1_000) { (it % 251).toByte() }
        val progress = mutableListOf<Int>()

        val result = copyWithDigest(slowStream(data), ByteArrayOutputStream(), totalBytes = 1_000L, onProgress = progress::add)

        assertEquals(1_000L, result.bytes)
        assertEquals(sha256Of(data), result.sha256)
        assertEquals(0, progress.first())
        assertTrue(progress[1] in 1..9, "second ${progress[1]}")
        assertEquals(100, progress.last())
        assertEquals(progress, progress.sorted())
        assertTrue(progress.size <= 101)
    }

    @Test
    fun `不知道总大小时进度从 0 开始 结束时到 100`() {
        val progress = mutableListOf<Int>()

        copyWithDigest(ByteArrayInputStream(ByteArray(64)), ByteArrayOutputStream(), totalBytes = 0L, onProgress = progress::add)

        assertEquals(listOf(0, 100), progress)
    }

    @Test
    fun `下载途中被取消就立即停下`() {
        var checks = 0
        val cancelLater = { if (++checks == 3) throw CancellationException("cancelled") }

        assertFailsWith<CancellationException> {
            copyWithDigest(
                slowStream(ByteArray(1_000)),
                ByteArrayOutputStream(),
                totalBytes = 1_000L,
                onProgress = {},
                checkActive = cancelLater,
            )
        }
    }

    @Test
    fun `进度不会超出 0 到 100`() {
        assertEquals(0, progressPercent(0L, 1_000L))
        assertEquals(45, progressPercent(450L, 1_000L))
        assertEquals(100, progressPercent(1_000L, 1_000L))
        assertEquals(100, progressPercent(1_200L, 1_000L))
        assertEquals(0, progressPercent(500L, 0L))
    }

    private fun sha256Of(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    // 每次最多读 10 个字节，这样一次下载会分成很多段。
    private fun slowStream(data: ByteArray): InputStream = object : InputStream() {
        private var pos = 0

        override fun read(): Int = if (pos < data.size) data[pos++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos >= data.size) return -1
            val count = minOf(len, 10, data.size - pos)
            System.arraycopy(data, pos, b, off, count)
            pos += count
            return count
        }
    }
}
