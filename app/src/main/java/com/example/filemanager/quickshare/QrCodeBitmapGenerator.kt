package com.example.filemanager.quickshare

import android.graphics.Bitmap
import android.graphics.Color
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code matrix & Bitmap generator (Byte mode, ECC Level M)
 * with zero external dependencies. Supports payloads up to ~220 UTF-8 bytes (Versions 1..10),
 * covering all LAN pairing URLs (e.g. "http://192.168.100.123:8765/?pin=123456").
 */
object QrCodeBitmapGenerator {

    data class QrMatrix(
        val size: Int,
        val modules: BooleanArray
    ) {
        fun get(x: Int, y: Int): Boolean = modules[y * size + x]
    }

    private data class VersionSpec(
        val version: Int,
        val totalCodewords: Int,
        val ecCodewordsPerBlock: Int,
        val numBlocksGroup1: Int,
        val dataCodewordsGroup1: Int,
        val numBlocksGroup2: Int,
        val dataCodewordsGroup2: Int,
        val alignmentCenters: IntArray
    ) {
        val totalDataCodewords: Int
            get() = numBlocksGroup1 * dataCodewordsGroup1 + numBlocksGroup2 * dataCodewordsGroup2
    }

    // ECC Level M specifications for QR Versions 1..10
    private val VERSION_SPECS_M = listOf(
        VersionSpec(1, 26, 10, 1, 16, 0, 0, intArrayOf()),
        VersionSpec(2, 44, 16, 1, 28, 0, 0, intArrayOf(6, 18)),
        VersionSpec(3, 70, 26, 1, 44, 0, 0, intArrayOf(6, 22)),
        VersionSpec(4, 100, 18, 2, 32, 0, 0, intArrayOf(6, 26)),
        VersionSpec(5, 134, 24, 2, 43, 0, 0, intArrayOf(6, 30)),
        VersionSpec(6, 172, 16, 4, 27, 0, 0, intArrayOf(6, 34)),
        VersionSpec(7, 196, 18, 4, 31, 0, 0, intArrayOf(6, 22, 38)),
        VersionSpec(8, 242, 22, 2, 38, 2, 39, intArrayOf(6, 24, 42)),
        VersionSpec(9, 292, 22, 3, 36, 2, 37, intArrayOf(6, 26, 46)),
        VersionSpec(10, 346, 26, 4, 43, 1, 44, intArrayOf(6, 28, 50))
    )

    // Precomputed GF(256) log / antilog tables with primitive polynomial 0x11D
    private val gfExp = IntArray(512)
    private val gfLog = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            gfExp[i] = x
            gfLog[x] = i
            x = x shl 1
            if (x and 0x100 != 0) {
                x = x xor 0x11D
            }
        }
        for (i in 255 until 512) {
            gfExp[i] = gfExp[i - 255]
        }
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return gfExp[gfLog[a] + gfLog[b]]
    }

    private fun buildGeneratorPolynomial(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val factor = intArrayOf(1, gfExp[i])
            val next = IntArray(poly.size + 1)
            for (p in poly.indices) {
                for (q in factor.indices) {
                    next[p + q] = next[p + q] xor gfMul(poly[p], factor[q])
                }
            }
            poly = next
        }
        return poly
    }

    private fun computeEcc(data: IntArray, ecLen: Int): IntArray {
        val gen = buildGeneratorPolynomial(ecLen)
        val buffer = IntArray(data.size + ecLen)
        System.arraycopy(data, 0, buffer, 0, data.size)
        for (i in data.indices) {
            val coef = buffer[i]
            if (coef != 0) {
                for (j in gen.indices) {
                    buffer[i + j] = buffer[i + j] xor gfMul(gen[j], coef)
                }
            }
        }
        return buffer.copyOfRange(data.size, buffer.size)
    }

    fun encode(text: String): QrMatrix {
        val payload = text.toByteArray(StandardCharsets.UTF_8)
        val spec = VERSION_SPECS_M.firstOrNull { candidate ->
            val charCountBits = if (candidate.version <= 9) 8 else 16
            val neededBits = 4 + charCountBits + payload.size * 8
            neededBits <= candidate.totalDataCodewords * 8
        } ?: throw IllegalArgumentException("Payload quá dài cho QR Code (${payload.size} bytes)")

        val bits = ArrayList<Int>(spec.totalDataCodewords * 8)
        fun appendBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                bits.add((value ushr i) and 1)
            }
        }

        // Byte mode indicator (0100) + character count + payload bytes
        appendBits(0b0100, 4)
        val charCountBits = if (spec.version <= 9) 8 else 16
        appendBits(payload.size, charCountBits)
        for (b in payload) {
            appendBits(b.toInt() and 0xFF, 8)
        }

        val capacityBits = spec.totalDataCodewords * 8
        val terminatorLen = minOf(4, capacityBits - bits.size)
        repeat(terminatorLen) { bits.add(0) }
        while (bits.size % 8 != 0) {
            bits.add(0)
        }
        val padBytes = intArrayOf(0xEC, 0x11)
        var padIdx = 0
        while (bits.size < capacityBits) {
            appendBits(padBytes[padIdx and 1], 8)
            padIdx++
        }

        val dataCodewords = IntArray(spec.totalDataCodewords) { i ->
            var v = 0
            for (bit in 0 until 8) {
                v = (v shl 1) or bits[i * 8 + bit]
            }
            v
        }

        // Split into RS blocks & compute ECC
        val dataBlocks = mutableListOf<IntArray>()
        val ecBlocks = mutableListOf<IntArray>()
        var offset = 0
        repeat(spec.numBlocksGroup1) {
            val block = dataCodewords.copyOfRange(offset, offset + spec.dataCodewordsGroup1)
            dataBlocks.add(block)
            ecBlocks.add(computeEcc(block, spec.ecCodewordsPerBlock))
            offset += spec.dataCodewordsGroup1
        }
        repeat(spec.numBlocksGroup2) {
            val block = dataCodewords.copyOfRange(offset, offset + spec.dataCodewordsGroup2)
            dataBlocks.add(block)
            ecBlocks.add(computeEcc(block, spec.ecCodewordsPerBlock))
            offset += spec.dataCodewordsGroup2
        }

        // Interleave data + ECC codewords
        val finalCodewords = ArrayList<Int>(spec.totalCodewords)
        val maxDataLen = maxOf(spec.dataCodewordsGroup1, spec.dataCodewordsGroup2)
        for (i in 0 until maxDataLen) {
            for (block in dataBlocks) {
                if (i < block.size) finalCodewords.add(block[i])
            }
        }
        for (i in 0 until spec.ecCodewordsPerBlock) {
            for (block in ecBlocks) {
                finalCodewords.add(block[i])
            }
        }

        val size = 17 + 4 * spec.version
        val isFunction = BooleanArray(size * size)
        val modules = BooleanArray(size * size)

        fun setFunction(x: Int, y: Int, dark: Boolean) {
            if (x in 0 until size && y in 0 until size) {
                isFunction[y * size + x] = true
                modules[y * size + x] = dark
            }
        }

        fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val x = cx + dx
                    val y = cy + dy
                    if (x in 0 until size && y in 0 until size) {
                        val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                        val dark = dist != 2 && dist != 4
                        setFunction(x, y, dark)
                    }
                }
            }
        }

        drawFinder(3, 3)
        drawFinder(size - 4, 3)
        drawFinder(3, size - 4)

        // Alignment patterns
        val centers = spec.alignmentCenters
        for (ay in centers) {
            for (ax in centers) {
                val overlapsFinder =
                    (ax <= 8 && ay <= 8) ||
                    (ax >= size - 9 && ay <= 8) ||
                    (ax <= 8 && ay >= size - 9)
                if (!overlapsFinder) {
                    for (dy in -2..2) {
                        for (dx in -2..2) {
                            val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                            setFunction(ax + dx, ay + dy, dist != 1)
                        }
                    }
                }
            }
        }

        // Timing patterns
        for (i in 8 until size - 8) {
            val dark = (i and 1) == 0
            setFunction(i, 6, dark)
            setFunction(6, i, dark)
        }

        // Dark module
        setFunction(8, size - 8, true)

        // Reserve format info strips
        for (i in 0..8) {
            if (i != 6) {
                isFunction[8 * size + i] = true
                isFunction[i * size + 8] = true
            }
        }
        for (i in size - 8 until size) {
            isFunction[8 * size + i] = true
        }
        for (i in size - 7 until size) {
            isFunction[i * size + 8] = true
        }

        // Reserve version info if version >= 7
        if (spec.version >= 7) {
            val versionBits = computeVersionBits(spec.version)
            for (i in 0 until 18) {
                val dark = ((versionBits ushr i) and 1) != 0
                val a = size - 11 + (i % 3)
                val b = i / 3
                setFunction(a, b, dark)
                setFunction(b, a, dark)
            }
        }

        // Zigzag place data bits
        val allBits = BooleanArray(finalCodewords.size * 8)
        for (i in finalCodewords.indices) {
            val cw = finalCodewords[i]
            for (bit in 0 until 8) {
                allBits[i * 8 + bit] = ((cw ushr (7 - bit)) and 1) != 0
            }
        }

        var bitIdx = 0
        var right = size - 1
        var upward = true
        while (right >= 1) {
            if (right == 6) right--
            for (step in 0 until size) {
                val y = if (upward) size - 1 - step else step
                for (colOffset in 0..1) {
                    val x = right - colOffset
                    if (!isFunction[y * size + x]) {
                        modules[y * size + x] = if (bitIdx < allBits.size) allBits[bitIdx++] else false
                    }
                }
            }
            upward = !upward
            right -= 2
        }

        // Evaluate all 8 masks & pick lowest penalty
        var bestMask = 0
        var bestPenalty = Int.MAX_VALUE
        var bestModules = modules

        for (mask in 0..7) {
            val candidate = modules.clone()
            for (y in 0 until size) {
                for (x in 0 until size) {
                    if (!isFunction[y * size + x] && isMaskInverted(mask, x, y)) {
                        candidate[y * size + x] = !candidate[y * size + x]
                    }
                }
            }
            applyFormatBits(candidate, size, mask)
            val penalty = computePenaltyScore(candidate, size)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMask = mask
                bestModules = candidate
            }
        }

        applyFormatBits(bestModules, size, bestMask)
        return QrMatrix(size = size, modules = bestModules)
    }

    fun generateBitmap(text: String, targetPixels: Int = 512): Bitmap {
        val matrix = encode(text)
        val quietZone = 3
        val totalModules = matrix.size + quietZone * 2
        val scale = maxOf(4, targetPixels / totalModules)
        val bmpSize = totalModules * scale
        val pixels = IntArray(bmpSize * bmpSize) { Color.WHITE }

        for (my in 0 until matrix.size) {
            for (mx in 0 until matrix.size) {
                if (matrix.get(mx, my)) {
                    val startX = (mx + quietZone) * scale
                    val startY = (my + quietZone) * scale
                    for (py in startY until startY + scale) {
                        val rowStart = py * bmpSize
                        for (px in startX until startX + scale) {
                            pixels[rowStart + px] = Color.BLACK
                        }
                    }
                }
            }
        }
        return Bitmap.createBitmap(pixels, bmpSize, bmpSize, Bitmap.Config.ARGB_8888)
    }

    private fun isMaskInverted(mask: Int, x: Int, y: Int): Boolean {
        return when (mask) {
            0 -> (x + y) % 2 == 0
            1 -> y % 2 == 0
            2 -> x % 3 == 0
            3 -> (x + y) % 3 == 0
            4 -> ((y / 2) + (x / 3)) % 2 == 0
            5 -> ((x * y) % 2) + ((x * y) % 3) == 0
            6 -> (((x * y) % 2) + ((x * y) % 3)) % 2 == 0
            7 -> (((x + y) % 2) + ((x * y) % 3)) % 2 == 0
            else -> false
        }
    }

    private fun applyFormatBits(modules: BooleanArray, size: Int, mask: Int) {
        // ECC Level M = 00
        val data = (0b00 shl 3) or mask
        var rem = data
        repeat(10) {
            rem = (rem shl 1) xor (((rem ushr 9) and 1) * 0x537)
        }
        val format = ((data shl 10) or rem) xor 0x5412

        for (i in 0..5) {
            modules[8 * size + i] = ((format ushr i) and 1) != 0
        }
        modules[8 * size + 7] = ((format ushr 6) and 1) != 0
        modules[8 * size + 8] = ((format ushr 7) and 1) != 0
        modules[7 * size + 8] = ((format ushr 8) and 1) != 0
        for (i in 9 until 15) {
            modules[(14 - i) * size + 8] = ((format ushr i) and 1) != 0
        }

        for (i in 0 until 7) {
            modules[(size - 1 - i) * size + 8] = ((format ushr i) and 1) != 0
        }
        modules[(size - 8) * size + 8] = true
        for (i in 7 until 15) {
            modules[8 * size + (size - 15 + i)] = ((format ushr i) and 1) != 0
        }
    }

    private fun computeVersionBits(version: Int): Int {
        var rem = version
        repeat(12) {
            rem = (rem shl 1) xor (((rem ushr 11) and 1) * 0x1F25)
        }
        return (version shl 12) or rem
    }

    private fun computePenaltyScore(modules: BooleanArray, size: Int): Int {
        var penalty = 0
        // Rule 1: 5+ consecutive same-color modules in row/col
        for (y in 0 until size) {
            var runColor = modules[y * size]
            var runLen = 1
            for (x in 1 until size) {
                val c = modules[y * size + x]
                if (c == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5)
        }
        for (x in 0 until size) {
            var runColor = modules[x]
            var runLen = 1
            for (y in 1 until size) {
                val c = modules[y * size + x]
                if (c == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5)
        }
        // Rule 2: 2x2 blocks
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = modules[y * size + x]
                if (c == modules[y * size + x + 1] &&
                    c == modules[(y + 1) * size + x] &&
                    c == modules[(y + 1) * size + x + 1]
                ) {
                    penalty += 3
                }
            }
        }
        // Rule 4: dark ratio balance
        var darkCount = 0
        for (m in modules) if (m) darkCount++
        val pct = (darkCount * 100) / (size * size)
        penalty += (kotlin.math.abs(pct - 50) / 5) * 10
        return penalty
    }
}
