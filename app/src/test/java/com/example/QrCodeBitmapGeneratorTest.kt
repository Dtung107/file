package com.example

import com.example.filemanager.quickshare.QrCodeBitmapGenerator
import com.example.filemanager.quickshare.QuickShareEngine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeBitmapGeneratorTest {

    @Test
    fun encode_generatesValidSquareMatrixWithFinderAndTimingPatterns() {
        val payload = "http://192.168.1.42:8765/?pin=482910"
        val matrix = QrCodeBitmapGenerator.encode(payload)

        // Valid QR size: 21 + 4*(v-1), >= 21
        assertTrue(matrix.size >= 21)
        assertEquals(0, (matrix.size - 21) % 4)
        assertEquals(matrix.size * matrix.size, matrix.modules.size)

        // Top-left finder pattern 7x7 outer ring is dark, inner 3x3 center is dark
        assertTrue(matrix.get(0, 0))
        assertTrue(matrix.get(6, 0))
        assertTrue(matrix.get(0, 6))
        assertTrue(matrix.get(3, 3))
        assertFalse(matrix.get(1, 1))
        assertFalse(matrix.get(5, 5))

        // Top-right & bottom-left finder corners are dark
        assertTrue(matrix.get(matrix.size - 1, 0))
        assertTrue(matrix.get(matrix.size - 7, 6))
        assertTrue(matrix.get(0, matrix.size - 1))
        assertTrue(matrix.get(6, matrix.size - 7))

        // Dark module always at (8, size - 8)
        assertTrue(matrix.get(8, matrix.size - 8))

        // Deterministic output
        val repeat = QrCodeBitmapGenerator.encode(payload)
        assertArrayEquals(matrix.modules, repeat.modules)
    }

    @Test
    fun encode_scalesUpForLongerPairingPayloads() {
        val shortQr = QrCodeBitmapGenerator.encode("http://10.0.2.15:8765/?pin=111111")
        val longQr = QrCodeBitmapGenerator.encode(
            "http://192.168.100.254:8765/?pin=998877&device=FileManagerPro-Android&proto=webrtc-mdns"
        )
        assertTrue(longQr.size >= shortQr.size)
    }

    @Test
    fun sanitizeUploadedFileName_stripsTraversalAndUnsafeChars() {
        assertEquals("report_final.pdf", QuickShareEngine.sanitizeUploadedFileName("../../folder/report_final.pdf"))
        assertEquals("photo.jpg", QuickShareEngine.sanitizeUploadedFileName("C:\\Users\\Alice\\photo.jpg"))
        assertFalse(QuickShareEngine.sanitizeUploadedFileName("..\\..\\evil<script>.sh").contains(".."))
    }
}
