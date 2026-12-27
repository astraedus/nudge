package com.astraedus.nudge.ui.trust

import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PRIVACY.md promises that a receipt photo is the only picture Nudge keeps, that no other app can
 * open it, and that it is not in the backup file. The compiler cannot see any of that.
 */
class ReceiptPrivacyContractTest {

    private val code = SourceScan.kotlinSources().associate { file ->
        file.name to file.readText()
            .replace(Regex("""/\*[\s\S]*?\*/"""), "")
            .lines().joinToString("\n") { it.substringBefore("//") }
    }

    @Test
    fun `only TakePhoto can take a picture`() {
        val users = code.filterValues { text -> listOf("ImageCapture", "VideoCapture", "MediaStore").any { it in text } }
        assertEquals("the only file that may capture an image", setOf("TakePhoto.kt"), users.keys)
    }

    @Test
    fun `the shared FileProvider does not reach the photos`() {
        val paths = Regex("""<([a-z-]+-path|root-path)\b""")
            .findAll(SourceScan.mainFile("res/xml/file_paths.xml").readText()).map { it.groupValues[1] }.toSet()
        assertEquals("photos live in filesDir, so only the cache may be shared", setOf("cache-path"), paths)
        assertTrue("TrustPhotos must keep photos in filesDir", "filesDir" in code.getValue("TrustPhotos.kt"))
    }

    @Test
    fun `the backup format knows nothing of sessions`() {
        val export = SourceScan.kotlinSources().filter { "/data/export/" in it.path }
        assertTrue("found the export package", export.isNotEmpty())
        export.forEach { file ->
            val text = code.getValue(file.name)
            assertTrue("${file.name} must not carry receipts", listOf("Trust", "receiptPhotos").none { it in text })
        }
    }
}
