package com.lrxstudio.forgeauth.core

/**
 * otpauth:// URI 双向转换（spec D-09「标准 URI 批量导出」、手输/扫码共用）。
 *
 * 支持：`otpauth://totp/…` / `otpauth://hotp/…` / `otpauth://steam/…`（steam 为
 * 本 App 自洽扩展段，便于 STEAM 账户 URI 往返；标准解析方会忽略或报错，属导出侧
 * 用户已知的格式约定）。参数：secret/issuer/algorithm/digits/period/counter。
 * TEMPLATE 账户无法用 otpauth 表达，[build] 返回 null、批量导出跳过（spec O-03 小众码制）。
 */
object OtpUri {

    /** 构造 URI；TEMPLATE 返回 null。 */
    fun build(acc: OtpAccount): String? {
        if (acc.type == OtpType.TEMPLATE) return null
        val seg = when (acc.type) {
            OtpType.TOTP -> "totp"
            OtpType.HOTP -> "hotp"
            OtpType.STEAM -> "steam"
            OtpType.TEMPLATE -> return null
        }
        val label = encode(acc.label.trim())
        val issuerPrefix = if (acc.issuer.isNotBlank()) encode(acc.issuer.trim()) + ":" else ""
        val sb = StringBuilder("otpauth://$seg/$issuerPrefix$label?")
        sb.append("secret=").append(Base32.encode(Base32.decode(acc.secret), padded = false))
        if (acc.issuer.isNotBlank()) sb.append("&issuer=").append(encode(acc.issuer.trim()))
        when (acc.type) {
            OtpType.TOTP -> {
                if (acc.algorithm != OtpAlgorithm.SHA1) sb.append("&algorithm=").append(acc.algorithm.name)
                if (acc.digits != 6) sb.append("&digits=").append(acc.digits)
                if (acc.period != 30) sb.append("&period=").append(acc.period)
            }
            OtpType.HOTP -> {
                if (acc.algorithm != OtpAlgorithm.SHA1) sb.append("&algorithm=").append(acc.algorithm.name)
                if (acc.digits != 6) sb.append("&digits=").append(acc.digits)
                sb.append("&counter=").append(acc.counter)
            }
            OtpType.STEAM -> {} // 固定参数，不输出冗余
            OtpType.TEMPLATE -> return null
        }
        return sb.toString()
    }

    /** 解析结果：不含 id/时间戳，由调用方（vault/导入）补全。 */
    data class Parsed(
        val label: String,
        val issuer: String,
        val secret: String,
        val type: OtpType,
        val algorithm: OtpAlgorithm = OtpAlgorithm.SHA1,
        val digits: Int = 6,
        val period: Int = 30,
        val counter: Long = 0,
    )

    /** 解析 otpauth URI；非法抛 [IllegalArgumentException]（行内红字，spec §5 错误态）。 */
    fun parse(uri: String): Parsed {
        val s = uri.trim()
        require(s.startsWith("otpauth://", ignoreCase = true)) { "不是 otpauth:// URI" }
        val rest = s.substring("otpauth://".length)
        val slash = rest.indexOf('/')
        require(slash > 0) { "URI 缺少类型段（otpauth://totp/…）" }
        val typeSeg = rest.substring(0, slash).lowercase()
        val type = when (typeSeg) {
            "totp" -> OtpType.TOTP
            "hotp" -> OtpType.HOTP
            "steam" -> OtpType.STEAM
            else -> throw IllegalArgumentException("不支持的 OTP 类型段 '$typeSeg'（totp|hotp|steam）")
        }
        val after = rest.substring(slash + 1)
        val q = after.indexOf('?')
        val pathPart = if (q >= 0) after.substring(0, q) else after
        val query = if (q >= 0) after.substring(q + 1) else ""

        // label/issuer：path 里 "ISSUER:label" 优先于 issuer 参数冲突时以 issuer 参数为准（RFC 草案惯例）
        var label = decode(pathPart)
        var issuer = ""
        if (label.contains(':')) {
            issuer = label.substringBefore(':').trim()
            label = label.substringAfter(':').trim()
        }
        require(label.isNotEmpty() || issuer.isNotEmpty()) { "URI 缺少账户名（label）" }

        val params = parseQuery(query)
        params["issuer"]?.let { if (it.isNotBlank()) issuer = it.trim() }

        val secret = (params["secret"] ?: throw IllegalArgumentException("URI 缺少 secret 参数")).let {
            val norm = it.uppercase().filter { c -> !c.isWhitespace() && c != '-' }
            require(norm.isNotEmpty()) { "secret 参数为空" } // Base32.decode("")=空 是既定对称行为，业务在此拦
            Base32.decode(norm) // 校验合法性，非法字符在此抛可读错误
            norm
        }

        val algorithm = params["algorithm"]?.uppercase()?.replace("-", "")?.let {
            when (it) {
                "SHA1" -> OtpAlgorithm.SHA1
                "SHA256" -> OtpAlgorithm.SHA256
                "SHA512" -> OtpAlgorithm.SHA512
                else -> throw IllegalArgumentException("不支持的 algorithm '$it'")
            }
        } ?: OtpAlgorithm.SHA1

        val digits = params["digits"]?.toIntOrNull()?.also {
            require(it in 5..8) { "digits 必须 5–8，实际 $it" }
        } ?: (if (type == OtpType.STEAM) 7 else 6)

        val period = params["period"]?.toIntOrNull()?.also {
            require(it >= 1) { "period 必须 ≥1 秒，实际 $it" }
        } ?: 30

        val counter = params["counter"]?.toLongOrNull()?.also {
            require(it >= 0) { "counter 不能为负，实际 $it" }
        } ?: 0L

        return Parsed(
            label = label,
            issuer = issuer,
            secret = secret,
            type = if (type == OtpType.STEAM) OtpType.STEAM else type,
            algorithm = if (type == OtpType.STEAM) OtpAlgorithm.SHA1 else algorithm,
            digits = digits,
            period = if (type == OtpType.HOTP) 30 else period,
            counter = counter,
        )
    }

    /** Parsed → OtpAccount（调用方赋 id）。 */
    fun toAccount(p: Parsed, id: String = "") = OtpAccount(
        id = id,
        label = p.label,
        issuer = p.issuer,
        secret = p.secret,
        type = p.type,
        algorithm = p.algorithm,
        digits = p.digits,
        period = p.period,
        counter = p.counter,
    )

    private fun parseQuery(q: String): Map<String, String> {
        if (q.isBlank()) return emptyMap()
        return q.split('&').mapNotNull { kv ->
            if (kv.isBlank()) return@mapNotNull null
            val eq = kv.indexOf('=')
            if (eq <= 0) null
            else decode(kv.substring(0, eq)).lowercase() to decode(kv.substring(eq + 1))
        }.toMap()
    }

    private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

    internal fun encode(s: String): String {
        val sb = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            if (c.toChar() in UNRESERVED) sb.append(c.toChar()) else sb.append("%%%02X".format(c))
        }
        return sb.toString()
    }

    internal fun decode(s: String): String {
        val bytes = ArrayList<Byte>(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val hi = Character.digit(s[i + 1], 16)
                val lo = Character.digit(s[i + 2], 16)
                if (hi >= 0 && lo >= 0) {
                    bytes.add(((hi shl 4) or lo).toByte())
                    i += 3
                    continue
                }
            }
            bytes.add((if (c == '+') ' ' else c).code.toByte())
            i++
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }
}
