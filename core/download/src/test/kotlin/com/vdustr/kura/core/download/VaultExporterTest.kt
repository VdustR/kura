package com.vdustr.kura.core.download

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class VaultExporterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `writeZip streams all files with sequential entries`() {
        val f1 = tempFolder.newFile("a.jpg").apply { writeBytes(byteArrayOf(10, 20)) }
        val f2 = tempFolder.newFile("b.png").apply { writeBytes(byteArrayOf(30, 40, 50)) }

        val out = ByteArrayOutputStream()
        VaultExporter.writeZip(out, listOf(f1, f2))

        val entries = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries.add(entry.name)
                entry = zip.nextEntry
            }
        }
        assertEquals(listOf("001_a.jpg", "002_b.png"), entries)
    }
}
