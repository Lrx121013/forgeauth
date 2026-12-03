package com.lrxstudio.forgeauth.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class OtpTest {

    private fun acc(
        secretB32: String,
        type: OtpType = OtpType.TOTP,
        algorithm: OtpAlgorithm = OtpAlgorithm.SHA1,
        digits: Int = 6,
        period: Int = 30,
        counter: Long = 0,
        template: TemplateConfig? = null,
        label: String = "Test",
    ) = OtpAccount(
        id = "t", label = label, issuer = "Iss", secret = secretB32, type = type,
        algorithm = algorithm, digits = digits, period = period, counter = counter, template = template,
    )

    // ── RFC 6238 官方向量（8 位；python hmac 参考实现交叉验证）──────────
    private val seed1 = Base32.encode("12345678901234567890".toByteArray(), false)
    private val seed256 = Base32.encode("12345678901234567890123456789012".toByteArray(), false)
    private val seed512 = Base32.encode(
        "1234567890123456789012345678901234567890123456789012345678901234".toByteArray(), false,
    )

    private data class Vec(val t: Long, val s1: String, val s256: String, val s512: String)

    @Test
    fun `rfc6238 official vectors`() {
        val v = listOf(
            Vec(59L, "94287082", "46119246", "90693936"),
            Vec(1111111109, "07081804", "68084774", "25091201"),
            Vec(1111111111, "14050471", "67062674", "99943326"),
            Vec(1234567890, "89005924", "91819424", "93441116"),
            Vec(2000000000, "69279037", "90698825", "38618901"),
            Vec(20000000000, "65353130", "77737706", "47863826"),
        )
        for (x in v) {
            assertEquals(x.s1, Otp.currentCode(acc(seed1, digits = 8), x.t * 1000), "SHA1 T=${x.t}")
            assertEquals(x.s256, Otp.currentCode(acc(seed256, OtpType.TOTP, OtpAlgorithm.SHA256, 8), x.t * 1000), "SHA256 T=${x.t}")
            assertEquals(x.s512, Otp.currentCode(acc(seed512, OtpType.TOTP, OtpAlgorithm.SHA512, 8), x.t * 1000), "SHA512 T=${x.t}")
        }
    }

    // ── RFC 4226 官方向量（Appendix D：7–9 位以 RFC 原文为准）───────────
    @Test
    fun `rfc4226 official vectors`() {
        val expected = listOf(
            "755224", "287082", "359152", "969429", "338314",
            "254676", "287922", "162583", "399871", "520489",
        )
        for ((c, want) in expected.withIndex()) {
            assertEquals(want, Otp.currentCode(acc(seed1, OtpType.HOTP, counter = c.toLong()), 0), "HOTP c=$c")
        }
    }

    @Test
    fun `hotp ignores wall clock`() {
        val a = acc(seed1, OtpType.HOTP, counter = 4)
        assertEquals("338314", Otp.currentCode(a, 1L))
        assertEquals("338314", Otp.currentCode(a, Long.MAX_VALUE / 2))
        assertEquals(5L, Otp.nextCounter(a))
    }

    // ── Steam：参考实现（python）手算样例 ────────────────────────────────
    @Test
    fun `steam vectors`() {
        val a = acc(seed1, OtpType.STEAM)
        assertEquals("PV9M4", Otp.currentCode(a, 59_000))
        assertEquals("5PP3V", Otp.currentCode(a, 1_111_111_111_000))
    }

    // lead 裁决①（2026-12-03）：STEAM 固有 5 位字符，忽略 digits/algorithm/period 字段
    @Test
    fun `steam ignores fields it pins`() {
        val t = 59_000L
        val want = "PV9M4"
        for (digits in listOf(5, 6, 7, 8)) {
            assertEquals(want, Otp.currentCode(acc(seed1, OtpType.STEAM, digits = digits), t), "digits=$digits 应被忽略")
        }
        assertEquals(want, Otp.currentCode(acc(seed1, OtpType.STEAM, algorithm = OtpAlgorithm.SHA256), t), "algorithm 固定 SHA1")
        assertEquals(want, Otp.currentCode(acc(seed1, OtpType.STEAM, period = 60), t), "period 固定 30s")
        assertEquals(30, Otp.secondsLeft(acc(seed1, OtpType.STEAM, period = 91), 60_000L), "secondsLeft 用固有 30s")
    }

    // ── digits / period 边界 ────────────────────────────────────────────
    @Test
    fun `digits boundaries`() {
        val k = "JBSWY3DPEHPK3PXP"
        val t = 1_234_567_890_000
        assertEquals("42275", Otp.currentCode(acc(k, digits = 5), t))
        assertEquals("742275", Otp.currentCode(acc(k, digits = 6), t))
        assertEquals("4742275", Otp.currentCode(acc(k, digits = 7), t))
        assertEquals("94742275", Otp.currentCode(acc(k, digits = 8), t))
        assertThrows(IllegalArgumentException::class.java) { Otp.currentCode(acc(k, digits = 4), t) }
        assertThrows(IllegalArgumentException::class.java) { Otp.currentCode(acc(k, digits = 9), t) }
    }

    @Test
    fun `period boundaries`() {
        val k = "JBSWY3DPEHPK3PXP"
        assertEquals("207512", Otp.currentCode(acc(k, period = 120), 1_234_567_890_000))
        assertEquals(
            Otp.currentCode(acc(seed1, digits = 8, period = 1), 59_000),
            Otp.currentCode(acc(seed1, digits = 8, period = 1), 59_999),
            "period=1 同秒内码稳定",
        )
        assertThrows(IllegalArgumentException::class.java) { Otp.currentCode(acc(k, period = 0), 1000) }
    }

    @Test
    fun `secondsLeft`() {
        val a = acc(seed1)
        assertEquals(30, Otp.secondsLeft(a, 60_000)) // 周期起点（60=2×30）
        assertEquals(1, Otp.secondsLeft(a, 89_000))  // 89 mod 30 = 29 → 剩 1
        assertEquals(2, Otp.secondsLeft(a, 88_000))  // 88 mod 30 = 28 → 剩 2
        assertEquals(0, Otp.secondsLeft(acc(seed1, OtpType.HOTP, counter = 1), 88_000))
    }

    @Test
    fun `invalid secret throws`() {
        assertThrows(IllegalArgumentException::class.java) { Otp.currentCode(acc("!!!!"), 0) }
    }

    // ── TEMPLATE ────────────────────────────────────────────────────────
    @Test
    fun `template url and text`() {
        val k = "JBSWY3DPEHPK3PXP"
        val t = 1_234_567_890_000
        val cfg = TemplateConfig(TemplateKind.URL, "https://x.example/c?code={code}&otp={otp}&t={time}&n={counter}&l={label}&s={secret}")
        val got = Otp.currentCode(acc(k, OtpType.TEMPLATE, template = cfg), t)
        assertEquals("https://x.example/c?code=742275&otp=742275&t=1234567890&n=41152263&l=Test&s=$k", got)
        val text = TemplateConfig(TemplateKind.TEXT, "{code}-{label}")
        assertEquals("742275-Test", Otp.currentCode(acc(k, OtpType.TEMPLATE, template = text), t))
    }

    @Test
    fun `template md5`() {
        val k = "JBSWY3DPEHPK3PXP"
        val t = 1_234_567_890_000
        // md5("{secret}{code}") = 138712d663dba98dfd1afd0db223b73e（python 交叉验证）
        val cfg = TemplateConfig(TemplateKind.MD5, outLength = 8)
        assertEquals("138712d6", Otp.currentCode(acc(k, OtpType.TEMPLATE, template = cfg), t))
        val embedded = TemplateConfig(TemplateKind.TEXT, "a{md5}b", md5Input = "{code}", outLength = 6)
        val code6 = Crypto.md5Hex("742275".toByteArray()).substring(0, 6)
        assertEquals("a${code6}b", Otp.currentCode(acc(k, OtpType.TEMPLATE, template = embedded), t))
        val cfg0 = TemplateConfig(TemplateKind.MD5, outLength = 33) // 越界钳到 32
        assertEquals(32, Otp.currentCode(acc(k, OtpType.TEMPLATE, template = cfg0), t).length)
    }

    // lead 裁决①：TEMPLATE/MD5 输出长度只由 outLength 决定，与 digits 字段无关
    @Test
    fun `template md5 length driven by outLength only`() {
        val k = "JBSWY3DPEHPK3PXP"
        val t = 1_234_567_890_000
        for (digits in listOf(5, 6, 8)) {
            assertEquals(
                12, Otp.currentCode(
                    acc(k, OtpType.TEMPLATE, digits = digits, template = TemplateConfig(TemplateKind.MD5, outLength = 12)),
                    t,
                ).length,
                "digits=$digits 不影响 MD5 长度",
            )
        }
        // outLength=1 下界
        assertEquals(1, Otp.currentCode(acc(k, OtpType.TEMPLATE, template = TemplateConfig(TemplateKind.MD5, outLength = 1)), t).length)
    }

    @Test
    fun `template missing config throws`() {
        assertThrows(IllegalArgumentException::class.java) { Otp.currentCode(acc("JBSWY3DPEHPK3PXP", OtpType.TEMPLATE), 0) }
    }
}
