package com.example

import com.example.filemanager.binary.HexEditor
import com.example.filemanager.ui.viewers.parseByteArrayToHexGridRows
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HexEditorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parseByteArrayToHexGridRowsFormatsOffsetsHexAndAsciiColumn() {
        val sample = "Hello, Hex!\u0000\u0001\u00FFAB\n".toByteArray(Charsets.ISO_8859_1) // 17 bytes -> 2 rows
        val rows = parseByteArrayToHexGridRows(sample, baseOffset = 0x10L)

        assertEquals(2, rows.size)

        val firstRow = rows[0]
        assertEquals("00000010", firstRow.offsetHex)
        assertEquals(16, firstRow.bytes.size)
        assertEquals("48", firstRow.hexTokens[0])
        assertEquals("65", firstRow.hexTokens[1])
        assertEquals("00", firstRow.hexTokens[11])
        assertEquals("FF", firstRow.hexTokens[13])
        assertEquals('H', firstRow.asciiChars[0])
        assertEquals('·', firstRow.asciiChars[11])
        assertEquals('·', firstRow.asciiChars[13])
        assertEquals('B', firstRow.asciiChars[15])

        val secondRow = rows[1]
        assertEquals("00000020", secondRow.offsetHex)
        assertEquals(1, secondRow.bytes.size)
        assertEquals("0A", secondRow.hexTokens[0])
        assertEquals("  ", secondRow.hexTokens[1])
        assertEquals('·', secondRow.asciiChars[0])
        assertEquals(' ', secondRow.asciiChars[1])
    }

    @Test
    fun parseByteArrayToHexGridRowsAppliesPendingEditsToBothHexAndAscii() {
        val original = "ABC".toByteArray(Charsets.US_ASCII)
        val rows = parseByteArrayToHexGridRows(
            byteArray = original,
            baseOffset = 0L,
            pendingEdits = mapOf(1L to 0x5A.toByte()) // 'B' -> 'Z'
        )

        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals("41", row.hexTokens[0])
        assertEquals("5A", row.hexTokens[1])
        assertEquals("43", row.hexTokens[2])
        assertEquals('A', row.asciiChars[0])
        assertEquals('Z', row.asciiChars[1])
        assertEquals('C', row.asciiChars[2])
        assertEquals(setOf(1), row.modifiedColumns)
    }

    @Test
    fun parseHexByteValidatesInputsCorrectly() {
        assertEquals(0x4D.toByte(), HexEditor.parseHexByte("4D"))
        assertEquals(0x4D.toByte(), HexEditor.parseHexByte("0x4d"))
        assertEquals(0x0A.toByte(), HexEditor.parseHexByte("a"))
        assertEquals(0xFF.toByte(), HexEditor.parseHexByte("FF"))
        assertNull(HexEditor.parseHexByte(""))
        assertNull(HexEditor.parseHexByte("XYZ"))
        assertNull(HexEditor.parseHexByte("123"))
    }

    @Test
    fun readHexPageSaveModifiedBytesAndSearchWorkOnFile() = runBlocking {
        val file = tempFolder.newFile("sample.bin").apply {
            writeBytes(
                byteArrayOf(0x4D, 0x5A, 0x00, 0x01) +
                    "TEST_DATA".toByteArray(Charsets.US_ASCII) +
                    byteArrayOf(0x7F, 0x20, 0x41)
            )
        }

        val initialPage = HexEditor.readHexPage(file, pageIndex = 0).getOrThrow()
        assertEquals(1, initialPage.totalPages)
        assertEquals(16L, initialPage.totalFileSize)
        assertEquals("00000000", initialPage.rows.single().offsetFormatted)
        assertTrue(initialPage.rows.single().asciiString.startsWith("MZ··TEST_DATA"))

        // Edit offset 0 (0x4D -> 0x50 'P') and offset 1 (0x5A -> 0x4B 'K')
        val saved = HexEditor.saveModifiedBytes(
            file,
            mapOf(0L to 0x50.toByte(), 1L to 0x4B.toByte())
        )
        assertTrue(saved.isSuccess)
        assertEquals(2, saved.getOrThrow())

        val reloadedPage = HexEditor.readHexPage(file, pageIndex = 0).getOrThrow()
        assertTrue(reloadedPage.rows.single().hexString.startsWith("50 4B 00 01"))
        assertTrue(reloadedPage.rows.single().asciiString.startsWith("PK··TEST_DATA"))

        val hexMatches = HexEditor.searchPattern(file, "50 4B", isHexSearch = true).getOrThrow()
        assertEquals(listOf(0L), hexMatches)

        val asciiMatches = HexEditor.searchPattern(file, "DATA", isHexSearch = false).getOrThrow()
        assertEquals(listOf(9L), asciiMatches)

        val outOfBounds = HexEditor.saveModifiedBytes(file, mapOf(999L to 0x01.toByte()))
        assertFalse(outOfBounds.isSuccess)
    }
}
