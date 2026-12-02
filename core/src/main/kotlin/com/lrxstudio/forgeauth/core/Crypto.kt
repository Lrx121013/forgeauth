package com.lrxstudio.forgeauth.core

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.crypto.spec.IvParameterSpec

/**
 * 纯 JCE 软件密码原语（Contracts.kt C-03：core 只管 KEK 派生与软件 AES-GCM；
 * Android Keystore 包裹在 data 层，经 KeyProvider 接口对接，core 不 import android.*）。
 *
 * AES-256-GCM 布局统一为 `iv(12B) || ciphertext || tag(16B)`。
 * PBKDF2-HMAC-SHA256 为内核手写循环（JCE SecretKeyFactory 拒绝 <8B salt，
 * 手写版保证 RFC 7914 官方向量可单测），迭代默认 600k（spec A-02）。
 */
object Crypto {

    const val GCM_IV_LEN = 12
    const val GCM_TAG_BITS = 128
    const val KEY_LEN = 32
    const val PBKDF2_ITERATIONS = 600_000

    private val secureRandom = SecureRandom()

    /** 加密：随机 12B IV 前置，输出 iv||ct||tag */
    fun encryptGcm(key: ByteArray, plain: ByteArray): ByteArray {
        requireKey(key)
        val iv = random(GCM_IV_LEN)
        return iv + gcm(CipherMode.ENCRYPT, key, iv, plain)
    }

    /** 解密：输入 iv(12)||ct||tag。密钥错/数据损坏抛 SecurityException。 */
    fun decryptGcm(key: ByteArray, blob: ByteArray): ByteArray {
        requireKey(key)
        if (blob.size < GCM_IV_LEN + 16) {
            throw IllegalArgumentException("GCM 数据过短（至少需 ${GCM_IV_LEN}B IV + 16B tag）")
        }
        val iv = blob.copyOfRange(0, GCM_IV_LEN)
        val body = blob.copyOfRange(GCM_IV_LEN, blob.size)
        return gcm(CipherMode.DECRYPT, key, iv, body)
    }

    private enum class CipherMode { ENCRYPT, DECRYPT }

    private fun gcm(mode: CipherMode, key: ByteArray, iv: ByteArray, input: ByteArray): ByteArray {
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        val spec = GCMParameterSpec(GCM_TAG_BITS, iv)
        cipher.init(
            when (mode) {
                CipherMode.ENCRYPT -> javax.crypto.Cipher.ENCRYPT_MODE
                CipherMode.DECRYPT -> javax.crypto.Cipher.DECRYPT_MODE
            },
            SecretKeySpec(key, "AES"),
            spec,
        )
        return try {
            cipher.doFinal(input)
        } catch (e: javax.crypto.AEADBadTagException) {
            throw SecurityException("AES-GCM 校验失败：密钥错误、IV 篡改或数据损坏", e)
        } catch (e: java.security.GeneralSecurityException) {
            throw SecurityException("AES-GCM 运算失败：${e.message}", e)
        }
    }

    private fun requireKey(key: ByteArray) {
        require(key.size == KEY_LEN) { "AES-256 密钥必须为 $KEY_LEN 字节，实际 ${key.size}" }
    }

    /**
     * PBKDF2-HMAC-SHA256（RFC 8018）。口令按 UTF-8 编码为字节。
     * [iters] 默认 600k（spec A-02）；测试可显式传小值。
     */
    fun pbkdf2(pw: CharArray, salt: ByteArray, iters: Int = PBKDF2_ITERATIONS, len: Int = KEY_LEN): ByteArray =
        pbkdf2Bytes(String(pw).toByteArray(Charsets.UTF_8), salt, iters, len)

    /** 字节口令版（KEK 派生用，避免 char 编码歧义；Contracts 之外的追加重载）。 */
    fun pbkdf2Bytes(pw: ByteArray, salt: ByteArray, iters: Int = PBKDF2_ITERATIONS, len: Int = KEY_LEN): ByteArray {
        require(iters >= 1) { "PBKDF2 迭代次数必须 ≥1" }
        require(len in 1..Int.MAX_VALUE / 8) { "PBKDF2 输出长度非法" }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(pw, "HmacSHA256"))
        val hLen = mac.macLength // 32
        val blocks = (len + hLen - 1) / hLen
        val out = ByteArray(blocks * hLen)
        for (block in 1..blocks) {
            // U1 = PRF(P, S || INT_32_BE(blockNum))
            mac.update(salt)
            mac.update(byteArrayOf(
                (block ushr 24 and 0xFF).toByte(),
                (block ushr 16 and 0xFF).toByte(),
                (block ushr 8 and 0xFF).toByte(),
                (block and 0xFF).toByte(),
            ))
            var u = mac.doFinal()
            val t = u.copyOf()
            for (i in 2..iters) {
                u = mac.doFinal(u)
                for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            System.arraycopy(t, 0, out, (block - 1) * hLen, hLen)
        }
        return out.copyOf(len)
    }

    fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)

    /** md5 hex（小写），TEMPLATE/md5 用 */
    fun md5Hex(b: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }

    fun random(n: Int): ByteArray {
        require(n >= 0) { "随机长度不能为负" }
        return ByteArray(n).also { secureRandom.nextBytes(it) }
    }

    // ── DEK 信封便捷函数（C-03：软件侧 W-mn 的加/解）────────────────
    /** W-mn = AES-GCM(KEK, DEK)，供 data 层助记词路径使用 */
    fun wrapDekKek(kek: ByteArray, dek: ByteArray): ByteArray = encryptGcm(kek, dek)

    /** 解 W-mn；KEK 不符（词表抄错等）返回 null，不抛异常 */
    fun unwrapDekKek(kek: ByteArray, blob: ByteArray): ByteArray? = try {
        decryptGcm(kek, blob)
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
