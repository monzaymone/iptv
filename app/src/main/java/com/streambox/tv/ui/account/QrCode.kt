package com.streambox.tv.ui.account

import kotlin.math.abs

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code matrix encoder.
 * Supports Byte mode (0100), Error Correction Level L (01), Versions 1..6 (up to 134 UTF-8 bytes).
 */
class QrMatrix(
    val size: Int,
    private val modules: Array<BooleanArray>,
) {
    fun get(x: Int, y: Int): Boolean = modules[y][x]
}

object QrCode {
    private data class VersionSpec(
        val version: Int,
        val totalCodewords: Int,
        val eccPerBlock: Int,
        val numBlocks: Int,
    ) {
        val size: Int get() = 17 + version * 4
        val dataCodewords: Int get() = totalCodewords - eccPerBlock * numBlocks
        val maxPayloadBytes: Int get() = dataCodewords - 2
    }

    // ECC Level L parameters (ISO/IEC 18004 Table 9).
    private val versions = listOf(
        VersionSpec(1, 26, 7, 1),
        VersionSpec(2, 44, 10, 1),
        VersionSpec(3, 70, 15, 1),
        VersionSpec(4, 100, 20, 1),
        VersionSpec(5, 134, 26, 1),
        VersionSpec(6, 172, 18, 2),
    )

    fun encode(text: String): QrMatrix {
        val payload = text.toByteArray(Charsets.UTF_8)
        val spec = versions.firstOrNull { payload.size <= it.maxPayloadBytes }
            ?: throw IllegalArgumentException("QR payload too long (${payload.size} bytes; max 134)")

        val dataBytes = buildDataCodewords(payload, spec.dataCodewords)
        val allCodewords = addEccAndInterleave(dataBytes, spec)

        val size = spec.size
        val baseModules = Array(size) { BooleanArray(size) }
        val isFunction = Array(size) { BooleanArray(size) }

        drawFunctionPatterns(spec, baseModules, isFunction)
        drawCodewords(allCodewords, size, baseModules, isFunction)

        var bestMask = 0
        var bestPenalty = Int.MAX_VALUE
        var bestModules = baseModules
        for (mask in 0..7) {
            val candidate = Array(size) { y -> baseModules[y].clone() }
            applyMask(mask, size, candidate, isFunction)
            drawFormatBits(mask, size, candidate, isFunction)
            val penalty = penaltyScore(candidate, size)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMask = mask
                bestModules = candidate
            }
        }
        return QrMatrix(size, bestModules)
    }

    private fun buildDataCodewords(payload: ByteArray, capacity: Int): IntArray {
        val bits = ArrayList<Int>(capacity * 8)
        fun appendBits(value: Int, length: Int) {
            for (i in length - 1 downTo 0) {
                bits += (value ushr i) and 1
            }
        }

        // Byte mode indicator (0100) and 8-bit character count (V1..V9).
        appendBits(0b0100, 4)
        appendBits(payload.size, 8)
        for (b in payload) {
            appendBits(b.toInt() and 0xFF, 8)
        }

        val maxBits = capacity * 8
        val terminator = minOf(4, maxBits - bits.size)
        repeat(terminator) { bits += 0 }
        while (bits.size % 8 != 0) bits += 0

        val out = IntArray(capacity)
        var byteIdx = 0
        var bitIdx = 0
        while (bitIdx < bits.size) {
            var v = 0
            repeat(8) { v = (v shl 1) or bits[bitIdx++] }
            out[byteIdx++] = v
        }
        var pad = 0xEC
        while (byteIdx < capacity) {
            out[byteIdx++] = pad
            pad = if (pad == 0xEC) 0x11 else 0xEC
        }
        return out
    }

    private fun addEccAndInterleave(data: IntArray, spec: VersionSpec): IntArray {
        val blockDataLen = spec.dataCodewords / spec.numBlocks
        val divisor = rsComputeDivisor(spec.eccPerBlock)
        val dataBlocks = Array(spec.numBlocks) { b ->
            val start = b * blockDataLen
            data.copyOfRange(start, start + blockDataLen)
        }
        val eccBlocks = Array(spec.numBlocks) { b ->
            rsComputeRemainder(dataBlocks[b], divisor)
        }

        val result = IntArray(spec.totalCodewords)
        var pos = 0
        for (i in 0 until blockDataLen) {
            for (b in 0 until spec.numBlocks) {
                result[pos++] = dataBlocks[b][i]
            }
        }
        for (i in 0 until spec.eccPerBlock) {
            for (b in 0 until spec.numBlocks) {
                result[pos++] = eccBlocks[b][i]
            }
        }
        return result
    }

    // GF(256) multiplication with primitive polynomial 0x11D.
    private fun gfMul(a: Int, b: Int): Int {
        var x = a
        var y = b
        var res = 0
        repeat(8) {
            if ((y and 1) != 0) res = res xor x
            val hi = x and 0x80
            x = (x shl 1) and 0xFF
            if (hi != 0) x = x xor 0x1D
            y = y ushr 1
        }
        return res
    }

    private fun rsComputeDivisor(degree: Int): IntArray {
        val result = IntArray(degree)
        result[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in 0 until degree) {
                result[j] = gfMul(result[j], root)
                if (j + 1 < degree) {
                    result[j] = result[j] xor result[j + 1]
                }
            }
            root = gfMul(root, 0x02)
        }
        return result
    }

    private fun rsComputeRemainder(data: IntArray, divisor: IntArray): IntArray {
        val result = IntArray(divisor.size)
        for (b in data) {
            val factor = b xor result[0]
            System.arraycopy(result, 1, result, 0, result.size - 1)
            result[result.size - 1] = 0
            for (i in divisor.indices) {
                result[i] = result[i] xor gfMul(divisor[i], factor)
            }
        }
        return result
    }

    private fun setFunc(x: Int, y: Int, dark: Boolean, modules: Array<BooleanArray>, isFunction: Array<BooleanArray>) {
        modules[y][x] = dark
        isFunction[y][x] = true
    }

    private fun drawFunctionPatterns(spec: VersionSpec, modules: Array<BooleanArray>, isFunction: Array<BooleanArray>) {
        val size = spec.size

        // Timing patterns.
        for (i in 0 until size) {
            val dark = (i % 2) == 0
            setFunc(6, i, dark, modules, isFunction)
            setFunc(i, 6, dark, modules, isFunction)
        }

        // Three 7x7 finder patterns with 1-module white separator.
        drawFinder(3, 3, size, modules, isFunction)
        drawFinder(size - 4, 3, size, modules, isFunction)
        drawFinder(3, size - 4, size, modules, isFunction)

        // Single 5x5 alignment pattern for versions 2..6.
        if (spec.version >= 2) {
            val cx = size - 7
            val cy = size - 7
            for (dy in -2..2) {
                for (dx in -2..2) {
                    val dist = maxOf(abs(dx), abs(dy))
                    setFunc(cx + dx, cy + dy, dist != 1, modules, isFunction)
                }
            }
        }

        // Reserve format info modules (overwritten after masking).
        drawFormatBits(0, size, modules, isFunction)

        // Always-dark module.
        setFunc(8, size - 8, true, modules, isFunction)
    }

    private fun drawFinder(cx: Int, cy: Int, size: Int, modules: Array<BooleanArray>, isFunction: Array<BooleanArray>) {
        for (dy in -4..4) {
            for (dx in -4..4) {
                val x = cx + dx
                val y = cy + dy
                if (x in 0 until size && y in 0 until size) {
                    val dist = maxOf(abs(dx), abs(dy))
                    setFunc(x, y, dist != 2 && dist != 4, modules, isFunction)
                }
            }
        }
    }

    private fun drawFormatBits(mask: Int, size: Int, modules: Array<BooleanArray>, isFunction: Array<BooleanArray>) {
        // ECC Level L = 0b01.
        val data = (0b01 shl 3) or mask
        var rem = data
        repeat(10) {
            rem = (rem shl 1) xor (((rem ushr 9) and 1) * 0x537)
        }
        val bits = ((data shl 10) or rem) xor 0x5412

        fun bit(i: Int): Boolean = ((bits ushr i) and 1) != 0

        // Copy 1 around top-left finder.
        for (i in 0..5) setFunc(8, i, bit(i), modules, isFunction)
        setFunc(8, 7, bit(6), modules, isFunction)
        setFunc(8, 8, bit(7), modules, isFunction)
        setFunc(7, 8, bit(8), modules, isFunction)
        for (i in 9..14) setFunc(14 - i, 8, bit(i), modules, isFunction)

        // Copy 2 along top-right and bottom-left finders.
        for (i in 0..7) setFunc(size - 1 - i, 8, bit(i), modules, isFunction)
        for (i in 8..14) setFunc(8, size - 15 + i, bit(i), modules, isFunction)
        setFunc(8, size - 8, true, modules, isFunction)
    }

    private fun drawCodewords(data: IntArray, size: Int, modules: Array<BooleanArray>, isFunction: Array<BooleanArray>) {
        val totalBits = data.size * 8
        var i = 0
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (vert in 0 until size) {
                for (j in 0..1) {
                    val x = right - j
                    val upward = ((right + 1) and 2) == 0
                    val y = if (upward) size - 1 - vert else vert
                    if (!isFunction[y][x] && i < totalBits) {
                        val dark = ((data[i ushr 3] ushr (7 - (i and 7))) and 1) != 0
                        modules[y][x] = dark
                        i++
                    }
                }
            }
            right -= 2
        }
    }

    private fun applyMask(mask: Int, size: Int, modules: Array<BooleanArray>, isFunction: Array<BooleanArray>) {
        for (y in 0 until size) {
            for (x in 0 until size) {
                if (isFunction[y][x]) continue
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> (x * y) % 2 + (x * y) % 3 == 0
                    6 -> ((x * y) % 2 + (x * y) % 3) % 2 == 0
                    7 -> ((x + y) % 2 + (x * y) % 3) % 2 == 0
                    else -> false
                }
                if (invert) modules[y][x] = !modules[y][x]
            }
        }
    }

    private fun penaltyScore(m: Array<BooleanArray>, size: Int): Int {
        var score = 0

        // Rule 1: 5+ consecutive same-color modules in rows and columns.
        for (y in 0 until size) {
            var runColor = m[y][0]
            var runLen = 1
            for (x in 1 until size) {
                if (m[y][x] == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runColor = m[y][x]
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        for (x in 0 until size) {
            var runColor = m[0][x]
            var runLen = 1
            for (y in 1 until size) {
                if (m[y][x] == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runColor = m[y][x]
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }

        // Rule 2: 2x2 blocks of same color.
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = m[y][x]
                if (c == m[y][x + 1] && c == m[y + 1][x] && c == m[y + 1][x + 1]) {
                    score += 3
                }
            }
        }

        // Rule 3: finder-like 1:1:3:1:1 patterns with 4-module white margin.
        fun isFinderLike(get: (Int) -> Boolean, start: Int): Boolean {
            val a = get(start) && !get(start + 1) && get(start + 2) && get(start + 3) && get(start + 4) &&
                !get(start + 5) && get(start + 6)
            if (!a) return false
            val leftWhite = start >= 4 && (1..4).all { !get(start - it) }
            val rightWhite = start + 10 < size && (7..10).all { !get(start + it) }
            return leftWhite || rightWhite
        }
        for (y in 0 until size) {
            for (x in 0..size - 7) {
                if (isFinderLike({ m[y][it] }, x)) score += 40
            }
        }
        for (x in 0 until size) {
            for (y in 0..size - 7) {
                if (isFinderLike({ m[it][x] }, y)) score += 40
            }
        }

        // Rule 4: balance of dark modules vs 50%.
        var dark = 0
        for (y in 0 until size) for (x in 0 until size) if (m[y][x]) dark++
        val total = size * size
        val k = abs(dark * 20 - total * 10) / total
        score += k * 10
        return score
    }
}
