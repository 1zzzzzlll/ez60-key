package net.neet.zoom.wear

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WearDiagFilesTest {

    @Test
    fun `写满上限后把当前文件轮换成旧文件`() {
        val dir = Files.createTempDirectory("wear-diag").toFile()
        try {
            WearDiagFiles.appendLine(dir, "first", maxBytes = 1_000)
            val cur = File(dir, WearDiagFiles.FILE_NAME)
            assertEquals("first\n", cur.readText())
            assertFalse(File(dir, WearDiagFiles.OLD_FILE_NAME).exists())

            // 超过上限的这一次先写进当前文件，再整体改名为 .1，所以旧文件里两行都在。
            WearDiagFiles.appendLine(dir, "x".repeat(2_000), maxBytes = 1_000)

            val old = File(dir, WearDiagFiles.OLD_FILE_NAME)
            assertTrue(old.exists())
            assertTrue(old.readText().startsWith("first\n"))
            assertFalse(cur.exists())

            WearDiagFiles.appendLine(dir, "next", maxBytes = 1_000)
            assertEquals("next\n", cur.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `目录不存在时自动创建`() {
        val root = Files.createTempDirectory("wear-diag").toFile()
        val dir = File(root, "diag")
        try {
            WearDiagFiles.appendLine(dir, "line", maxBytes = 1_000)
            assertEquals("line\n", File(dir, WearDiagFiles.FILE_NAME).readText())
        } finally {
            root.deleteRecursively()
        }
    }
}
