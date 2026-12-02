package com.lrxstudio.forgeauth.data

import android.content.Context
import com.lrxstudio.forgeauth.core.BackupBridge
import com.lrxstudio.forgeauth.core.KeyProvider
import com.lrxstudio.forgeauth.core.LockPolicy
import com.lrxstudio.forgeauth.core.SyncProvider
import com.lrxstudio.forgeauth.core.VaultData
import com.lrxstudio.forgeauth.core.VaultRepository
import com.lrxstudio.forgeauth.integration.GlobalLock
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.first

/**
 * 极简依赖图（S-08 数据层组合根）。无第三方 DI、无散落的框架依赖：
 * 所有协作类都通过**构造参数**注入，[Graph] 只是把单例接起来；UI 成员从这里取。
 *
 * ── UI 对接契约（最终 API，R-11 请以此为准）───────────────────────────
 *  1) 在 ForgeApplication.onCreate() **先调一次**：
 *        val g = VaultDI.init(this)          // 幂等；内部已 GlobalLock.warm(context)
 *     之后任意处（UI/Service/Widget/Tile）用属性（同一批单例）：
 *        VaultDI.repo            : VaultFileStore      (core.VaultRepository 实现)
 *        VaultDI.settings        : SettingsStore       (见「Settings 桥接」报告项)
 *        VaultDI.lock            : PinLock             (core.LockPolicy 实现)
 *        VaultDI.gateway         : SafBackupGateway    (core.BackupBridge 实现)
 *        VaultDI.keyProvider     : core.KeyProvider 实现（AndroidKeystoreProvider）
 *     core 接口视角别名（AppBridge.BridgeProvider 装配推荐用这组）：
 *        VaultDI.vaultRepository : VaultRepository
 *        VaultDI.lockPolicy      : LockPolicy
 *        VaultDI.backupBridge    : BackupBridge
 *        VaultDI.sync            : SyncProvider（O-01 noop）
 *  2) 未 init 直接访问属性 → IllegalStateException（明确报错，不静默）。
 *     需要「先拿 context 再取」的写法：VaultDI.init(context).repo 等（init 幂等）。
 *  3) Graph 字段（init 返回值上也可达）：keystore→keyProvider 同物。
 *
 *  ⚠ 依赖 core：本文件引用 core/Contracts.kt 的 KeyProvider 与（forge-core 落地的）
 *    Crypto/Mnemonic 间接经 VaultFileStore/PinLock；对不上时报 lead 裁决（R-11）。
 * ──────────────────────────────────────────────────────────────────────
 */
object VaultDI {

    private val ref = AtomicReference<Graph?>(null)

    /** 组合根构建；CAS 幂等，重复调用返回同一 Graph。 */
    fun init(context: Context): Graph {
        ref.get()?.let { return it }
        val fresh = Graph(context.applicationContext)
        val existing = ref.getAndSet(fresh)
        return (existing ?: fresh).also {
            if (existing == null) GlobalLock.warm(context.applicationContext)
        }
    }

    private val current: Graph
        get() = ref.get() ?: error("VaultDI 未初始化：在 Application.onCreate 调 VaultDI.init(this)")

    // ── 具体类型（data 内部/Widget/Service 用）────────────────────────
    val repo: VaultFileStore get() = current.repo
    val settings: SettingsStore get() = current.settings
    val lock: PinLock get() = current.lock
    val gateway: SafBackupGateway get() = current.gateway
    val keyProvider: KeyProvider get() = current.keyProvider

    // ── core 接口别名（AppBridge 装配用）──────────────────────────────
    val vaultRepository: VaultRepository get() = current.repo
    val lockPolicy: LockPolicy get() = current.lock
    val backupBridge: BackupBridge get() = current.gateway
    val sync: SyncProvider get() = NoopSyncProvider

    /** 深度重置/换 Keystore 等极端场景；一般别调（调用方负责先清 UI 状态）。 */
    fun reset() { ref.set(null) }
}

/** O-01：v1 零网络。同步占位空实现（push no-op 成功；pull 永远失败）。 */
object NoopSyncProvider : SyncProvider {
    override val id: String = "noop"
    override suspend fun push(snapshot: VaultData): Result<Unit> = Result.success(Unit)
    override suspend fun pull(): Result<VaultData> =
        Result.failure(UnsupportedOperationException("v1 无云端同步（O-01 → v1.1）"))
}

/**
 * 单例装配图。构造顺序即依赖方向：Keystore → Vault → Settings → Lock → Gateway。
 * 不在此触发任何 IO/解密（[VaultFileStore] 懒加载、PinLock 仅读小体量 DataStore），
 * 故 [VaultDI.init] 在 Application.onCreate 里安全、不 ANR。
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
