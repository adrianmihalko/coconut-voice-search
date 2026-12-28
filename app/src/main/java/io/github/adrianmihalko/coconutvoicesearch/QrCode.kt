package io.github.adrianmihalko.coconutvoicesearch

/**
 * Just enough of a QR encoder for a short address: always version 3 (29 x 29 modules), error
 * correction L, byte mode and mask 0, which holds up to [MAX_BYTES] bytes.
 */
object QrCode {
    const val SIZE = 29
    const val MAX_BYTES = 53
    private const val DATA_WORDS = 55
    private const val CHECK_WORDS = 15
    private const val FORMAT = 0x77C4 // level L, mask 0, with its own error correction

    /** Returns the modules as [y][x], true meaning dark. */
    fun encode(text: String): Array<BooleanArray> {
        val dark = Array(SIZE) { BooleanArray(SIZE) }
        val reserved = Array(SIZE) { BooleanArray(SIZE) }
        fun set(x: Int, y: Int, on: Boolean) {
            dark[y][x] = on
            reserved[y][x] = true
        }

        for (i in 0 until SIZE) { // timing lines
            set(6, i, i % 2 == 0)
            set(i, 6, i % 2 == 0)
        }
        for ((cx, cy) in listOf(3 to 3, SIZE - 4 to 3, 3 to SIZE - 4)) { // corner squares
            for (dy in -4..4) for (dx in -4..4) {
                val x = cx + dx
                val y = cy + dy
                val ring = maxOf(Math.abs(dx), Math.abs(dy))
                if (x in 0 until SIZE && y in 0 until SIZE) set(x, y, ring != 2 && ring != 4)
            }
        }
        for (dy in -2..2) for (dx in -2..2) { // small alignment square
            set(22 + dx, 22 + dy, maxOf(Math.abs(dx), Math.abs(dy)) != 1)
        }
        for (i in 0..14) { // format, twice
            val on = FORMAT shr i and 1 == 1
            when {
                i < 6 -> set(8, i, on)
                i < 8 -> set(8, i + 1, on)
                i == 8 -> set(7, 8, on)
                else -> set(14 - i, 8, on)
            }
            if (i < 8) set(SIZE - 1 - i, 8, on) else set(8, SIZE - 15 + i, on)
        }
        set(8, SIZE - 8, true)

        val words = codewords(text.toByteArray())
        var bit = 0
        var upward = true
        var right = SIZE - 1
        while (right > 0) { // two columns at a time, zigzagging from the right
            if (right == 6) right--
            for (step in 0 until SIZE) for (x in right downTo right - 1) {
                val y = if (upward) SIZE - 1 - step else step
                if (reserved[y][x]) continue
                val on = bit < words.size * 8 && words[bit / 8] shr (7 - bit % 8) and 1 == 1
                dark[y][x] = on != ((x + y) % 2 == 0)
                bit++
            }
            upward = !upward
            right -= 2
        }
        return dark
    }

    private fun codewords(bytes: ByteArray): IntArray {
        require(bytes.size <= MAX_BYTES)
        val words = IntArray(DATA_WORDS + CHECK_WORDS)
        // 4 bits of mode, 8 bits of length, the bytes, 4 zero bits: everything is off by half a byte.
        words[0] = 0x40 or (bytes.size shr 4)
        words[1] = bytes.size and 15 shl 4
        bytes.forEachIndexed { i, b ->
            words[i + 1] = words[i + 1] or (b.toInt() and 0xff shr 4)
            words[i + 2] = b.toInt() and 15 shl 4
        }
        for (i in bytes.size + 2 until DATA_WORDS) words[i] = if ((i - bytes.size) % 2 == 0) 0xEC else 0x11

        // Reed-Solomon: the remainder of the data divided by the generator polynomial.
        val generator = IntArray(CHECK_WORDS).also { it[CHECK_WORDS - 1] = 1 }
        var root = 1
        repeat(CHECK_WORDS) {
            for (j in 0 until CHECK_WORDS) {
                generator[j] = multiply(generator[j], root) xor (if (j + 1 < CHECK_WORDS) generator[j + 1] else 0)
            }
            root = multiply(root, 2)
        }
        val rest = IntArray(CHECK_WORDS)
        for (i in 0 until DATA_WORDS) {
            val factor = words[i] xor rest[0]
            rest.copyInto(rest, 0, 1)
            rest[CHECK_WORDS - 1] = 0
            for (j in rest.indices) rest[j] = rest[j] xor multiply(generator[j], factor)
        }
        rest.copyInto(words, DATA_WORDS)
        return words
    }

    /** Multiplication in GF(256) as QR codes define it. */
    private fun multiply(a: Int, b: Int): Int {
        var product = 0
        for (i in 7 downTo 0) {
            product = product shl 1 xor (product shr 7) * 0x11D
            product = product xor (b shr i and 1) * a
        }
        return product
    }
}
