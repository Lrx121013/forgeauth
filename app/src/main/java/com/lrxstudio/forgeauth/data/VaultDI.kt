package com.lrxstudio.forgeauth.data

import android.content.Context
import com.lrxstudio.forgeauth.core.KeyProvider
import com.lrxstudio.forgeauth.integration.GlobalLock
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.first

/**
 * 极简依赖图（S-08 数据层组合根）。无第三方 DI、无 Android 框架散落依赖：
 * 所有协作类都通过**构造参数**注入，[Graph] 只是把单例接起来；UI 成员从这里取。
 *
 * ── UI 对接契约 ────────────────────────────────────────────────────────
 *  1) 在 [ForgeApplication].onCreate()（或任何最早的生命周期）**先调一次**：
 *        VaultDI.init(this)                 // this: Application/Context，内部转 application
 *     之后任意处可用（UI/Service/Widget/Tile 同一批单例）：
 *        val repo      = VaultDI.repo        // : VaultFileStore (core.VaultRepository)
 *        val settings  = VaultDI.settings    // : SettingsStore
 *        val lock      = VaultDI.lock        // : PinLock (core.LockPolicy)
 *        val gateway   = VaultDI.gateway     // : SafBackupGateway (core.BackupBridge)
 *        val keyProvider = VaultDI.keyProvider // : AndroidKeystoreProvider (core.KeyProvider)
 *     未 init 直接访问 getter → 抛 IllegalStateException（明确报错，别静默）。
 *
 *  2) 单例语义：init 幂等（重复调用只重建一次，后续复用同一 Graph），
 *     保证 vault/keystore 句柄、DataStore 实例全局唯一（多处 new DataStore 会崩）。
 *
 *  3) VaultDI.init 内部已顺带：
 *        GlobalLock.warm(context)           // 载入磁盘锁标记
 *     冷启动后 UI 读 [GlobalLock.isLocked] 即为最新值。
 *
 *  4) 若 UI 需要在 Application 之前拿依赖（不太可能），用带 context 的重载：
 *        VaultDI.repo(context)  —— 未 init 时会惰性构建 Graph。
 *
 *  ⚠ 依赖 core：本类引用的 keyProvider/repo 需 `com.lrxstudio.forgeauth.core.{Crypto,Mnemonic,KeyProvider}`
 *    在 core/Contracts.kt 就位（forge-core 实现）；对不上时由 lead 裁决统一。
 * ──────────────────────────────────────────────────────────────────────
 */
object VaultDI {

    private val ref = AtomicReference<Graph?>(null)

    /** 组合根构建；只建一次（CAS 幂等）。 */
    fun init(context: Context): Graph {
        ref.get()?.let { return it }
        val app = context.applicationContext
        val fresh = Graph(app)
        if (ref.compareAndSet(null, fresh)) {
            GlobalLock.warm(app)
            return fresh
        }
        return ref.get() ?: fresh
    }

    private val graph: Graph
        get() = ref.get() ?: error("VaultDI 未初始化：在 Application.onCreate 调 VaultDI.init(this)")

    /** 带 context 的惰性获取（若已 init 则复用单例，否则现建）。 */
    fun graph(context: Context): Graph = ref.get() ?: init(context)

    val repo: VaultFileStore get() = graph.repo
    val settings: SettingsStore get() = graph.settings
    val lock: PinLock get() = graph.lock
    val gateway: SafBackupGateway get() = graph.gateway
    val keyProvider: KeyProvider get() = graph.keyProvider

    fun repo(context: Context): VaultFileStore = graph(context).repo
    fun settings(context: Context): SettingsStore = graph(context).settings
    fun lock(context: Context): PinLock = graph(context).lock
    fun gateway(context: Context): SafBackupGateway = graph(context).gateway

    /** 强制重建（换 Keystore / 深度重置等极端场景用；一般别调）。 */
    fun reset() { ref.set(null) }
}

/**
 * 单例装配图。构造顺序即依赖方向：Keystore → Vault → Settings → Lock → Gateway。
 * 不在此处触发任何 IO/解密（[VaultFileStore] 懒加载），所以 [VaultDI.init] 很快、不会 ANR。
 */
class Graph internal constructor(appContext: Context) {

    val keyProvider: AndroidKeystoreProvider = AndroidKeystoreProvider()

    val repo: VaultFileStore = VaultFileStore(appContext, keyProvider)

    val settings: SettingsStore = SettingsStore(appContext)

    val lock: PinLock = PinLock(
        context = appContext,
        vault = repo,
        pinModeProvider = {
            runCatching { settings.pinMode.first() }.getOrDefault(SettingsStore.PinMode.RESET_WIPE)
        },
    )

    val gateway: SafBackupGateway = SafBackupGateway(appContext, repo)
}
