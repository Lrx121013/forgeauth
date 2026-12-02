package com.lrxstudio.forgeauth.core

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CryptoTest {

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test
    fun `aes-gcm roundtrip`() {
        val key = Crypto.sha256("master".toByteArray())
        val msg = "vault json payload ☃".toByteArray()
        val blob = Crypto.encryptGcm(key, msg)
        assertEquals(12 + msg.size + 16, blob.size, "布局应为 iv(12)||ct||tag(16)")
        assertArrayEquals(msg, Crypto.decryptGcm(key, blob))
        // 每次随机 IV
        assertTrue(!Crypto.encryptGcm(key, msg).contentEquals(blob))
    }

    @Test
    fun `aes-gcm tamper detection`() {
        val key = Crypto.random(32)
        val blob = Crypto.encryptGcm(key, ByteArray(40) { it.toByte() })
        blob[blob.size - 1] = (blob.last() + 1).toByte()
        val e = assertThrows(SecurityException::class.java) { Crypto.decryptGcm(key, blob) }
        assertTrue(e.message!!.contains("AES-GCM"))
        assertThrows(SecurityException::class.java) { Crypto.decryptGcm(Crypto.random(32), blob) }
        assertThrows(IllegalArgumentException::class.java) { Crypto.decryptGcm(key, ByteArray(20)) }
        assertThrows(IllegalArgumentException::class.java) { Crypto.encryptGcm(ByteArray(16), ByteArray(1)) }
    }

    // RFC 7914 §11 官方向量（PBKDF2-HMAC-SHA256, dkLen=32）
    @Test
    fun `pbkdf2 rfc7914 vectors`() {
        val salt = "salt".toByteArray()
        assertEquals(
            "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b",
            hex(Crypto.pbkdf2("password".toCharArray(), salt, 1)),
        )
        assertEquals(
            "ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43",
            hex(Crypto.pbkdf2("password".toCharArray(), salt, 2)),
        )
        assertEquals(
            "c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a",
            hex(Crypto.pbkdf2("password".toCharArray(), salt, 4096)),
        )
        // 600k 默认参数与参考实现一致性在 MnemonicTest.kek 中覆盖
    }

    @Test
    fun `pbkdf2 multiblock output`() {
        val k = Crypto.pbkdf2("password".toCharArray(), "salt".toByteArray(), 4096, 64)
        assertEquals(64, k.size)
        val first32 = Crypto.pbkdf2("password".toCharArray(), "salt".toByteArray(), 4096, 32)
        assertArrayEquals(first32, k.copyOfRange(0, 32), "多块前缀一致性")
    }

    @Test
    fun `sha256 and random`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            hex(Crypto.sha256("abc".toByteArray())),
        )
        assertEquals(32, Crypto.sha256(ByteArray(0)).size)
        assertEquals(16, Crypto.random(16).size)
        assertThrows(IllegalArgumentException::class.java) { Crypto.random(-1) }
    }

    @Test
    fun `dek envelope helpers`() {
        val entropy = ByteArray(16) { (it * 7 + 1).toByte() }
        val kek = Crypto.pbkdf2Bytes(entropy, "forgeauth-mnemonic-v1".toByteArray(), 4096, 32)
        val dek = Crypto.random(32)
        val wmn = Crypto.wrapDekKek(kek, dek)
        assertArrayEquals(dek, Crypto.unwrapDekKek(kek, wmn))
        val wrongKek = Crypto.pbkdf2Bytes(ByteArray(16), "forgeauth-mnemonic-v1".toByteArray(), 4096, 32)
        assertNull(Crypto.unwrapDekKek(wrongKek, wmn), "KEK 不符应返回 null")
        assertNull(Crypto.unwrapDekKek(kek, ByteArray(5)), "截断 blob 应返回 null")
    }
}
