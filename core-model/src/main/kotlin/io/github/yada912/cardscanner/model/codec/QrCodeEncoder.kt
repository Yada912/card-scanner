package io.github.yada912.cardscanner.model.codec

/**
 * Pure-Kotlin, zero-dependency QR Code encoder (Byte mode, ECC Level L, Versions 1..12).
 * Supports offline sharing of `cardscanner://` compact URIs and short config payloads
 * (up to 367 UTF-8 bytes) without pulling in ZXing or any native library.
 */
data class QrMatrix(
    val size: Int,
    val modules: BooleanArray,
) {
    fun get(x: Int, y: Int): Boolean {
        if (x !in 0 until size || y !in 0 until size) return false
        return modules[y * size + x]
    }
}

object QrCodeEncoder {

    private data class VersionSpec(
        val version: Int,
        val totalCodewords: Int,
        val eccCodewordsPerBlock: Int,
        val numBlocksG1: Int,
        val dataCodewordsG1: Int,
        val numBlocksG2: Int = 0,
        val dataCodewordsG2: Int = 0,
        val alignmentCoords: IntArray = intArrayOf(),
    ) {
        val dataCapacity: Int get() = numBlocksG1 * dataCodewordsG1 + numBlocksG2 * dataCodewordsG2
        val size: Int get() = version * 4 + 17
    }

    // ISO/IEC 18004 Table 9 — ECC Level L, Versions 1..12
    private val VERSION_SPECS = listOf(
        VersionSpec(1, 26, 7, 1, 19),
        VersionSpec(2, 44, 10, 1, 34, alignmentCoords = intArrayOf(6, 18)),
        VersionSpec(3, 70, 15, 1, 55, alignmentCoords = intArrayOf(6, 22)),
        VersionSpec(4, 100, 20, 1, 80, alignmentCoords = intArrayOf(6, 26)),
        VersionSpec(5, 134, 26, 1, 108, alignmentCoords = intArrayOf(6, 30)),
        VersionSpec(6, 172, 18, 2, 68, alignmentCoords = intArrayOf(6, 34)),
        VersionSpec(7, 196, 20, 2, 78, alignmentCoords = intArrayOf(6, 22, 38)),
        VersionSpec(8, 242, 24, 2, 97, alignmentCoords = intArrayOf(6, 24, 42)),
        VersionSpec(9, 292, 30, 2, 116, alignmentCoords = intArrayOf(6, 26, 46)),
        VersionSpec(10, 346, 18, 2, 68, 2, 69, alignmentCoords = intArrayOf(6, 28, 50)),
        VersionSpec(11, 404, 20, 4, 81, alignmentCoords = intArrayOf(6, 30, 54)),
        VersionSpec(12, 466, 24, 2, 92, 2, 93, alignmentCoords = intArrayOf(6, 32, 58)),
    )

    // ECC Level L (01), Mask 0 (000) => BCH(15,5) masked with 0x5412 => 0x77C4
    private const val FORMAT_BITS_L_MASK0 = 0x77C4

    // GF(256) log/exp tables with primitive polynomial 0x11D
    private val gfExp = IntArray(512)
    private val gfLog = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            gfExp[i] = x
            gfLog[x] = i
            x = x shl 1
            if ((x and 0x100) != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) {
            gfExp[i] = gfExp[i - 255]
        }
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return gfExp[gfLog[a] + gfLog[b]]
    }

    private fun rsGeneratorPoly(degree: Int): IntArray {
        var g = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(g.size + 1)
            val root = gfExp[i]
            for (j in g.indices) {
                next[j] = next[j] xor g[j]
                next[j + 1] = next[j + 1] xor gfMul(g[j], root)
            }
            g = next
        }
        return g
    }

    private fun rsComputeRemainder(data: IntArray, eccCount: Int): IntArray {
        val gen = rsGeneratorPoly(eccCount)
        val rem = IntArray(eccCount)
        for (b in data) {
            val factor = b xor rem[0]
            System.arraycopy(rem, 1, rem, 0, eccCount - 1)
            rem[eccCount - 1] = 0
            if (factor != 0) {
                for (i in 0 until eccCount) {
                    rem[i] = rem[i] xor gfMul(gen[i + 1], factor)
                }
            }
        }
        return rem
    }

    fun encode(text: String): QrMatrix? {
        val payload = text.toByteArray(Charsets.UTF_8)
        if (payload.isEmpty()) return null
        val spec = VERSION_SPECS.firstOrNull { vs ->
            val countBits = if (vs.version <= 9) 8 else 16
            val headerBits = 4 + countBits
            (headerBits + payload.size * 8) <= vs.dataCapacity * 8
        } ?: return null

        val dataCodewords = buildDataCodewords(payload, spec)
        val allCodewords = interleaveWithEcc(dataCodewords, spec)
        return buildMatrix(allCodewords, spec)
    }

    private fun buildDataCodewords(payload: ByteArray, spec: VersionSpec): IntArray {
        val capBits = spec.dataCapacity * 8
        val bits = BooleanArray(capBits)
        var pos = 0

        fun writeBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                if (pos < capBits) {
                    bits[pos++] = ((value ushr i) and 1) != 0
                }
            }
        }

        // Byte mode indicator: 0100
        writeBits(0b0100, 4)
        val countBits = if (spec.version <= 9) 8 else 16
        writeBits(payload.size, countBits)
        for (b in payload) {
            writeBits(b.toInt() and 0xFF, 8)
        }
        // Terminator (up to 4 zeros)
        val term = (capBits - pos).coerceAtMost(4)
        writeBits(0, term)
        // Byte align
        while (pos % 8 != 0 && pos < capBits) {
            bits[pos++] = false
        }

        val out = IntArray(spec.dataCapacity)
        val writtenBytes = pos / 8
        for (i in 0 until writtenBytes) {
            var v = 0
            for (b in 0 until 8) {
                if (bits[i * 8 + b]) v = v or (1 shl (7 - b))
            }
            out[i] = v
        }
        var padToggle = true
        for (i in writtenBytes until spec.dataCapacity) {
            out[i] = if (padToggle) 0xEC else 0x11
            padToggle = !padToggle
        }
        return out
    }

    private fun interleaveWithEcc(data: IntArray, spec: VersionSpec): IntArray {
        val totalBlocks = spec.numBlocksG1 + spec.numBlocksG2
        val dataBlocks = ArrayList<IntArray>(totalBlocks)
        val eccBlocks = ArrayList<IntArray>(totalBlocks)
        var offset = 0
        repeat(spec.numBlocksG1) {
            val blk = data.copyOfRange(offset, offset + spec.dataCodewordsG1)
            offset += spec.dataCodewordsG1
            dataBlocks += blk
            eccBlocks += rsComputeRemainder(blk, spec.eccCodewordsPerBlock)
        }
        repeat(spec.numBlocksG2) {
            val blk = data.copyOfRange(offset, offset + spec.dataCodewordsG2)
            offset += spec.dataCodewordsG2
            dataBlocks += blk
            eccBlocks += rsComputeRemainder(blk, spec.eccCodewordsPerBlock)
        }

        val out = IntArray(spec.totalCodewords)
        var idx = 0
        val maxDataLen = maxOf(spec.dataCodewordsG1, spec.dataCodewordsG2)
        for (col in 0 until maxDataLen) {
            for (blk in dataBlocks) {
                if (col < blk.size) out[idx++] = blk[col]
            }
        }
        for (col in 0 until spec.eccCodewordsPerBlock) {
            for (blk in eccBlocks) {
                out[idx++] = blk[col]
            }
        }
        return out
    }

    private fun buildMatrix(codewords: IntArray, spec: VersionSpec): QrMatrix {
        val size = spec.size
        val modules = BooleanArray(size * size)
        val isFunc = BooleanArray(size * size)

        fun setFunc(x: Int, y: Int, dark: Boolean) {
            if (x !in 0 until size || y !in 0 until size) return
            modules[y * size + x] = dark
            isFunc[y * size + x] = true
        }

        fun drawFinder(ox: Int, oy: Int) {
            for (dy in -1..7) {
                for (dx in -1..7) {
                    val x = ox + dx
                    val y = oy + dy
                    if (x !in 0 until size || y !in 0 until size) continue
                    val inside = dx in 0..6 && dy in 0..6
                    val dark = inside && (dx == 0 || dx == 6 || dy == 0 || dy == 6 || (dx in 2..4 && dy in 2..4))
                    setFunc(x, y, dark)
                }
            }
        }

        fun drawAlignment(cx: Int, cy: Int) {
            for (dy in -2..2) {
                for (dx in -2..2) {
                    val dark = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1
                    setFunc(cx + dx, cy + dy, dark)
                }
            }
        }

        // 1. Finder patterns & separators
        drawFinder(0, 0)
        drawFinder(size - 7, 0)
        drawFinder(0, size - 7)

        // 2. Timing patterns
        for (i in 8 until size - 8) {
            val dark = (i % 2) == 0
            setFunc(i, 6, dark)
            setFunc(6, i, dark)
        }

        // 3. Alignment patterns
        val coords = spec.alignmentCoords
        for (ry in coords) {
            for (cx in coords) {
                if ((cx == 6 && ry == 6) ||
                    (cx == 6 && ry == size - 7) ||
                    (cx == size - 7 && ry == 6)
                ) continue
                drawAlignment(cx, ry)
            }
        }

        // 4. Dark module & reserve format info areas
        setFunc(8, size - 8, true)
        for (i in 0..8) {
            if (i != 6) {
                if (!isFunc[8 * size + i]) setFunc(i, 8, false)
                if (!isFunc[i * size + 8]) setFunc(8, i, false)
            }
        }
        for (i in 0 until 8) {
            setFunc(size - 1 - i, 8, false)
        }
        for (i in 0 until 7) {
            setFunc(8, size - 7 + i, false)
        }

        // 5. Reserve version info for Version >= 7
        if (spec.version >= 7) {
            val versionBits = computeVersionInfo(spec.version)
            for (i in 0 until 18) {
                val dark = ((versionBits ushr i) and 1) != 0
                val a = size - 11 + (i % 3)
                val b = i / 3
                setFunc(a, b, dark)
                setFunc(b, a, dark)
            }
        }

        // 6. Place data bits in zig-zag columns, applying mask 0: (x + y) % 2 == 0
        val totalBits = codewords.size * 8
        var bitIdx = 0
        var right = size - 1
        var upward = true
        while (right >= 1) {
            if (right == 6) right--
            for (step in 0 until size) {
                val y = if (upward) size - 1 - step else step
                for (dx in 0..1) {
                    val x = right - dx
                    if (isFunc[y * size + x]) continue
                    val rawDark = if (bitIdx < totalBits) {
                        val cw = codewords[bitIdx / 8]
                        ((cw ushr (7 - (bitIdx % 8))) and 1) != 0
                    } else false
                    bitIdx++
                    val masked = if (((x + y) and 1) == 0) !rawDark else rawDark
                    modules[y * size + x] = masked
                }
            }
            upward = !upward
            right -= 2
        }

        // 7. Write format info bits (Level L, Mask 0)
        for (i in 0..5) setFunc(8, i, ((FORMAT_BITS_L_MASK0 ushr i) and 1) != 0)
        setFunc(8, 7, ((FORMAT_BITS_L_MASK0 ushr 6) and 1) != 0)
        setFunc(8, 8, ((FORMAT_BITS_L_MASK0 ushr 7) and 1) != 0)
        setFunc(7, 8, ((FORMAT_BITS_L_MASK0 ushr 8) and 1) != 0)
        for (i in 9..14) setFunc(14 - i, 8, ((FORMAT_BITS_L_MASK0 ushr i) and 1) != 0)

        for (i in 0..7) setFunc(size - 1 - i, 8, ((FORMAT_BITS_L_MASK0 ushr i) and 1) != 0)
        for (i in 8..14) setFunc(8, size - 15 + i, ((FORMAT_BITS_L_MASK0 ushr i) and 1) != 0)

        return QrMatrix(size = size, modules = modules)
    }

    private fun computeVersionInfo(version: Int): Int {
        var rem = version
        repeat(12) {
            rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25)
        }
        return (version shl 12) or rem
    }
}
