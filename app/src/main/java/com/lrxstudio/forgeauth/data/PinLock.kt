package com.lrxstudio.forgeauth.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lrxstudio.forgeauth.core.Crypto
import com.lrxstudio.forgeauth.core.LockPolicy
import com.lrxstudio.forgeauth.core.PinMode
import com.lrxstudio.forgeauth.core.PinOutcome
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** PIN 安全态独立存储文件（与 settings 分开，热路径同步写）。 */
private val Context.pinDataStore: DataStore<Preferences> by preferencesDataStore(name = "forge_pin")

/**
 * PIN 锁定策略（D-11 / D-17 / D-18 + spec §5 规则，实现 core.[LockPolicy]）。
 *
 * 真 PIN 与假 PIN 各存：PBKDF2-HMAC-SHA256(pin, salt, 600k, 32B) + 各自随机 salt。
 * 失败计数、冷却截止时间持久化，**写盘用 runBlocking 同步落盘**——否则杀进程即可绕过防爆破计数。
 *
 * 规则映射（spec §5）：
 *  - 失败 5 次起：进入冷却，第 5 次 30s，其后每次 ×2 指数递增（cooldownMs = 30s << (fail-5)）。
 *  - 失败满 10 次：[isResetAllowed]=true，仅提供「重置」（抹除 / 助记词恢复），不再接受 PIN。
 *  - 助记词恢复：[recoverWithMnemonic] 委派 [VaultFileStore]，仅当 pinMode=MNEMONIC 且已开启副本。
 *  - 首次无 PIN：[verifyPin] 返回 [PinMode.INVALID]，UI 转向首启向导。
 *  - 伪装库 D-18：假 PIN 命中 → [PinMode.DECOY]（UI 渲染 decoyVisible 子集）。
 *
 * ── UI 对接契约 ────────────────────────────────────────────────────────
 *  ⚠ verifyPin 内含 600k PBKDF2（约 0.2–0.5s），**必须在非主线程调用**：
 *      val outcome = withContext(Dispatchers.Default) { lock.verifyPin(pin) }
 *  其它方法（recordFailure/cooldownRemainingMs/isResetAllowed/recoverWithMnemonic）为纯内存/轻量。
 *  设置/换 PIN：[hasAnyPin]、[setRealPin]、[setFakePin]、[clearAllPins]、[noteUnlocked]。
 *  reset 完成后 UI 调 [clearAllPins] + 触发 VaultFileStore.wipeAll()。
 * ──────────────────────────────────────────────────────────────────────
 */
class PinLock(
    context: Context,
    private val store: DataStore<Preferences> = context.applicationContext.pinDataStore,
    private val vault: VaultFileStore,
    private val pinModeProvider: suspend () -> SettingsStore.PinMode,
) : LockPolicy {

    private object Keys {
        val REAL_HASH = stringPreferencesKey("pin_real_hash")
        val REAL_SALT = stringPreferencesKey("pin_real_salt")
        val FAKE_HASH = stringPreferencesKey("pin_fake_hash")
        val FAKE_SALT = stringPreferencesKey("pin_fake_salt")
        val FAIL_COUNT = intPreferencesKey("pin_fail_count")
        val COOLDOWN_UNTIL = longPreferencesKey("pin_cooldown_until_ms")
    }

    // ── 内存镜像：构造时同步载入一次，保证非挂起方法可即时读取 ──
    private val state = PinState()
    init {
        runBlocking { hydrate() }
    }

    private suspend fun hydrate() {
        val p = runCatching { store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }.first() }
            .getOrDefault(emptyPreferences())
        state.realHash = p[Keys.REAL_HASH]
        state.realSalt = p[Keys.REAL_SALT]
        state.fakeHash = p[Keys.FAKE_HASH]
        state.fakeSalt = p[Keys.FAKE_SALT]
        state.failCount = p[Keys.FAIL_COUNT] ?: 0
        state.cooldownUntil = p[Keys.COOLDOWN_UNTIL] ?: 0L
    }

    override fun verifyPin(pin: String): PinOutcome {
        // 无 PIN → 交给 UI 走首启向导
        if (state.realHash.isNullOrEmpty() || state.realSalt.isNullOrEmpty())
            return PinOutcome(PinMode.INVALID)

        val now = System.currentTimeMillis()
        val remaining = cooldownRemainingMs(now)
        if (remaining > 0)
            return PinOutcome(PinMode.COOLDOWN, failCount = state.failCount, cooldownMs = remaining)

        // 达重置阈值后不再接受 PIN（只走重置）
        if (state.failCount >= RESET_THRESHOLD)
            return PinOutcome(PinMode.FAIL, failCount = state.failCount, cooldownMs = 0)

        val salt = state.realSalt!!.decodeBase64()
        val hash = pbkdf2Base64(pin, salt)

        return when {
            hash == state.realHash -> {
                writeSync { it[Keys.FAIL_COUNT] = 0; it[Keys.COOLDOWN_UNTIL] = 0L }
                state.failCount = 0; state.cooldownUntil = 0L
                PinOutcome(PinMode.VAULT)
            }
            matchesFake(pin) -> {
                // 命中假 PIN：与真库成功一样清零计数，避免用计数侧漏伪装库存在
                writeSync { it[Keys.FAIL_COUNT] = 0; it[Keys.COOLDOWN_UNTIL] = 0L }
                state.failCount = 0; state.cooldownUntil = 0L
                PinOutcome(PinMode.DECOY)
            }
            else -> {
                val n = recordFailure(now)
                val cd = cooldownFor(n)
                PinOutcome(PinMode.FAIL, failCount = n, cooldownMs = cd)
            }
        }
    }

    override fun recordFailure(): Int = recordFailure(System.currentTimeMillis())

    private fun recordFailure(now: Long): Int {
        val n = state.failCount + 1
        state.failCount = n
        val cd = if (n >= COOLDOWN_START) cooldownFor(n) else 0L
        if (cd > 0) state.cooldownUntil = now + cd
        writeSync {
            it[Keys.FAIL_COUNT] = n
            it[Keys.COOLDOWN_UNTIL] = state.cooldownUntil
        }
        return n
    }

    override fun cooldownRemainingMs(): Long = cooldownRemainingMs(System.currentTimeMillis())

    private fun cooldownRemainingMs(now: Long): Long =
        (state.cooldownUntil - now).coerceAtLeast(0L)

    /** 第 n 次失败后的冷却时长：从第 5 次起 30s，之后每次翻倍（封顶 ~1h 防爆内存里溢出）。 */
    private fun cooldownFor(failCount: Int): Long {
        if (failCount < COOLDOWN_START) return 0L
        val exp = (failCount - COOLDOWN_START).coerceAtMost(MAX_EXP)
        return BASE_COOLDOWN_MS shl exp
    }

    override fun isResetAllowed(): Boolean = state.failCount >= RESET_THRESHOLD

    override fun recoverWithMnemonic(words: String): Boolean = runBlocking {
        // 仅助记词模式且已开启副本时可用
        if (pinModeProvider() != SettingsStore.PinMode.MNEMONIC) return@runBlocking false
        vault.recoverWithMnemonic(words)
    }

    // ── PIN 生命周期（UI 调用）──────────────────────────────────────────
    suspend fun hasAnyPin(): Boolean {
        if (state.realHash.isNullOrEmpty()) hydrate()
        return !state.realHash.isNullOrEmpty()
    }

    suspend fun setRealPin(pin: String) {
        val salt = Crypto.random(SALT_LEN)
        val hash = pbkdf2(pin, salt)
        val saltB64 = salt.encodeBase64(); val hashB64 = hash.encodeBase64()
        state.realSalt = saltB64; state.realHash = hashB64
        store.edit {
            it[Keys.REAL_SALT] = saltB64
            it[Keys.REAL_HASH] = hashB64
            it[Keys.FAIL_COUNT] = 0; it[Keys.COOLDOWN_UNTIL] = 0L
        }
        state.failCount = 0; state.cooldownUntil = 0L
    }

    suspend fun setFakePin(pin: String) {
        val salt = Crypto.random(SALT_LEN)
        val hash = pbkdf2(pin, salt)
        val saltB64 = salt.encodeBase64(); val hashB64 = hash.encodeBase64()
        state.fakeSalt = saltB64; state.fakeHash = hashB64
        store.edit { it[Keys.FAKE_SALT] = saltB64; it[Keys.FAKE_HASH] = hashB64 }
    }

    suspend fun clearFakePin() {
        state.fakeHash = null; state.fakeSalt = null
        store.edit { it.remove(Keys.FAKE_HASH); it.remove(Keys.FAKE_SALT) }
    }

    /** 重置/抹除后清空全部 PIN 与计数。 */
    suspend fun clearAllPins() {
        state.realHash = null; state.realSalt = null
        state.fakeHash = null; state.fakeSalt = null
        state.failCount = 0; state.cooldownUntil = 0L
        store.edit { it.clear() }
    }

    /** 认证通过后（含生物）UI 可显式清零计数。 */
    fun noteUnlocked() {
        if (state.failCount != 0 || state.cooldownUntil != 0L) {
            state.failCount = 0; state.cooldownUntil = 0L
            writeSync { it[Keys.FAIL_COUNT] = 0; it[Keys.COOLDOWN_UNTIL] = 0L }
        }
    }

    private fun matchesFake(pin: String): Boolean {
        if (state.fakeHash.isNullOrEmpty() || state.fakeSalt.isNullOrEmpty()) return false
        val salt = state.fakeSalt!!.decodeBase64()
        return pbkdf2Base64(pin, salt) == state.fakeHash
    }

    private fun pbkdf2(pin: String, salt: ByteArray): ByteArray =
        Crypto.pbkdf2(pin.toCharArray(), salt, iters = PBKDF2_ITER, len = 32)
    private fun pbkdf2Base64(pin: String, salt: ByteArray): String =
        pbkdf2(pin, salt).encodeBase64()

    /** 非挂起同步落盘（安全计数不可丢）。edit 会等待写入完成。 */
    private fun writeSync(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        runBlocking { store.edit { block(it) } }
    }

    /** 内存镜像持有（字段各自 @Volatile，供非挂起方法即时读取）。 */
    private class PinState {
        @Volatile var realHash: String? = null
        @Volatile var realSalt: String? = null
        @Volatile var fakeHash: String? = null
        @Volatile var fakeSalt: String? = null
        @Volatile var failCount: Int = 0
        @Volatile var cooldownUntil: Long = 0L
    }

    private companion object {
        const val PBKDF2_ITER = 600_000
        const val SALT_LEN = 16
        const val COOLDOWN_START = 5
        const val RESET_THRESHOLD = 10
        const val BASE_COOLDOWN_MS = 30_000L
        const val MAX_EXP = 7 // 移位上限，防 30s<<exp 溢出；实际 10 次即进入重置，冷却最长 30s<<5≈16min
        fun ByteArray.encodeBase64(): String = Base64.getEncoder().encodeToString(this)
        fun String.decodeBase64(): ByteArray = Base64.getDecoder().decode(this)
    }
}
