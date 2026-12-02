package com.lrxstudio.forgeauth.core

/**
 * RFC 4648 Base32 编解码（ForgeAuth core）。
 *
 * - [decode] 宽松解析：忽略空格/连字符与 padding，大小写不敏感；
 *   手输 secret（spec §5「自动大写去空格」）直接可用。
 * - 非法输入抛 [IllegalArgumentException]，消息可读、可回显到行内红字（spec §5 错误态）。
 */
object Base32 {

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /** char → 5bit 值；-1 表示非法 */
    private val LOOKUP = IntArray(128) { -1 }.also { t ->
        ALPHABET.forEachIndexed { i, c -> t[c.code] = i }
    }

    /**
     * 编码。[padded]=true 输出 RFC 4648 标准 padding（'=' 补齐到 8 的倍数）；
     * otpauth URI 场景按惯例传 false。
     */
    fun encode(data: ByteArray, padded: Boolean = true): String {
        if (data.isEmpty()) return ""
        val sb = StringBuilder(((data.size * 8 + 4) / 5))
        var i = 0
        while (i + 5 <= data.size) {
            var bits = 0
            var value = 0
            for (k in 0 until 5) {
                value = (value shl 8) or (data[i + k].toInt() and 0xFF)
                bits += 8
            }
            // 40 bit → 8 字符
            for (k in 0 until 8) {
                bits -= 5
                sb.append(ALPHABET[(value shr bits) and 0x1F])
            }
            i += 5
        }
        val rem = data.size - i
        if (rem > 0) {
            val chars = when (rem) { 1 -> 2; 2 -> 4; 3 -> 5; else -> 7 }
            when (rem) {
                1 -> {
                    val v = (data[i].toInt() and 0xFF)
                    sb.append(ALPHABET[v ushr 3])
                    sb.append(ALPHABET[(v and 0x07) shl 2])
                }
                2 -> {
                    val v = ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
                    sb.append(ALPHABET[v ushr 11])
                    sb.append(ALPHABET[(v ushr 6) and 0x1F])
                    sb.append(ALPHABET[(v ushr 1) and 0x1F])
                    sb.append(ALPHABET[(v and 0x01) shl 4])
                }
                3 -> {
                    val v = ((data[i].toInt() and 0xFF) shl 16) or
                        ((data[i + 1].toInt() and 0xFF) shl 8) or
                        (data[i + 2].toInt() and 0xFF)
                    sb.append(ALPHABET[v ushr 19])
                    sb.append(ALPHABET[(v ushr 14) and 0x1F])
                    sb.append(ALPHABET[(v ushr 9) and 0x1F])
                    sb.append(ALPHABET[(v ushr 4) and 0x1F])
                    sb.append(ALPHABET[(v and 0x0F) shl 1])
                }
                4 -> {
                    val v = ((data[i].toInt() and 0xFF) shl 24) or
                        ((data[i + 1].toInt() and 0xFF) shl 16) or
                        ((data[i + 2].toInt() and 0xFF) shl 8) or
                        (data[i + 3].toInt() and 0xFF)
                    sb.append(ALPHABET[v ushr 27])
                    sb.append(ALPHABET[(v ushr 22) and 0x1F])
                    sb.append(ALPHABET[(v ushr 17) and 0x1F])
                    sb.append(ALPHABET[(v ushr 12) and 0x1F])
                    sb.append(ALPHABET[(v ushr 7) and 0x1F])
                    sb.append(ALPHABET[(v ushr 2) and 0x1F])
                    sb.append(ALPHABET[(v and 0x03) shl 3])
                }
            }
            if (padded) repeat(8 - chars) { sb.append('=') }
        }
        return sb.toString()
    }

    /** 宽松解码（见类注释）。非法输入抛 [IllegalArgumentException]。 */
    fun decode(text: String): ByteArray {
        // 1) 过滤：空格/制表/换行、连字符、padding
        val cleaned = StringBuilder(text.length).apply {
            for (c in text) {
                when {
                    c == '=' || c == '-' || c == ' ' || c == '\t' || c == '\n' || c == '\r' -> {}
                    else -> append(c)
                }
            }
        }.toString()
        if (cleaned.isEmpty()) {
            throw IllegalArgumentException("Base32 内容为空")
        }
        // 2) 长度合法性：尾部残组不能是 1/3/6 个字符（无法对齐整字节）
        when (val r = cleaned.length % 8) {
            1, 3, 6 -> throw IllegalArgumentException(
                "Base32 长度不合法（${cleaned.length} 个字符，RFC 4648 残组不能为 $r 位）"
            )
        }
        // 3) 逐 5bit 装字节流
        val out = ArrayList<Byte>(cleaned.length * 5 / 8)
        var bits = 0
        var value = 0
        for ((idx, ch) in cleaned.withIndex()) {
            val v = if (ch.code < 128) LOOKUP[ch.uppercaseChar().code] else -1
            if (v < 0) {
                throw IllegalArgumentException(
                    "Base32 含非法字符 '$ch'（第 ${idx + 1} 位；合法集为 A-Z、2-7，忽略空格/连字符/padding）"
                )
            }
            value = (value shl 5) or v
            bits += 5
            if (bits >= 8) {
                bits -= 8
                out.add(((value shr bits) and 0xFF).toByte())
            }
        }
        // 残位 < 8（尾部字符数 ∈ {2,4,5,7} 时恒成立），丢弃
        return out.toByteArray()
    }

    /** 宽松判定（不抛异常）。 */
    fun isValid(text: String): Boolean = try { decode(text); true } catch (_: IllegalArgumentException) { false }
}
