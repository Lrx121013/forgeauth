package com.lrxstudio.forgeauth.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OtpUriTest {

    private val b20 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"

    @Test
    fun `build defaults omit redundant params`() {
        val acc = OtpAccount(id = "x", label = "octocat", issuer = "GitHub", secret = b20)
        assertEquals("otpauth://totp/GitHub:octocat?secret=$b20&issuer=GitHub", OtpUri.build(acc))
    }

    @Test
    fun `roundtrip totp custom params`() {
        val acc = OtpAccount(id = "x", label = "me", issuer = "ACME Corp", secret = b20,
            algorithm = OtpAlgorithm.SHA256, digits = 8, period = 60)
        val uri = OtpUri.build(acc)!!
        val p = OtpUri.parse(uri)
        assertEquals("me", p.label); assertEquals("ACME Corp", p.issuer)
        assertEquals(OtpAlgorithm.SHA256, p.algorithm); assertEquals(8, p.digits); assertEquals(60, p.period)
        assertEquals(acc.secret, p.secret)
    }

    @Test
    fun `roundtrip hotp counter`() {
        val acc = OtpAccount(id = "x", label = "mom", issuer = "Bank", secret = b20, type = OtpType.HOTP, counter = 42)
        val p = OtpUri.parse(OtpUri.build(acc)!!)
        assertEquals(OtpType.HOTP, p.type); assertEquals(42L, p.counter)
    }

    @Test
    fun `roundtrip steam`() {
        val acc = OtpAccount(id = "x", label = "me", issuer = "Steam", secret = b20, type = OtpType.STEAM, digits = 7)
        val p = OtpUri.parse(OtpUri.build(acc)!!)
        assertEquals(OtpType.STEAM, p.type); assertEquals(7, p.digits)
    }

    @Test
    fun `percent encoding roundtrip`() {
        val acc = OtpAccount(id = "x", label = "John Doe", issuer = "A&B/Co", secret = b20)
        val uri = OtpUri.build(acc)!!
        assertTrue(!uri.contains(" "), "URI 不应含裸空格")
        val p = OtpUri.parse(uri)
        assertEquals("John Doe", p.label); assertEquals("A&B/Co", p.issuer)
    }

    @Test
    fun `parse normalizes secret`() {
        val p = OtpUri.parse("otpauth://totp/X?secret=gezdgnbvg y3tqo jqgezdgnbvgy3tqo jq&issuer=Y")
        assertEquals(b20, p.secret, "小写+空格 secret 归一化（spec §5 手输规则同源）")
    }

    @Test
    fun `parse rejects malformed`() {
        assertThrows(IllegalArgumentException::class.java) { OtpUri.parse("https://example.com") }
        assertThrows(IllegalArgumentException::class.java) { OtpUri.parse("otpauth://sms/x?secret=$b20") }
        assertThrows(IllegalArgumentException::class.java) { OtpUri.parse("otpauth://totp/x") } // 无 secret
        assertThrows(IllegalArgumentException::class.java) { OtpUri.parse("otpauth://totp/x?secret=0ops-not-b32") }
        assertThrows(IllegalArgumentException::class.java) { OtpUri.parse("otpauth://totp/x?secret=$b20&digits=4") }
        assertThrows(IllegalArgumentException::class.java) { OtpUri.parse("otpauth://totp/x?secret=$b20&algorithm=md5") }
    }

    @Test
    fun `template has no uri`() {
        val acc = OtpAccount(id = "x", label = "tpl", secret = b20, type = OtpType.TEMPLATE, template = TemplateConfig(TemplateKind.URL))
        assertNull(OtpUri.build(acc))
    }
}
