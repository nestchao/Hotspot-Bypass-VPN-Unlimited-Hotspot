package com.example.hotspot_bypass_vpn

/** The text that phones and laptops understand as "join this Wi-Fi" when they scan it. */
internal fun wifiQrText(ssid: String, password: String): String {
    fun escape(text: String) = text.replace(Regex("""([\\;,:"])"""), """\\$1""")
    return "WIFI:T:WPA;S:${escape(ssid)};P:${escape(password)};;"
}

/**
 * Makes a QR code (ISO 18004) with medium error correction: rows of modules, true is dark.
 * It holds up to 213 bytes, more than the longest Wi-Fi name and password need.
 */
internal fun qrCode(text: String, onlyMask: Int? = null): Array<BooleanArray> {
    val data = text.toByteArray(Charsets.UTF_8)
    val version = (1..10).firstOrNull { data.size <= BLOCKS[it - 1].dataSize - if (it < 10) 2 else 3 }
        ?: throw IllegalArgumentException("Too long for a QR code: ${data.size} bytes")
    val words = codewords(data, version)
    val base = Matrix(version)
    base.drawFixedParts()
    base.drawData(words)
    return (0..7).filter { onlyMask == null || it == onlyMask }.map { base.masked(it) }.minBy(::penalty)
}

/** How the data is cut into blocks: [check] words are added to each of them. */
private class Blocks(val check: Int, val short: Int, val shortSize: Int, val long: Int = 0) {
    val dataSize = short * shortSize + long * (shortSize + 1)
}

private val BLOCKS = listOf(
    Blocks(10, 1, 16), Blocks(16, 1, 28), Blocks(26, 1, 44), Blocks(18, 2, 32), Blocks(24, 2, 43),
    Blocks(16, 4, 27), Blocks(18, 4, 31), Blocks(22, 2, 38, 2), Blocks(22, 3, 36, 2), Blocks(26, 4, 43, 1)
)

private fun codewords(data: ByteArray, version: Int): IntArray {
    val blocks = BLOCKS[version - 1]
    val bits = ArrayList<Boolean>()
    fun put(value: Int, count: Int) { for (i in count - 1 downTo 0) bits += (value shr i) and 1 == 1 }
    put(4, 4) // bytes follow
    put(data.size, if (version < 10) 8 else 16)
    for (byte in data) put(byte.toInt() and 0xff, 8)
    put(0, minOf(4, blocks.dataSize * 8 - bits.size))
    while (bits.size % 8 != 0) bits += false
    val words = bits.chunked(8) { eight -> eight.fold(0) { value, bit -> value * 2 + if (bit) 1 else 0 } }.toMutableList()
    var pad = 0xEC
    while (words.size < blocks.dataSize) { words += pad; pad = pad xor 0xEC xor 0x11 }

    var at = 0
    val parts = List(blocks.short + blocks.long) { i ->
        val size = blocks.shortSize + if (i < blocks.short) 0 else 1
        words.subList(at, at + size).also { at += size }
    }
    val checks = parts.map { checkWords(it, blocks.check) }
    val result = ArrayList<Int>()
    for (i in 0..blocks.shortSize) for (part in parts) part.getOrNull(i)?.let { result += it }
    for (i in 0 until blocks.check) for (check in checks) result += check[i]
    return result.toIntArray()
}

private fun multiply(a: Int, b: Int): Int { // in the field of the Reed-Solomon code
    var result = 0
    for (i in 7 downTo 0) {
        result = (result shl 1) xor ((result shr 7) * 0x11D)
        result = result xor (((b shr i) and 1) * a)
    }
    return result
}

private fun checkWords(data: List<Int>, count: Int): IntArray {
    val divisor = IntArray(count).also { it[count - 1] = 1 }
    var root = 1
    repeat(count) {
        for (i in 0 until count) {
            divisor[i] = multiply(divisor[i], root)
            if (i + 1 < count) divisor[i] = divisor[i] xor divisor[i + 1]
        }
        root = multiply(root, 2)
    }
    val rest = IntArray(count)
    for (word in data) {
        val factor = word xor rest[0]
        rest.copyInto(rest, 0, 1)
        rest[count - 1] = 0
        for (i in 0 until count) rest[i] = rest[i] xor multiply(divisor[i], factor)
    }
    return rest
}

private class Matrix(private val version: Int) {
    private val size = 17 + 4 * version
    private val dark = Array(size) { BooleanArray(size) }
    private val fixed = Array(size) { BooleanArray(size) }

    private fun set(x: Int, y: Int, on: Boolean) {
        dark[y][x] = on
        fixed[y][x] = true
    }

    fun drawFixedParts() {
        for (i in 0 until size) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
        for ((cx, cy) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) {
            for (dy in -4..4) for (dx in -4..4) {
                val ring = maxOf(Math.abs(dx), Math.abs(dy))
                if (cx + dx in 0 until size && cy + dy in 0 until size) set(cx + dx, cy + dy, ring != 2 && ring != 4)
            }
        }
        if (version > 1) {
            val last = size - 7
            val places = if (version < 7) listOf(6, last) else listOf(6, (6 + last) / 2, last)
            for (cy in places) for (cx in places) {
                if (cx == 6 && cy == 6 || cx == 6 && cy == last || cx == last && cy == 6) continue
                for (dy in -2..2) for (dx in -2..2) set(cx + dx, cy + dy, maxOf(Math.abs(dx), Math.abs(dy)) != 1)
            }
        }
        drawFormat(0) // keeps the places free
        if (version >= 7) {
            var rest = version
            repeat(12) { rest = (rest shl 1) xor ((rest shr 11) * 0x1F25) }
            val bits = (version shl 12) or rest
            for (i in 0 until 18) {
                val on = (bits shr i) and 1 == 1
                set(size - 11 + i % 3, i / 3, on)
                set(i / 3, size - 11 + i % 3, on)
            }
        }
    }

    private fun drawFormat(mask: Int) {
        var rest = mask // medium error correction is 00
        repeat(10) { rest = (rest shl 1) xor ((rest shr 9) * 0x537) }
        val bits = ((mask shl 10) or rest) xor 0x5412
        fun bit(i: Int) = (bits shr i) and 1 == 1
        for (i in 0..5) set(8, i, bit(i))
        set(8, 7, bit(6)); set(8, 8, bit(7)); set(7, 8, bit(8))
        for (i in 9..14) set(14 - i, 8, bit(i))
        for (i in 0..7) set(size - 1 - i, 8, bit(i))
        for (i in 8..14) set(8, size - 15 + i, bit(i))
        set(8, size - 8, true)
    }

    fun drawData(words: IntArray) {
        var i = 0
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (step in 0 until size) for (x in listOf(right, right - 1)) {
                val y = if ((right + 1) and 2 == 0) size - 1 - step else step
                if (fixed[y][x] || i >= words.size * 8) continue
                dark[y][x] = (words[i shr 3] shr (7 - (i and 7))) and 1 == 1
                i++
            }
            right -= 2
        }
    }

    fun masked(mask: Int): Array<BooleanArray> {
        drawFormat(mask)
        return Array(size) { y ->
            BooleanArray(size) { x ->
                val flip = when (mask) {
                    0 -> (x + y) % 2
                    1 -> y % 2
                    2 -> x % 3
                    3 -> (x + y) % 3
                    4 -> (x / 3 + y / 2) % 2
                    5 -> x * y % 2 + x * y % 3
                    6 -> (x * y % 2 + x * y % 3) % 2
                    else -> ((x + y) % 2 + x * y % 3) % 2
                } == 0
                dark[y][x] xor (flip && !fixed[y][x])
            }
        }
    }
}

/** How hard a code is to read; the best of the eight masks is used. */
private fun penalty(code: Array<BooleanArray>): Int {
    val size = code.size
    var result = 0
    val eye = listOf(true, false, true, true, true, false, true)
    val space = List(4) { false }
    for (line in code.map { it.toList() } + List(size) { x -> List(size) { y -> code[y][x] } }) {
        var run = 1
        for (i in 1..size) {
            if (i < size && line[i] == line[i - 1]) run++ else { if (run >= 5) result += run - 2; run = 1 }
        }
        for (i in 0..size - 11) if (line.subList(i, i + 11).let { it == eye + space || it == space + eye }) result += 40
    }
    for (y in 1 until size) for (x in 1 until size) {
        if (code[y][x] == code[y - 1][x] && code[y][x] == code[y][x - 1] && code[y][x] == code[y - 1][x - 1]) result += 3
    }
    val percent = code.sumOf { row -> row.count { it } } * 100 / (size * size)
    return result + Math.abs(percent - 50) / 5 * 10
}
