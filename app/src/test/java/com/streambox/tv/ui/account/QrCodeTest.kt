package com.streambox.tv.ui.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeTest {
    @Test
    fun encodesCompanionPairingUrlAndExportsMatrix() {
        val url = "https://streambox-companion.example.com/pair?device=livingroom&code=K7M9P2"
        val matrix = QrCode.encode(url)
        assertEquals(33, matrix.size)
        // Top-left finder corners and dark module.
        assertTrue(matrix.get(0, 0))
        assertTrue(matrix.get(6, 0))
        assertTrue(matrix.get(0, 6))
        assertTrue(matrix.get(3, 3))
        assertTrue(matrix.get(8, matrix.size - 8))
    }

    @Test
    fun encodesShortAndMaxCapacityPayloads() {
        assertEquals(21, QrCode.encode("hello").size)
        assertEquals(41, QrCode.encode("a".repeat(134)).size)
    }
}
