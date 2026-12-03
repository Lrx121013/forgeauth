package com.lrxstudio.forgeauth.core

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

/**
 * 备份/导入（spec D-09、A-06；Contracts.kt object Backup）。
 *
 * 自有格式：
 *  - 加密：JSON 对象 {magic:"forgeauth-backup", schema:1,
 *    kdf:{type:"pbkdf2-sha256",iterations,salt(b64)}, iv(b64), data(b64=ct||tag)}
 *  - 明文（plaintext=true）：直接导出账户 JSON 数组（OtpAccount 字段；
 *    用户确认警告由上层处理，spec §5/任务书）。
 * 外部格式（只读解析，[parseForeign]）：Aegis 明文/加密（PBKDF2 KDF；
 * Argon2id 需上层引库，core 抛可读异常）、andOTP、2FAS、FreeOTP(JSON/URI 混合)、
 * Google otpauth-migration://（最小 protobuf + XOR "migration" 混淆）。
 * 嗅探：[detect]，按 magic/结构判定。
 */
object Backup {

    const val MAGIC = "forgeauth-backup"
    const val SCHEMA = 1

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    // ── 自有格式 ───────────────────────────────────────────────

    /** 导出。[plaintext]=true 时无视 pw，明文 JSON 数组。 */
    fun encode(vault: VaultData, pw: CharArray?, plaintext: Boolean): ByteArray {
        val stamped = vault.copy(updatedAt = System.currentTimeMillis())
        if (plaintext) {
            return json.encodeToString(ListSerializer(OtpAccount.serializer()), stamped.accounts)
                .toByteArray(Charsets.UTF_8)
        }
        require(pw != null && pw.isNotEmpty()) { "加密备份必须提供非空口令" }
        val salt = Crypto.random(16)
        val iv = Crypto.random(12)
        val key = Crypto.pbkdf2(pw, salt, Crypto.PBKDF2_ITERATIONS, Crypto.KEY_LEN)
        val plain = json.encodeToString(VaultData.serializer(), stamped).toByteArray(Charsets.UTF_8)
        val blob = Crypto.encryptGcm(key, plain) // iv||ct||tag
        val obj = JsonObject(
            linkedMapOf(
                "magic" to JsonPrimitive(MAGIC),
                "schema" to JsonPrimitive(SCHEMA),
                "kdf" to JsonObject(
                    linkedMapOf(
                        "type" to JsonPrimitive("pbkdf2-sha256"),
                        "iterations" to JsonPrimitive(Crypto.PBKDF2_ITERATIONS),
                        "salt" to JsonPrimitive(b64(salt)),
                    )
                ),
                "iv" to JsonPrimitive(b64(blob.copyOfRange(0, Crypto.GCM_IV_LEN))),
                "data" to JsonPrimitive(b64(blob.copyOfRange(Crypto.GCM_IV_LEN, blob.size))),
            )
        )
        return obj.toString().toByteArray(Charsets.UTF_8)
    }

    /** 导入自有格式（加密/明文数组自动识别）。 */
    fun decode(bytes: ByteArray, pw: CharArray?): VaultData {
        val root = parseJson(bytes, "ForgeAuth 备份")
        return when {
            root is JsonArray -> VaultData(
                schema = SCHEMA,
                accounts = json.decodeFromJsonElement(ListSerializer(OtpAccount.serializer()), root),
            )
            root is JsonObject -> {
                require(str(root, "magic") == MAGIC) { "不是 ForgeAuth 备份（magic 缺失）" }
                val vaultEl = root["vault"]
                if (vaultEl is JsonObject) return json.decodeFromJsonElement(VaultData.serializer(), vaultEl)
                val dataEl = root["data"]
                if (dataEl == null) {
                    // 无 data 的旧式明文对象（兼容读取）
                    val accounts = root["accounts"]
                    return VaultData(
                        SCHEMA,
                        if (accounts is JsonArray) json.decodeFromJsonElement(ListSerializer(OtpAccount.serializer()), accounts) else emptyList(),
                        if (root["groups"] is JsonArray) json.decodeFromJsonElement(ListSerializer(VaultGroup.serializer()), root["groups"]!!) else emptyList(),
                        longOf(root, "updatedAt") ?: 0L,
                    )
                }
                require(pw != null && pw.isNotEmpty()) { "此备份已加密，需要提供口令" }
                val ivEl = str(root, "iv") ?: throw IllegalArgumentException("备份缺少 iv 字段")
                val kdf = root["kdf"] as? JsonObject ?: throw IllegalArgumentException("备份缺少 kdf 字段")
                require(str(kdf, "type") == "pbkdf2-sha256") { "不支持的 KDF：${str(kdf, "type")}" }
                val iters = kdf["iterations"]?.jsonPrimitive?.intOrNull ?: Crypto.PBKDF2_ITERATIONS
                val salt = ub64(str(kdf, "salt") ?: throw IllegalArgumentException("备份缺少 kdf.salt"), "kdf.salt")
                val key = Crypto.pbkdf2(pw, salt, iters, Crypto.KEY_LEN)
                val blob = ub64(ivEl, "iv") + ub64(dataEl.jsonPrimitive.contentOrNull ?: throw IllegalArgumentException("data 非字符串"), "data")
                val plain = Crypto.decryptGcm(key, blob)
                json.decodeFromString(VaultData.serializer(), String(plain, Charsets.UTF_8))
            }
            else -> throw IllegalArgumentException("ForgeAuth 备份结构无法识别")
        }
    }

    // ── 嗅探 ───────────────────────────────────────────────────

    /**
     * 返回 forgeauth|aegis|andotp|2fas|freeotp|google-restore|uri-list|unknown。
     */
    fun detect(bytes: ByteArray): String {
        if (bytes.isEmpty()) return "unknown"
        val head = String(bytes.copyOfRange(0, minOf(bytes.size, 4096)), Charsets.UTF_8).trimStart()
        when {
            head.startsWith("otpauth-migration://", true) || head.contains("otpauth-migration://", true) -> return "google-restore"
            !head.startsWith("{") && !head.startsWith("[") -> {
                if (head.contains("otpauth://")) return "uri-list"
                val b0 = bytes[0].toInt() and 0xFF
                // protobuf 顶层 field1=0x0A；XOR 'migration' 混淆后首字节=0x0A^0x6D=0x67
                if (b0 == 0x0A || (b0 xor 0x6D) == 0x0A) return "google-restore"
                return "unknown"
            }
        }
        val root = try {
            json.parseToJsonElement(String(bytes, Charsets.UTF_8))
        } catch (_: Exception) {
            return if (head.contains("otpauth://")) "uri-list" else "unknown"
        }
        return detectJson(root)
    }

    private fun detectJson(root: JsonElement): String = when (root) {
        is JsonObject -> when {
            str(root, "magic") == MAGIC -> "forgeauth"
            root["header"] is JsonObject && (root["db"] != null) -> "aegis"
            root["db"] is JsonObject -> "aegis"
            root["entries"] is JsonArray ->
                if ((root["entries"] as JsonArray).firstOrNull()?.let { it is JsonObject && it["details"] is JsonObject } == true) "aegis" else "andotp"
            root["services"] is JsonArray -> "2fas"
            root["schemaVersion"] != null -> "2fas"
            root["data"] is JsonObject && ((root["data"] as JsonObject)["items"] is JsonArray) -> "freeotp"
            root["totps"] is JsonArray || root["otpauth"] != null -> "freeotp" // FreeOTP 变体
            root["accounts"] is JsonArray -> "forgeauth"
            else -> "unknown"
        }
        is JsonArray -> {
            val first = root.firstOrNull()
            if (first is JsonObject) when {
                first["decoyVisible"] != null || first["template"] != null || first["copyCount"] != null -> "forgeauth"
                first["secret"] != null && (first["type"] != null || first["issuer"] != null || first["label"] != null) -> "andotp"
                else -> "unknown"
            } else "unknown"
        }
        else -> "unknown"
    }

    // ── 外部格式解析 ───────────────────────────────────────────

    /** [format] 取自 [detect]；aegis 加密需 [pw]。 */
    fun parseForeign(bytes: ByteArray, format: String, pw: CharArray?): VaultData = when (format) {
        "aegis" -> parseAegis(bytes, pw)
        "andotp" -> parseAndOtp(bytes)
        "2fas" -> parse2Fas(bytes)
        "freeotp" -> parseFreeOtp(bytes)
        "google-restore" -> parseGoogleRestore(bytes)
        "uri-list" -> parseUriList(bytes)
        "forgeauth" -> decode(bytes, pw)
        else -> throw IllegalArgumentException("未知备份格式 '$format'")
    }

    /** Aegis：明文 {"header":..,"db":{"entries":[..]}} 或加密 {"header":{salt,params},"db":"b64"}。 */
    private fun parseAegis(bytes: ByteArray, pw: CharArray?): VaultData {
        val root = parseJson(bytes, "Aegis") as? JsonObject
            ?: throw IllegalArgumentException("Aegis 备份应为 JSON 对象")
        val db: JsonObject
        val dbEl = root["db"]
        when {
            dbEl is JsonObject -> db = dbEl
            dbEl is JsonPrimitive && dbEl.isString -> db = decryptAegis(root, ub64(dbEl.contentOrNull ?: "", "db"), pw)
            root["entries"] is JsonArray -> db = root // 旧版平铺
            else -> throw IllegalArgumentException("Aegis 结构无法识别")
        }
        val entries = db["entries"] as? JsonArray ?: throw IllegalArgumentException("Aegis 缺少 entries")
        val accounts = entries.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val type = str(o, "type")?.lowercase() ?: return@mapNotNull null
            val details = o["details"] as? JsonObject
            val secretB64 = str(details, "secret") ?: str(o, "secret") ?: return@mapNotNull null
            val acc = baseAccount(secretB64OrBase32(secretB64))
            when (type) {
                "totp" -> acc.copy(
                    type = OtpType.TOTP,
                    algorithm = algoOf(str(details, "algo")) ?: OtpAlgorithm.SHA1,
                    digits = intOf(details, "digits") ?: 6,
                    period = intOf(details, "period") ?: 30,
                )
                "hotp" -> acc.copy(
                    type = OtpType.HOTP,
                    algorithm = algoOf(str(details, "algo")) ?: OtpAlgorithm.SHA1,
                    digits = intOf(details, "digits") ?: 6,
                    counter = longOf(details, "counter") ?: 0,
                )
                "steam" -> acc.copy(type = OtpType.STEAM, digits = 7)
                else -> null
            }?.let {
                val name = str(o, "name") ?: ""
                val issuer = str(o, "issuer") ?: str(o["icon"] as? JsonObject, "issuer") ?: ""
                it.copy(label = name, issuer = issuer)
            }
        }
        return VaultData(SCHEMA, accounts)
    }

    private fun decryptAegis(root: JsonObject, blob: ByteArray, pw: CharArray?): JsonObject {
        val header = root["header"] as? JsonObject ?: throw IllegalArgumentException("Aegis 加密备份缺少 header")
        val params = header["params"] as? JsonObject ?: throw IllegalArgumentException("Aegis 缺少 kdf params")
        val id = str(params, "id")?.lowercase() ?: "argon2id"
        if (id != "pbkdf2") {
            throw UnsupportedOperationException(
                "该 Aegis 备份 KDF=$id，JCE 原生不含 Argon2；请上层引库解密后以明文 JSON 重新导入（core 保持零重依赖 A-04 精神）"
            )
        }
        require(pw != null && pw.isNotEmpty()) { "Aegis 备份已加密，需要口令" }
        val salt = ub64(str(header, "salt") ?: throw IllegalArgumentException("Aegis 缺少 salt"), "salt")
        val iters = params["iterations"]?.jsonPrimitive?.intOrNull ?: 100_000
        val key = Crypto.pbkdf2(pw, salt, iters, Crypto.KEY_LEN)
        val ct: ByteArray = str(header, "iv")?.let { ivB ->
            // 变体 A：header.iv + header.tag + db=ct
            val tag = ub64(str(header, "tag") ?: throw IllegalArgumentException("Aegis 缺少 tag"), "tag")
            ub64(ivB, "iv") + blob + tag
        } ?: blob // 变体 B：db = iv||ct||tag
        val plain = try {
            Crypto.decryptGcm(key, ct)
        } catch (e: SecurityException) {
            throw IllegalArgumentException("Aegis 解密失败：口令错误或文件损坏", e)
        }
        return parseJson(plain, "Aegis db") as? JsonObject
            ?: throw IllegalArgumentException("Aegis db 明文不是 JSON 对象")
    }

    private fun secretB64OrBase32(s: String): String {
        val norm = s.filter { !it.isWhitespace() }
        if (norm.isEmpty()) throw IllegalArgumentException("Aegis secret 为空")
        // Aegis 官方用 base64 存原始密钥；纯大写形态的少数变体文件按 base32 处理。
        // 判别：全部字符 ∈ Base32 字母表（含 =/大小写混用则否——b64 随机字节几乎必含小写）
        val looksB32 = norm.all { c -> c == '=' || c.uppercaseChar() in "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567" } &&
            norm.any { it.isUpperCase() } && !norm.any { it.isLowerCase() || it == '+' || it == '/' }
        if (looksB32) {
            try {
                return Base32.encode(Base32.decode(norm), padded = false)
            } catch (_: IllegalArgumentException) {
                // 落到 base64 尝试
            }
        }
        return try {
            Base32.encode(java.util.Base64.getMimeDecoder().decode(norm), padded = false)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Aegis secret 无法按 base64/base32 解码（截断显示：${norm.take(12)}…）", e)
        }
    }

    /** andOTP：明文 JSON 数组。 */
    private fun parseAndOtp(bytes: ByteArray): VaultData {
        val root = parseJson(bytes, "andOTP")
        val arr = root as? JsonArray ?: (root as? JsonObject)?.get("entries") as? JsonArray
        ?: throw IllegalArgumentException("andOTP 应为 JSON 数组")
        val accounts = arr.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val secret = str(o, "secret") ?: return@mapNotNull null
            val acc = baseAccount(normalizeB32(secret))
            when (str(o, "type")?.lowercase()) {
                null -> null
                "totp" -> acc.copy(
                    type = OtpType.TOTP,
                    algorithm = algoOf(str(o, "algorithm")) ?: OtpAlgorithm.SHA1,
                    digits = intOf(o, "digits") ?: 6,
                    period = intOf(o, "period") ?: 30,
                )
                "hotp" -> acc.copy(
                    type = OtpType.HOTP,
                    algorithm = algoOf(str(o, "algorithm")) ?: OtpAlgorithm.SHA1,
                    digits = intOf(o, "digits") ?: 6,
                    counter = longOf(o, "counter") ?: 0,
                )
                "steam" -> acc.copy(type = OtpType.STEAM, digits = 7)
                "yandex" -> acc.copy(type = OtpType.TOTP, digits = intOf(o, "digits") ?: 6)
                else -> null
            }?.let { it.copy(label = str(o, "label") ?: "", issuer = str(o, "issuer") ?: "") }
        }
        return VaultData(SCHEMA, accounts)
    }

    /** 2FAS：{"services":[{name,secret,otpType,digits,algorithm,period,counter?}],…}。 */
    private fun parse2Fas(bytes: ByteArray): VaultData {
        val root = parseJson(bytes, "2FAS") as? JsonObject
            ?: throw IllegalArgumentException("2FAS 应为 JSON 对象")
        val services = root["services"] as? JsonArray ?: throw IllegalArgumentException("2FAS 缺少 services")
        val accounts = services.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val secret = str(o, "secret") ?: return@mapNotNull null
            val acc = baseAccount(normalizeB32(secret))
            val name = str(o, "name") ?: ""
            val issuer = str(o, "issuer") ?: name
            when (str(o, "otpType")?.uppercase()) {
                "TOTP" -> acc.copy(
                    label = name, issuer = issuer,
                    type = OtpType.TOTP,
                    algorithm = algoOf(str(o, "algorithm")) ?: OtpAlgorithm.SHA1,
                    digits = intOf(o, "digits") ?: 6,
                    period = intOf(o, "period") ?: 30,
                )
                "HOTP" -> acc.copy(
                    label = name, issuer = issuer,
                    type = OtpType.HOTP,
                    algorithm = algoOf(str(o, "algorithm")) ?: OtpAlgorithm.SHA1,
                    digits = intOf(o, "digits") ?: 6,
                    counter = longOf(o, "counter") ?: 0,
                )
                else -> null
            }
        }
        return VaultData(SCHEMA, accounts)
    }

    /** FreeOTP：JSON items（otpauth-uri 优先）或散落的 URI/YAML 文本（简化嗅探，任务书）。 */
    private fun parseFreeOtp(bytes: ByteArray): VaultData {
        val root = try { parseJson(bytes, "FreeOTP") } catch (_: Exception) { null }
        if (root is JsonObject) {
            val items = (root["data"] as? JsonObject)?.get("items") as? JsonArray
                ?: root["totps"] as? JsonArray
            if (items != null) {
                val accounts = items.mapNotNull { e ->
                    val o = e as? JsonObject ?: return@mapNotNull null
                    val uri = str(o, "otpauth-uri")
                    if (uri != null) try { return@mapNotNull OtpUri.toAccount(OtpUri.parse(uri), newId()) } catch (_: Exception) { null }
                    val secret = str(o, "secret") ?: return@mapNotNull null
                    baseAccount(normalizeB32(secret)).copy(
                        label = str(o, "label") ?: str(o, "username") ?: "",
                        issuer = str(o, "issuer") ?: "",
                        type = if (str(o, "type")?.lowercase() == "hotp") OtpType.HOTP else OtpType.TOTP,
                        algorithm = algoOf(str(o, "algorithm")) ?: OtpAlgorithm.SHA1,
                        digits = intOf(o, "digits") ?: 6,
                        period = intOf(o, "period") ?: 30,
                        counter = longOf(o, "counter") ?: 0,
                    )
                }
                return VaultData(SCHEMA, accounts)
            }
        }
        // YAML/文本退化：当作 URI 列表
        return parseUriList(bytes)
    }

    // ── Google 迁移码（A-04：最小 protobuf 手解 + XOR "migration"）──

    /** otpauth-migration://offline?data=…（可能 XOR）或裸 TOTPParameters 字节。 */
    fun parseGoogleRestore(bytes: ByteArray): VaultData {
        val text = String(bytes, Charsets.UTF_8)
        val payload: ByteArray
        if (text.trimStart().startsWith("otpauth-migration://", true)) {
            val q = text.substringAfter('?', "")
            val params = q.split('&').mapNotNull {
                val eq = it.indexOf('=')
                if (eq <= 0) null else it.substring(0, eq).lowercase() to it.substring(eq + 1)
            }.toMap()
            val data = params["data"] ?: throw IllegalArgumentException("迁移码缺少 data 参数")
            payload = ub64(OtpUri.decode(data), "data")
            val plain = params["encryption"] == "1"
            val proto = if (plain) payload else xorMigration(payload)
            return decodeTotpParameters(proto)
        }
        val b0 = bytes.firstOrNull()?.toInt()?.and(0xFF) ?: 0xFF
        return if (b0 == 0x0A) {
            try { decodeTotpParameters(bytes) } catch (_: Exception) { decodeTotpParameters(xorMigration(bytes)) }
        } else decodeTotpParameters(xorMigration(bytes))
    }

    private fun xorMigration(b: ByteArray): ByteArray =
        ByteArray(b.size) { i -> (b[i].toInt() xor MIGRATION_KEY[i % MIGRATION_KEY.size].toInt()).toByte() }

    private val MIGRATION_KEY = "migration".toByteArray(Charsets.US_ASCII)

    /** TOTPParameters{ repeated OTPEntry otp_migration=1 } */
    private fun decodeTotpParameters(proto: ByteArray): VaultData {
        val reader = ProtoReader(proto)
        val accounts = ArrayList<OtpAccount>()
        while (reader.next()) {
            if (reader.field != 1 || reader.wireType != 2) continue
            val entry = ProtoReader(reader.bytesValue())
            var issuer = ""; var name = ""; var secret = ByteArray(0)
            var algo = 0; var digits = 0; var period = 0; var type = 0; var counter = 0L
            while (entry.next()) when (entry.field) {
                1 -> if (entry.wireType == 2) issuer = entry.stringValue() else entry.skipValue()
                2 -> if (entry.wireType == 2) name = entry.stringValue() else entry.skipValue()
                3 -> if (entry.wireType == 2) secret = entry.bytesValue() else entry.skipValue()
                4 -> algo = entry.intValue()
                5 -> digits = entry.intValue()
                6 -> period = entry.intValue()
                7 -> type = entry.intValue()
                8 -> counter = entry.longValue()
                else -> entry.skipValue()
            }
            if (secret.isEmpty()) continue
            val acc = baseAccount(Base32.encode(secret, padded = false))
                .copy(label = name, issuer = issuer)
            accounts.add(
                when (type) {
                    2 -> acc.copy( // COUNTER_BASED
                        type = OtpType.HOTP,
                        algorithm = algoProto(algo),
                        digits = digits.coerceIn(5, 8),
                        counter = counter,
                    )
                    else -> acc.copy( // TIME_BASED / 默认
                        type = OtpType.TOTP,
                        algorithm = algoProto(algo),
                        digits = digits.coerceIn(5, 8),
                        period = if (period == 1) 30 else if (period > 1) period else 30,
                    )
                }
            )
        }
        return VaultData(SCHEMA, accounts)
    }

    private fun algoProto(v: Int) = when (v) {
        2 -> OtpAlgorithm.SHA256
        3 -> OtpAlgorithm.SHA512
        else -> OtpAlgorithm.SHA1
    }

    /** 把账户列表编码为迁移 protobuf（供测试/导出 Google 兼容码）。 */
    fun encodeGoogleRestoreProto(accounts: List<OtpAccount>, xor: Boolean): ByteArray {
        val out = ArrayList<Byte>()
        for (a in accounts) {
            val entry = ArrayList<Byte>()
            fun writeVarint(list: ArrayList<Byte>, v: Long) {
                var x = v
                while (true) {
                    if (x and 0x7F.inv() == 0L) { list.add(x.toByte()); return }
                    list.add(((x and 0x7F) or 0x80).toByte())
                    x = x ushr 7
                }
            }
            fun writeField(list: ArrayList<Byte>, field: Int, wireType: Int, payload: ByteArray) {
                writeVarint(list, ((field shl 3) or wireType).toLong())
                writeVarint(list, payload.size.toLong())
                list.addAll(payload.toList())
            }
            fun writeVarintField(list: ArrayList<Byte>, field: Int, v: Long) {
                if (v == 0L) return
                writeVarint(list, ((field shl 3) or 0).toLong())
                writeVarint(list, v)
            }
            if (a.issuer.isNotEmpty()) writeField(entry, 1, 2, a.issuer.toByteArray(Charsets.UTF_8))
            if (a.label.isNotEmpty()) writeField(entry, 2, 2, a.label.toByteArray(Charsets.UTF_8))
            writeField(entry, 3, 2, Base32.decode(a.secret))
            writeVarintField(entry, 4, when (a.algorithm) { OtpAlgorithm.SHA256 -> 2; OtpAlgorithm.SHA512 -> 3; else -> 1 })
            writeVarintField(entry, 5, a.digits.toLong())
            if (a.type != OtpType.HOTP) writeVarintField(entry, 6, 1) // PERIOD_30_SECONDS
            writeVarintField(entry, 7, if (a.type == OtpType.HOTP) 2 else 1)
            if (a.type == OtpType.HOTP) writeVarintField(entry, 8, a.counter)
            // 顶层 field 1 (LEN)
            writeVarint(out, (1 shl 3) or 2)
            writeVarint(out, entry.size.toLong())
            out.addAll(entry)
        }
        val proto = out.toByteArray()
        return if (xor) xorMigration(proto) else proto
    }

    // ── URI 列表 ───────────────────────────────────────────────

    private fun parseUriList(bytes: ByteArray): VaultData {
        val text = String(bytes, Charsets.UTF_8)
        val uris = Regex("""otpauth(?:-migration)?://\S+""").findAll(text).map { it.value }.toList()
        if (uris.isEmpty()) throw IllegalArgumentException("未找到任何 otpauth:// URI")
        if (uris.size == 1 && uris[0].startsWith("otpauth-migration://", true)) {
            return parseGoogleRestore(uris[0].toByteArray(Charsets.UTF_8))
        }
        val accounts = uris.mapNotNull { u ->
            try {
                if (u.startsWith("otpauth-migration://", true)) return@mapNotNull decodeGoogleInUri(u).accounts
                listOf(OtpUri.toAccount(OtpUri.parse(u), newId()))
            } catch (_: Exception) { null }
        }.flatten()
        if (accounts.isEmpty()) throw IllegalArgumentException("URI 全部解析失败")
        return VaultData(SCHEMA, accounts)
    }

    private fun decodeGoogleInUri(uri: String): VaultData = parseGoogleRestore(uri.toByteArray(Charsets.UTF_8))

    // ── URI 批量导出 ──────────────────────────────────────────

    /** 每行一条；TEMPLATE/已删除账户跳过（无标准 URI 表达）。 */
    fun toOtpauthUris(vault: VaultData, ids: List<String>?): String {
        val wanted = if (ids == null) vault.accounts.filter { it.deletedAt == 0L }
        else vault.accounts.filter { it.id in ids.toSet() && it.deletedAt == 0L }
        return wanted.mapNotNull { build(it) }.joinToString("\n")
    }

    private fun build(acc: OtpAccount): String? = OtpUri.build(acc)

    // ── 工具 ──────────────────────────────────────────────────

    private fun baseAccount(secretB32: String) = OtpAccount(
        id = newId(),
        label = "",
        secret = secretB32,
    )

    private fun newId(): String = UUID.randomUUID().toString()

    private fun normalizeB32(s: String): String {
        val norm = s.filter { !it.isWhitespace() && it != '-' }.uppercase()
        Base32.decode(norm) // 早爆非法 secret，错误可读
        return norm
    }

    private fun parseJson(bytes: ByteArray, what: String): JsonElement = try {
        json.parseToJsonElement(String(bytes, Charsets.UTF_8))
    } catch (e: Exception) {
        throw IllegalArgumentException("$what 不是合法 JSON：${e.message}", e)
    }

    private fun str(o: JsonObject?, key: String): String? =
        o?.get(key)?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }

    private fun intOf(o: JsonObject?, key: String): Int? =
        o?.get(key)?.jsonPrimitive?.intOrNull ?: o?.get(key)?.jsonPrimitive?.contentOrNull?.trim()?.toIntOrNull()

    private fun longOf(o: JsonObject?, key: String): Long? =
        o?.get(key)?.jsonPrimitive?.contentOrNull?.trim()?.toLongOrNull() ?: intOf(o, key)?.toLong()

    private fun algoOf(s: String?): OtpAlgorithm? = when (s?.uppercase()?.replace("-", "")) {
        null -> null
        "SHA1" -> OtpAlgorithm.SHA1
        "SHA256" -> OtpAlgorithm.SHA256
        "SHA512" -> OtpAlgorithm.SHA512
        else -> null
    }

    private fun b64(b: ByteArray): String = java.util.Base64.getEncoder().encodeToString(b)
    private fun ub64(s: String, field: String): ByteArray = try {
        java.util.Base64.getMimeDecoder().decode(s)
    } catch (e: IllegalArgumentException) {
        throw IllegalArgumentException("base64 字段 '$field' 非法", e)
    }
}

/**
 * 极简 protobuf wire 读取（A-04，仅够 OTPEntry）。不支持嵌套跳过里的 group。
 */
internal class ProtoReader(private val data: ByteArray) {
    var field = 0; private set
    var wireType = 0; private set
    private var pos = 0

    fun next(): Boolean {
        if (pos >= data.size) return false
        val tag = readVarint()
        field = (tag ushr 3).toInt()
        wireType = (tag and 0x7).toInt()
        return true
    }

    fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (pos < data.size) {
            val b = data[pos++].toInt() and 0xFF
            result = result or ((b.toLong() and 0x7F) shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
            require(shift <= 63) { "protobuf varint 溢出" }
        }
        throw IllegalArgumentException("protobuf varint 截断")
    }

    fun longValue(): Long {
        require(wireType == 0) { "protobuf：期望 varint，字段 $field" }
        return readVarint()
    }

    fun intValue(): Int = longValue().toInt()

    fun bytesValue(): ByteArray {
        require(wireType == 2) { "protobuf：期望长度前缀字段，字段 $field" }
        val len = readVarint()
        require(len >= 0 && pos + len <= data.size) { "protobuf：字段 $field 长度越界" }
        val out = data.copyOfRange(pos, pos + len.toInt())
        pos += len.toInt()
        return out
    }

    fun stringValue(): String = bytesValue().toString(Charsets.UTF_8)

    fun skipValue() = when (wireType) {
        0 -> { readVarint(); Unit }
        1 -> { pos += 8 }
        2 -> { val n = readVarint(); pos += n.toInt() }
        5 -> { pos += 4 }
        else -> throw IllegalArgumentException("protobuf：不支持的 wire type $wireType")
    }
}
