package com.lrxstudio.forgeauth.core

import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * 助记词（Contracts.kt C-03 / spec D-17、O-02；lead 2026-12-03 裁决：
 * 采用**标准 BIP39 英文词表** + SHA-256 校验位，非自造编号词）。
 *
 * 用法与 BIP32 钱包 seed **无关**：
 *   12 词 → 128bit entropy + 4bit checksum（词表还原，抄错一个词当场检出）
 *   entropy → KEK = PBKDF2-HMAC-SHA256(entropy, salt="forgeauth-mnemonic-v1", 600k, 32B)
 *   KEK 解包裹 W-mn → DEK → 解密 vault.json
 * 恢复流程只要求本 App 自洽（O-02）。词表数据在 resources/bip39_english.txt（MIT，BIP-0039）。
 */
object Mnemonic {

    /** BIP39 标准 salt（C-03 锁定，勿改：改了老备份解不开） */
    private const val KEK_SALT = "forgeauth-mnemonic-v1"
    private const val KEK_ITERS = 600_000
    const val WORD_COUNT = 12 // 128bit entropy + 4bit checksum

    /** 2048 词表（懒加载，校验完整性） */
    val wordlist: List<String> by lazy { loadWordlist() }

    private fun loadWordlist(): List<String> {
        val stream = Mnemonic::class.java.classLoader?.getResourceAsStream("bip39_english.txt")
            ?: throw IllegalStateException("缺少助记词资源 bip39_english.txt（core/src/main/resources）")
        val words = stream.use { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readLines() }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (words.size != 2048 || words[0] != "abandon" || words[2047] != "zoo") {
            throw IllegalStateException("BIP39 词表损坏：应为 2048 词（abandon…zoo），实际 ${words.size} 词")
        }
        return words
    }

    /** 生成 12 词（熵源 SecureRandom，spec §5「12 词恢复主密钥」）。 */
    fun generate(): String = entropyToWords(Crypto.random(16))

    /**
     * entropy → 词组。[entropy] 长度限 BIP39 合法集 {16,20,24,28,32} 字节。
     * 规则（BIP-0039）：ENT 位 entropy + ENT/32 位 SHA-256 校验和，11bit 一词。
     */
    fun entropyToWords(entropy: ByteArray): String {
        val entBits = entropy.size * 8
        require(entBits in setOf(128, 160, 192, 224, 256)) {
            "entropy 长度必须为 16/20/24/28/32 字节，实际 ${entropy.size}"
        }
        val csBits = entBits / 32
        val checksum = Crypto.sha256(entropy)[0].toInt() and 0xFF
        val totalBits = entBits + csBits
        val sb = StringBuilder()
        var i = 0
        val list = wordlist
        while (i < totalBits) {
            var idx = 0
            for (b in 0 until 11) {
                val bitPos = i + b
                val bit = if (bitPos < entBits) {
                    (entropy[bitPos / 8].toInt() shr (7 - bitPos % 8)) and 1
                } else {
                    val csPos = bitPos - entBits // 0..csBits-1，高位在前
                    (checksum shr (7 - csPos)) and 1
                }
                idx = (idx shl 1) or bit
            }
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(list[idx])
            i += 11
        }
        return sb.toString()
    }

    /**
     * 词组 → entropy；校验失败（词数/词表/校验位不符）返回 null。
     * 大小写与多余空白容错（手输场景）。
     */
    fun wordsToEntropy(words: String): ByteArray? {
        val tokens = words.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty() || tokens.size % 3 != 0 || tokens.size !in setOf(12, 15, 18, 21, 24)) return null
        val list = wordlist
        val bits = ArrayList<Int>(tokens.size * 11)
        for (t in tokens) {
            val idx = list.indexOf(t)
            if (idx < 0) return null
            for (b in 10 downTo 0) bits.add((idx shr b) and 1)
        }
        val entBits = bits.size * 32 / 33
        val csBits = bits.size - entBits
        val entropy = ByteArray(entBits / 8)
        for (i in 0 until entBits) {
            if (bits[i] == 1) entropy[i / 8] = (entropy[i / 8].toInt() or (1 shl (7 - i % 8))).toByte()
        }
        val checksum = Crypto.sha256(entropy)[0].toInt() and 0xFF
        for (j in 0 until csBits) {
            val got = bits[entBits + j]
            val want = (checksum shr (7 - j)) and 1
            if (got != want) return null
        }
        return entropy
    }

    /** 词组是否可安全用于恢复（等价 wordsToEntropy != null）。 */
    fun validate(words: String): Boolean = wordsToEntropy(words) != null

    /** entropy → 32B KEK（C-03：PBKDF2-HMAC-SHA256, salt="forgeauth-mnemonic-v1", 600k）。 */
    fun kek(entropy: ByteArray): ByteArray {
        require(entropy.size in setOf(16, 20, 24, 28, 32)) {
            "entropy 长度必须为 16/20/24/28/32 字节，实际 ${entropy.size}"
        }
        return Crypto.pbkdf2Bytes(entropy, KEK_SALT.toByteArray(Charsets.UTF_8), KEK_ITERS, Crypto.KEY_LEN)
    }
}
