package com.lrxstudio.forgeauth.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BackupTest {

    private fun fixture(name: String): ByteArray =
        javaClass.getResourceAsStream("/fixtures/$name").use {
            checkNotNull(it) { "缺少 fixture: $name" }.readBytes()
        }

    private val raw20 = "12345678901234567890".toByteArray()
    private val raw16 = "1234567890123456".toByteArray()
    private val b20 = Base32.encode(raw20, padded = false)

    // ── 嗅探 ────────────────────────────────────────────────────────────
    @Test
    fun `detect formats`() {
        assertEquals("aegis", Backup.detect(fixture("aegis-plain.json")))
        assertEquals("andotp", Backup.detect(fixture("andotp.json")))
        assertEquals("2fas", Backup.detect(fixture("twofas.json")))
        assertEquals("uri-list", Backup.detect(fixture("uri-list.txt")))
        assertEquals("google-restore", Backup.detect(fixture("google-restore.bin")))
        assertEquals("google-restore", Backup.detect(fixture("google-restore-uri.txt")))
        assertEquals("unknown", Backup.detect(ByteArray(0)))
        assertEquals("unknown", Backup.detect("random text".toByteArray()))
        // 自有两种
        val vault = VaultData(accounts = listOf(OtpAccount(id = "x", label = "a", secret = b20)))
        assertEquals("forgeauth", Backup.detect(Backup.encode(vault, "pw!".toCharArray(), false)))
        assertEquals("forgeauth", Backup.detect(Backup.encode(vault, null, true)))
    }

    // ── Aegis ───────────────────────────────────────────────────────────
    @Test
    fun `aegis plain parse`() {
        val v = Backup.parseForeign(fixture("aegis-plain.json"), "aegis", null)
        assertEquals(3, v.accounts.size)
        val (totp, hotp, steam) = v.accounts
        assertEquals(OtpType.TOTP, totp.type); assertEquals("GitHub", totp.issuer); assertEquals("octocat", totp.label)
        assertEquals(b20, totp.secret, "base64 secret 应还原为 Base32")
        assertEquals(OtpType.HOTP, hotp.type); assertEquals(11L, hotp.counter)
        assertEquals(Base32.encode(raw16, false), hotp.secret)
        assertEquals(OtpType.STEAM, steam.type); assertEquals(7, steam.digits)
        // 生成的账户可直接产码
        assertRegex("""[0-9]{6}""", Otp.currentCode(totp, 59_000))
    }

    private fun assertRegex(re: String, s: String) =
        assertTrue(Regex(re).matches(s), "'$s' 应匹配 $re")

    @Test
    fun `aegis encrypted pbkdf2 parse`() {
        // 构造加密 Aegis：db = b64(iv||ct||tag)，header 带 salt/pbkdf2 params
        val plainDb = """{"entries":[{"type":"totp","name":"me","issuer":"X","details":{"algo":"SHA1","digits":6,"period":30,"secret":"${java.util.Base64.getEncoder().encodeToString(raw20)}"}}]}"""
        val salt = ByteArray(16) { (it + 1).toByte() }
        val key = Crypto.pbkdf2("test-pass".toCharArray(), salt, 4096, 32)
        val blob = Crypto.encryptGcm(key, plainDb.toByteArray())
        val doc = buildJsonObject {
            put("version", 1)
            put("header", buildJsonObject {
                put("uuid", "u"); put("name", "n")
                put("salt", java.util.Base64.getEncoder().encodeToString(salt))
                put("params", buildJsonObject { put("id", "pbkdf2"); put("iterations", 4096) })
                put("encrypted", true)
            })
            put("db", java.util.Base64.getEncoder().encodeToString(blob))
        }
        val bytes = doc.toString().toByteArray()
        assertEquals("aegis", Backup.detect(bytes))
        val v = Backup.parseForeign(bytes, "aegis", "test-pass".toCharArray())
        assertEquals(b20, v.accounts.single().secret)
        assertThrows(IllegalArgumentException::class.java) {
            Backup.parseForeign(bytes, "aegis", "wrong".toCharArray())
        }
    }

    @Test
    fun `aegis argon2id reports unsupported readably`() {
        val doc = buildJsonObject {
            put("version", 1)
            put("header", buildJsonObject {
                put("salt", java.util.Base64.getEncoder().encodeToString(ByteArray(16)))
                put("params", buildJsonObject { put("id", "argon2id") })
                put("encrypted", true)
            })
            put("db", "AAAA")
        }
        val e = assertThrows(UnsupportedOperationException::class.java) {
            Backup.parseForeign(doc.toString().toByteArray(), "aegis", "pw".toCharArray())
        }
        assertTrue(e.message!!.contains("Argon2"))
    }

    // ── andOTP / 2FAS ──────────────────────────────────────────────────
    @Test
    fun `andotp parse`() {
        val v = Backup.parseForeign(fixture("andotp.json"), "andotp", null)
        assertEquals(3, v.accounts.size)
        val totp = v.accounts[0]
        assertEquals("JBSWY3DPEHPK3PXP", totp.secret); assertEquals("GitHub", totp.issuer)
        val hotp = v.accounts[1]
        assertEquals(OtpType.HOTP, hotp.type); assertEquals(42L, hotp.counter)
        assertEquals(OtpAlgorithm.SHA256, hotp.algorithm); assertEquals(7, hotp.digits)
        assertEquals(OtpType.STEAM, v.accounts[2].type); assertEquals(b20, v.accounts[2].secret)
    }

    @Test
    fun `twofas parse`() {
        val v = Backup.parseForeign(fixture("twofas.json"), "2fas", null)
        assertEquals(2, v.accounts.size)
        assertEquals("GitHub", v.accounts[0].label)
        assertEquals(OtpType.TOTP, v.accounts[0].type)
        assertEquals(3L, v.accounts[1].counter); assertEquals(OtpType.HOTP, v.accounts[1].type)
    }

    // ── FreeOTP（JSON items + URI 退化）────────────────────────────────
    @Test
    fun `freeotp parse`() {
        val doc = """{"version":1,"data":{"items":[
            {"otpauth-uri":"otpauth://totp/GitHub:octocat?secret=$b20&issuer=GitHub"},
            {"label":"mom","issuer":"Bank","secret":"JBSWY3DPEHPK3PXP","type":"totp","algorithm":"sha1","digits":6,"period":30}
        ]}}"""
        val v = Backup.parseForeign(doc.toByteArray(), "freeotp", null)
        assertEquals(2, v.accounts.size)
        assertEquals("octocat", v.accounts[0].label); assertEquals("GitHub", v.accounts[0].issuer)
        assertEquals("JBSWY3DPEHPK3PXP", v.accounts[1].secret); assertEquals("Bank", v.accounts[1].issuer)
    }

    // ── Google 迁移码 ──────────────────────────────────────────────────
    @Test
    fun `google restore raw protobuf`() {
        val v = Backup.parseForeign(fixture("google-restore.bin"), "google-restore", null)
        assertEquals(3, v.accounts.size)
        val gh = v.accounts[0]
        assertEquals("GitHub", gh.issuer); assertEquals("octocat", gh.label)
        assertEquals(b20, gh.secret); assertEquals(OtpType.TOTP, gh.type)
        assertEquals(OtpAlgorithm.SHA256, v.accounts[1].algorithm, "algo=2 → SHA256")
        assertEquals(8, v.accounts[1].digits)
        val hotp = v.accounts[2]
        assertEquals(OtpType.HOTP, hotp.type); assertEquals(7L, hotp.counter)
        assertEquals(Base32.encode("ABCDEFGHIJKLMNOP".toByteArray(), false), hotp.secret)
    }

    @Test
    fun `google restore uri with xor migration key`() {
        val v = Backup.parseForeign(fixture("google-restore-uri.txt"), "google-restore", null)
        assertEquals(3, v.accounts.size)
        assertEquals(b20, v.accounts[0].secret, "XOR 'migration' 混淆应被还原")
    }

    @Test
    fun `google restore encode-parse roundtrip`() {
        val accounts = listOf(
            OtpAccount(id = "1", label = "a@b", issuer = "Iss", secret = b20, type = OtpType.TOTP),
            OtpAccount(id = "2", label = "c", issuer = "Hot", secret = b20, type = OtpType.HOTP, counter = 99, algorithm = OtpAlgorithm.SHA512, digits = 8),
        )
        for (xor in listOf(false, true)) {
            val bytes = Backup.encodeGoogleRestoreProto(accounts, xor)
            assertEquals("google-restore", Backup.detect(bytes))
            val v = Backup.parseForeign(bytes, "google-restore", null)
            assertEquals(2, v.accounts.size)
            assertEquals(b20, v.accounts[0].secret)
            assertEquals(99L, v.accounts[1].counter)
            assertEquals(OtpAlgorithm.SHA512, v.accounts[1].algorithm)
        }
    }

    // ── URI 列表 ────────────────────────────────────────────────────────
    @Test
    fun `uri list parse`() {
        val v = Backup.parseForeign(fixture("uri-list.txt"), "uri-list", null)
        assertEquals(2, v.accounts.size)
        assertEquals("octocat", v.accounts[0].label)
        assertEquals(7L, v.accounts[1].counter)
        assertEquals(OtpAlgorithm.SHA512, v.accounts[1].algorithm)
        assertEquals(8, v.accounts[1].digits)
    }

    // ── 自有备份格式 ───────────────────────────────────────────────────
    private val sampleVault = VaultData(
        schema = 1,
        accounts = listOf(
            OtpAccount(id = "A", label = "octocat", issuer = "GitHub", secret = b20),
            OtpAccount(id = "B", label = "mom", issuer = "Bank", secret = "JBSWY3DPEHPK3PXP", type = OtpType.HOTP, counter = 3),
            OtpAccount(id = "C", label = "dec", secret = b20, deletedAt = 123),
            OtpAccount(id = "D", label = "tpl", secret = b20, type = OtpType.TEMPLATE, template = TemplateConfig(TemplateKind.URL)),
        ),
        groups = listOf(VaultGroup("g1", "工作")),
    )

    @Test
    fun `forgeauth encrypted roundtrip`() {
        val bytes = Backup.encode(sampleVault, "s3cret-口令".toCharArray(), false)
        val text = String(bytes, Charsets.UTF_8)
        assertTrue(text.contains("\"magic\":\"forgeauth-backup\"") || text.contains("\"magic\": \"forgeauth-backup\""))
        assertFalse(text.contains(b20), "密文不得泄漏 secret")
        assertFalse(text.contains("octocat"), "密文不得泄漏 label")
        val v = Backup.decode(bytes, "s3cret-口令".toCharArray())
        assertEquals(sampleVault.accounts, v.accounts)
        assertEquals(sampleVault.groups, v.groups)
        assertTrue(v.updatedAt > 0)
        assertThrows(SecurityException::class.java) { Backup.decode(bytes, "wrong".toCharArray()) }
        assertThrows(IllegalArgumentException::class.java) { Backup.decode(bytes, null) }
    }

    @Test
    fun `forgeauth plaintext roundtrip`() {
        val bytes = Backup.encode(sampleVault, null, true)
        assertTrue(String(bytes).trimStart().startsWith("["), "明文导出应为 JSON 数组（任务书）")
        val v = Backup.decode(bytes, null)
        assertEquals(sampleVault.accounts, v.accounts)
        // parseForeign 的 forgeauth 分支等价
        assertEquals(sampleVault.accounts, Backup.parseForeign(bytes, "forgeauth", null).accounts)
    }

    @Test
    fun `uri batch export skips template and deleted`() {
        val all = Backup.toOtpauthUris(sampleVault, null)
        val lines = all.lines().filter { it.isNotBlank() }
        assertEquals(2, lines.size, "C(回收站)/D(TEMPLATE) 不导出")
        val filtered = Backup.toOtpauthUris(sampleVault, listOf("A")).lines().filter { it.isNotBlank() }
        assertEquals(1, filtered.size)
        assertTrue(filtered[0].startsWith("otpauth://totp/"))
    }

    @Test
    fun `decode rejects foreign silently`() {
        // 其他格式误喂 decode 必须报可读错误，不能空结果蒙混
        val e = assertThrows(Exception::class.java) { Backup.decode(fixture("twofas.json"), null) }
        assertTrue((e.message ?: "").isNotEmpty())
    }
}
