package com.lrxstudio.forgeauth.core

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MnemonicTest {

    @Test
    fun `wordlist integrity`() {
        assertEquals(2048, Mnemonic.wordlist.size)
        assertEquals("abandon", Mnemonic.wordlist.first())
        assertEquals("zoo", Mnemonic.wordlist.last())
        assertEquals(2048, Mnemonic.wordlist.toSet().size, "词必须唯一")
    }

    // BIP-0039 官方 English test vectors（12 词行，python 用本词表交叉验证）
    @Test
    fun `bip39 official vectors`() {
        val cases = listOf(
            ByteArray(16) to "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about",
            ByteArray(16) { 0x7f } to "legal winner thank year wave sausage worth useful legal winner thank yellow",
            ByteArray(16) { 0x80.toByte() } to "letter advice cage absurd amount doctor acoustic avoid letter advice cage above",
            ByteArray(16) { 0xff.toByte() } to "zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo wrong",
        )
        for ((ent, phrase) in cases) {
            assertEquals(phrase, Mnemonic.entropyToWords(ent))
            assertArrayEquals(ent, Mnemonic.wordsToEntropy(phrase))
        }
    }

    @Test
    fun `checksum detects mistyped word`() {
        val phrase = Mnemonic.generate()
        assertTrue(Mnemonic.validate(phrase))
        val words = phrase.split(" ").toMutableList()
        // 任意改一个词 → 校验位大概率不符（1/2048 概率恰好合法，用固定向量保证确定性）
        val fixed = "legal winner thank year wave sausage worth useful legal winner thank yellow"
        assertNull(Mnemonic.wordsToEntropy(fixed.replace("winner", "wine")))
        assertNull(Mnemonic.wordsToEntropy(fixed.replace("yellow", "zoo")))
        // 词数非法
        assertNull(Mnemonic.wordsToEntropy("abandon abandon abandon"))
        assertNull(Mnemonic.wordsToEntropy("abandon ".repeat(11)))
        assertNull(Mnemonic.wordsToEntropy("notaword " + fixed.split(" ").drop(1).joinToString(" ")))
    }

    @Test
    fun `case and whitespace tolerant input`() {
        val e = ByteArray(16)
        assertArrayEquals(e, Mnemonic.wordsToEntropy("  ABANDON abandon\tAbandon ABANDON abandon abandon abandon abandon abandon abandon abandon About\n"))
    }

    @Test
    fun `generate roundtrip 12 words`() {
        repeat(20) {
            val p = Mnemonic.generate()
            assertEquals(12, p.split(" ").size)
            val ent = Mnemonic.wordsToEntropy(p) ?: error("自产词组应合法")
            assertEquals(16, ent.size)
            assertEquals(p, Mnemonic.entropyToWords(ent), "确定性还原")
        }
    }

    // C-03 锁定参数：PBKDF2-HMAC-SHA256(entropy, "forgeauth-mnemonic-v1", 600k, 32B)
    @Test
    fun `kek derivation vector`() {
        val hex = Mnemonic.kek(ByteArray(16)).joinToString("") { "%02x".format(it) }
        assertEquals("cdd0188461a780883513bea3d756f66374c4a808ab352faf91ab03c5bfdeee1d", hex)
    }

    @Test
    fun `full recovery path mnemonic to dek`() {
        val dek = Crypto.random(32)
        val phrase = Mnemonic.generate()
        val wmn = Crypto.wrapDekKek(Mnemonic.kek(Mnemonic.wordsToEntropy(phrase)!!), dek)
        // 恢复侧
        val recovered = Mnemonic.wordsToEntropy(phrase)?.let { Crypto.unwrapDekKek(Mnemonic.kek(it), wmn) }
        assertArrayEquals(dek, recovered)
        // 抄错一个词 → KEK 不同 → 解不开（spec §5 重置双轨的可检出性）
        val typo = phrase.split(" ").toMutableList().also { it[0] = if (it[0] == "zoo") "abandon" else "zoo" }.joinToString(" ")
        assertFalse(Mnemonic.validate(typo) && Crypto.unwrapDekKek(Mnemonic.kek(Mnemonic.wordsToEntropy(typo)!!), wmn) != null)
    }
}
