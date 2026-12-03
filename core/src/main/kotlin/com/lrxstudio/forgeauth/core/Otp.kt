package com.lrxstudio.forgeauth.core

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec


/**
 * OTP 码生成引擎（Contracts.kt：object Otp，纯函数无状态）。
 *
 * - TOTP：RFC 6238，HMAC 算法按 account.algorithm，digits 5–8，period 任意正整数，
 *   不做 time drift 偏移（spec：无偏移）。
 * - HOTP：RFC 4226，counter = account.counter。
 * - STEAM：TOTP(SHA1, 30s) 输入 → DT 4 字节码 → 字符集
 *   "23456789BCDFGHJKMNPQRTVWXY" 逐模取 5 位（Valve 移动令牌算法）。
 *   注：spec §5 写「STEAM 固定 7」，指账户 digits 字段展示值；码本体为算法固有 5 位。
 * - TEMPLATE：URL/TEXT 用 pattern 占位替换；MD5 用 md5Input 模板替换后取
 *   MD5 hex 截 outLength 位（spec O-03「MD5 模板」）。
 *
 * 非法参数（Base32 secret 非法、digits 越界、period<1、TEMPLATE 缺配置）
 * 抛 [IllegalArgumentException]，供 UI 行内报错（spec §5 错误态）。
 */
object Otp {

    private const val STEAM_ALPHABET = "23456789BCDFGHJKMNPQRTVWXY"
    private const val STEAM_CODE_LEN = 5

    /** 按 type 分发生成当前码。[atMs] 为 epoch 毫秒。 */
    fun currentCode(acc: OtpAccount, atMs: Long): String = when (acc.type) {
        OtpType.TOTP -> {
            require(acc.period >= 1) { "period 必须 ≥1 秒，实际 ${acc.period}" }
            val counter = Math.floorDiv(Math.floorDiv(atMs, 1000L), acc.period.toLong())
            rfcCode(acc.secret, acc.algorithm, acc.digits, counter)
        }
        OtpType.HOTP -> rfcCode(acc.secret, acc.algorithm, acc.digits, acc.counter)
        OtpType.STEAM -> steamCode(acc.secret, Math.floorDiv(Math.floorDiv(atMs, 1000L), 30L))
        OtpType.TEMPLATE -> templateCode(acc, atMs)
    }

    /** 当前周期剩余秒数；HOTP/无周期语义返回 0。 */
    fun secondsLeft(acc: OtpAccount, atMs: Long): Int {
        val period = when (acc.type) {
            OtpType.TOTP -> acc.period
            OtpType.STEAM -> 30
            OtpType.TEMPLATE -> if (acc.template?.kind == TemplateKind.MD5) 0 else acc.period
            OtpType.HOTP -> 0
        }
        if (period <= 0) return 0
        val sec = Math.floorDiv(atMs, 1000L)
        val r = Math.floorMod(sec, period.toLong()).toInt() // 0..period-1
        return if (r == 0) period else period - r
    }

    /** HOTP 步进：counter+1；时间型返回下一时间步的计数器（预生成下一码用）。 */
    fun nextCounter(acc: OtpAccount): Long = when (acc.type) {
        OtpType.HOTP -> acc.counter + 1
        OtpType.TOTP -> Math.floorDiv(Math.floorDiv(System.currentTimeMillis(), 1000L), acc.period.toLong()) + 1
        OtpType.STEAM -> Math.floorDiv(System.currentTimeMillis() / 1000L, 30L) + 1
        OtpType.TEMPLATE -> Math.floorDiv(System.currentTimeMillis() / 1000L, maxOf(acc.period, 1).toLong()) + 1
    }

    // ── 内部实现 ────────────────────────────────────────────────

    /** RFC 4226 §5.4 动态截断 + 10^digits。 */
    private fun rfcCode(secret: String, algorithm: OtpAlgorithm, digits: Int, counter: Long): String {
        require(digits in 5..8) { "digits 必须为 5–8，实际 $digits" }
        require(counter >= 0) { "counter 不能为负，实际 $counter" }
        val key = Base32.decode(secret)
        require(key.isNotEmpty()) { "密钥不能为空（spec §5 secret 必填）" }
        val msg = ByteArray(8) { i -> (counter ushr (56 - 8 * i) and 0xFF).toByte() }
        val hash = hmac(algorithm, key, msg)
        val off = hash[hash.size - 1].toInt() and 0x0F
        val bin = ((hash[off].toInt() and 0x7F) shl 24) or
            ((hash[off + 1].toInt() and 0xFF) shl 16) or
            ((hash[off + 2].toInt() and 0xFF) shl 8) or
            (hash[off + 3].toInt() and 0xFF)
        var mod = 1L
        repeat(digits) { mod *= 10 }
        return (bin % mod).toString().padStart(digits, '0')
    }

    /** Steam 变体：同一 DT 后逐位 %26 映射字符集。 */
    private fun steamCode(secret: String, counter: Long): String {
        val key = Base32.decode(secret)
        val msg = ByteArray(8) { i -> (counter ushr (56 - 8 * i) and 0xFF).toByte() }
        val hash = hmac(OtpAlgorithm.SHA1, key, msg) // Steam 固定 SHA1（spec §5）
        val off = hash[hash.size - 1].toInt() and 0x0F
        var code = ((hash[off].toInt() and 0x7F) shl 24) or
            ((hash[off + 1].toInt() and 0xFF) shl 16) or
            ((hash[off + 2].toInt() and 0xFF) shl 8) or
            (hash[off + 3].toInt() and 0xFF)
        val sb = StringBuilder(STEAM_CODE_LEN)
        repeat(STEAM_CODE_LEN) {
            sb.append(STEAM_ALPHABET[code % STEAM_ALPHABET.length])
            code /= STEAM_ALPHABET.length
        }
        return sb.toString()
    }

    private fun hmac(algorithm: OtpAlgorithm, key: ByteArray, msg: ByteArray): ByteArray {
        val algo = when (algorithm) {
            OtpAlgorithm.SHA1 -> "HmacSHA1"
            OtpAlgorithm.SHA256 -> "HmacSHA256"
            OtpAlgorithm.SHA512 -> "HmacSHA512"
        }
        val mac = Mac.getInstance(algo)
        mac.init(SecretKeySpec(key, algo))
        return mac.doFinal(msg)
    }

    // ── TEMPLATE ───────────────────────────────────────────────

    private fun templateCode(acc: OtpAccount, atMs: Long): String {
        val cfg = acc.template
            ?: throw IllegalArgumentException("type=TEMPLATE 缺少 templateCfg（spec §5）")
        val period = maxOf(acc.period, 1)
        val counter = Math.floorDiv(Math.floorDiv(atMs, 1000L), period.toLong())
        // {code}/{otp} = 真实 TOTP 码（按账户 algorithm/digits/period）
        val code = rfcCodeSafe(acc, counter)
        val md5 = md5Value(acc, cfg, atMs, counter, code)
        return when (cfg.kind) {
            TemplateKind.MD5 -> md5
            TemplateKind.URL, TemplateKind.TEXT -> fill(cfg.pattern, acc, atMs, counter, code, md5)
        }
    }

    /** TEMPLATE 的 {code}：secret 非法时也要给可读错误（不静默空串） */
    private fun rfcCodeSafe(acc: OtpAccount, counter: Long): String {
        val digits = acc.digits.coerceIn(5, 8)
        return rfcCode(acc.secret, acc.algorithm, digits, counter)
    }

    private fun md5Value(acc: OtpAccount, cfg: TemplateConfig, atMs: Long, counter: Long, code: String): String {
        val input = fill(cfg.md5Input, acc, atMs, counter, code, "")
        val hex = Crypto.md5Hex(input.toByteArray(Charsets.UTF_8))
        val len = cfg.outLength.coerceIn(1, hex.length)
        return hex.substring(0, len)
    }

    /**
     * 占位替换：{code} {otp} {time} {counter} {label} {secret} {md5}。
     * {time}=epoch 秒；{counter}=当前时间步；{secret}=规范化大写 Base32；
     * md5Input 中 {md5} 不递归（置空）。
     */
    private fun fill(pattern: String, acc: OtpAccount, atMs: Long, counter: Long, code: String, md5: String): String {
        val normalized = normalizeSecret(acc.secret)
        val sb = StringBuilder(pattern.length)
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            if (c == '{') {
                val close = pattern.indexOf('}', i)
                val token = if (close >= 0) pattern.substring(i + 1, close) else null
                when (token) {
                    "code", "otp" -> { sb.append(code); i = close + 1 }
                    "time" -> { sb.append(Math.floorDiv(atMs, 1000L)); i = close + 1 }
                    "counter" -> { sb.append(counter); i = close + 1 }
                    "label" -> { sb.append(acc.label); i = close + 1 }
                    "secret" -> { sb.append(normalized); i = close + 1 }
                    "md5" -> { sb.append(md5); i = close + 1 }
                    "issuer" -> { sb.append(acc.issuer); i = close + 1 }
                    null -> { sb.append(pattern.substring(i)); i = pattern.length } // 未闭合，原样
                    else -> { sb.append('{').append(token).append('}'); i = close + 1 } // 未知占位，原样保留
                }
            } else {
                sb.append(c); i++
            }
        }
        return sb.toString()
    }

    private fun normalizeSecret(secret: String): String =
        secret.uppercase().filter { it.isLetterOrDigit() }
}
