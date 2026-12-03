package com.lrxstudio.forgeauth.core

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Base32Test {

    // RFC 4648 §10 官方向量（python base64.b32encode 交叉验证）
    @Test
    fun `rfc4648 vectors`() {
        assertEquals("", Base32.encode(ByteArray(0)))
        assertEquals("MY======", Base32.encode("f".toByteArray()))
        assertEquals("MZXQ====", Base32.encode("fo".toByteArray()))
        assertEquals("MZXW6===", Base32.encode("foo".toByteArray()))
        assertEquals("MZXW6YQ=", Base32.encode("foob".toByteArray()))
        assertEquals("MZXW6YTB", Base32.encode("fooba".toByteArray()))
        assertEquals("MZXW6YTBOI======", Base32.encode("foobar".toByteArray()))
        val decodes = listOf(
            "" to ByteArray(0),
            "MY======" to "f".toByteArray(),
            "MZXQ====" to "fo".toByteArray(),
            "MZXW6===" to "foo".toByteArray(),
            "MZXW6YQ=" to "foob".toByteArray(),
            "MZXW6YTB" to "fooba".toByteArray(),
            "MZXW6YTBOI======" to "foobar".toByteArray(),
        )
        for ((s, b) in decodes) {
            assertArrayEquals(b, Base32.decode(s), "decode($s)")
        }
    }

    @Test
    fun `rfc6238 seed to base32`() {
        assertEquals(
            "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ",
            Base32.encode("12345678901234567890".toByteArray(), padded = false),
        )
    }

    @Test
    fun `lenient parsing`() {
        val canonical = "JBSWY3DPEHPK3PXP"
        val want = Base32.decode(canonical)
        assertArrayEquals(want, Base32.decode("jbswy3dpe hpk3pxp"), "空格+小写")
        assertArrayEquals(want, Base32.decode("JBSW-Y3DP-EHPK-3PXP"), "连字符")
        assertArrayEquals(want, Base32.decode("jbswy3dp\tehpk3pxp"), "制表")
        assertArrayEquals(want, Base32.decode("JBSWY3DPEHPK3PXP========"), "多余 padding")
    }

    @Test
    fun `invalid inputs throw readable errors`() {
        // 注：decode("")==空 是与 encode 对称的既定行为（rfc4648 vectors 锁住），
        // 空 secret 的业务非法性由 OtpUri.parse「缺少/空 secret」路径把关（OtpUriTest 覆盖）。
        for (bad in listOf("!!!", "JBSWY3DPEHPK3PX1", "JBSWY3DPEHPK3PX0")) {
            val e = assertThrows(IllegalArgumentException::class.java) { Base32.decode(bad) }
            assertTrue(e.message!!.isNotBlank(), "消息应可读")
        }
    }

    @Test
    fun `valid partial group lengths`() {
        // 1B→2c, 2B→4c, 3B→5c, 4B→7c, 5B→8c 全部可解（padding 可选）
        for (n in intArrayOf(1, 2, 3, 4, 5)) {
            val data = ByteArray(n) { (it * 37 + 11).toByte() }
            val enc = Base32.encode(data, padded = false)
            assertArrayEquals(data, Base32.decode(enc))
        }
        assertThrows(IllegalArgumentException::class.java) { Base32.decode("A") }   // 1 字符残组
        assertThrows(IllegalArgumentException::class.java) { Base32.decode("ABC") } // 3 字符残组
        assertThrows(IllegalArgumentException::class.java) { Base32.decode("ABCDEF") } // 6 字符残组
    }

    @Test
    fun `roundtrip random`() {
        val rnd = java.util.Random(42)
        repeat(200) {
            val data = ByteArray(rnd.nextInt(34))
            rnd.nextBytes(data)
            assertArrayEquals(data, Base32.decode(Base32.encode(data)))
        }
        assertTrue(Base32.isValid("KRSXG5A="))
        assertFalse(Base32.isValid("KRSXG5=A9")) // '9' 不在字母表
    }
}
