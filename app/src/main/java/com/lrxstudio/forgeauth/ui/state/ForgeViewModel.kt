package com.lrxstudio.forgeauth.ui.state

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lrxstudio.forgeauth.core.OtpAccount
import com.lrxstudio.forgeauth.core.OtpType
import com.lrxstudio.forgeauth.core.PinMode
import com.lrxstudio.forgeauth.core.PinOutcome
import com.lrxstudio.forgeauth.core.VaultData
import com.lrxstudio.forgeauth.core.VaultGroup
import com.lrxstudio.forgeauth.ui.theme.ForgeAppearance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 一次性 UI 事件（toast 等） */
sealed interface UiEvent {
    /** 已本地化的直出文案（页面侧构造，避免 VM 持 Context 资源 id） */
    data class Message(val text: String) : UiEvent
    data object Copied : UiEvent
}

/** 主屏/伪装视图共用状态 */
data class HomeUiState(
    val loading: Boolean = true,
    val accounts: List<OtpAccount> = emptyList(),   // 已按视图过滤（decoy/正常）
    val groups: List<VaultGroup> = emptyList(),
    val query: String = "",
    val collapsed: Set<String> = emptySet(),
    val selected: Set<String> = emptySet(),
    val revealed: Set<String> = emptySet(),
    val unlockedIds: Set<String> = emptySet(),       // 逐账目锁本会话放行
) {
    val selectionMode: Boolean get() = selected.isNotEmpty()
}

/** 锁屏结果路由 */
data class LockUiState(
    val outcome: PinMode? = null,
    val failCount: Int = 0,
    val cooldownMs: Long = 0L,
    val resetForced: Boolean = false, // 10 次后仅提供重置
)

class ForgeViewModel(app: Application) : AndroidViewModel(app) {

    // ── 数据接缝 ──
    private val repo get() = AppBridge.vault
    private val lockPolicy get() = AppBridge.lock
    val settings get() = AppBridge.settings

    val appearance: StateFlow<ForgeAppearance> = settings.appearance

    /** PinLock.hasAnyPin() 派生态（root 路由用；settings 无此键，data 裁决） */
    private val _pinConfigured = MutableStateFlow(false)

    val security: StateFlow<SecuritySettings> =
        kotlinx.coroutines.flow.combine(settings.security, _pinConfigured) { s, p ->
            s.copy(pinConfigured = p)
        }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, SecuritySettings())

    /** 秒级时钟（驱动倒计时环/码刷新；1s/拍，页面用 epochSec） */
    private val _epochSec = MutableStateFlow(System.currentTimeMillis() / 1000)
    val epochSec: StateFlow<Long> = _epochSec.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    // ── 会话级路由标志 ──
    private val _session = MutableStateFlow(SessionFlags())
    val session: StateFlow<SessionFlags> = _session.asStateFlow()
    val lockUi = MutableStateFlow(LockUiState())

    private val _home = MutableStateFlow(HomeUiState())
    val home: StateFlow<HomeUiState> = _home.asStateFlow()

    /** 回收站视图 */
    private val _recycle = MutableStateFlow<List<OtpAccount>>(emptyList())
    val recycle: StateFlow<List<OtpAccount>> = _recycle.asStateFlow()

    /** 统计视图（copyCount/lastUsedAt 排序） */
    private val _stats = MutableStateFlow<List<OtpAccount>>(emptyList())
    val stats: StateFlow<List<OtpAccount>> = _stats.asStateFlow()

    init {
        viewModelScope.launch {
            while (true) {
                _epochSec.value = System.currentTimeMillis() / 1000
                delay(1000)
            }
        }
        // 全局锁态与 integration.GlobalLock 同源（磁贴/Widget 改态即时反映，裁决②）
        viewModelScope.launch {
            IntegrationHooks.globalLock().isLocked.collect { lockedNow ->
                _session.update { it.copy(locked = lockedNow) }
            }
        }
        // 订阅仓库快照 → 派生主屏/回收站/统计
        viewModelScope.launch {
            repo.observe().collect { data ->
                val live = data.accounts.filter { it.deletedAt == 0L }
                val decoyView = _session.value.decoyMode
                _home.update {
                    it.copy(
                        loading = false,
                        accounts = if (decoyView) live.filter { a -> a.decoyVisible } else live,
                        groups = data.groups.sortedBy { g -> g.order },
                    )
                }
                _recycle.value = data.accounts.filter { it.deletedAt != 0L }
                    .sortedByDescending { it.deletedAt }
                _stats.value = live.sortedWith(
                    compareByDescending<OtpAccount> { it.copyCount }
                        .thenByDescending { it.lastUsedAt },
                )
            }
        }
        viewModelScope.launch { refreshPinConfigured() }
    }

    /** PIN 已设标记（root 路由：未设→向导） */
    suspend fun refreshPinConfigured() {
        _pinConfigured.value = runCatching { AppBridge.pin.hasAnyPin() }.getOrDefault(false)
    }

    // ── 路由 ──

    fun finishWizard() = viewModelScope.launch {
        settings.setSecurity(security.value.copy(wizardDone = true))
        _session.update { it.copy(wizardDone = true) }
        refreshPinConfigured()
    }

    /**
     * 解锁成功：GlobalLock.unlock 已内聚刷 Widget（裁决②，UI 只管调）。
     * decoyMode 仅会话态，不落盘——伪装视图与真库无视觉差异（D-18）。
     */
    fun onUnlocked(mode: PinMode) {
        IntegrationHooks.globalLock().unlock(getApplication())
        _session.update {
            it.copy(locked = false, decoyMode = mode == PinMode.DECOY)
        }
        // 视图过滤在 collect 里按 decoyMode 重算：
        viewModelScope.launch {
            val data = repo.load()
            val live = data.accounts.filter { it.deletedAt == 0L }
            _home.update {
                it.copy(
                    accounts = if (mode == PinMode.DECOY) live.filter { a -> a.decoyVisible } else live,
                    groups = data.groups.sortedBy { g -> g.order },
                    loading = false,
                )
            }
        }
    }

    fun lock() {
        IntegrationHooks.globalLock().lock()
        _session.update { it.copy(locked = true, decoyMode = false) }
    }

    // ── 锁屏动作（规则全在 LockPolicy，UI 不内嵌数值 spec 约束） ──

    /**
     * 硬约束（裁决②）：PinLock.verifyPin 含 PBKDF2-600k，必须 Dispatchers.Default，
     * 主线程直调会 ANR。页面侧用协程调用本 suspend 函数。
     */
    suspend fun submitPin(pin: String): PinOutcome =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            lockPolicy.verifyPin(pin)
        }.also { out ->
            lockUi.value = LockUiState(
                outcome = out.mode,
                failCount = out.failCount,
                cooldownMs = out.cooldownMs,
                resetForced = lockPolicy.isResetAllowed(),
            )
            if (out.mode == PinMode.VAULT || out.mode == PinMode.DECOY) onUnlocked(out.mode)
        }

    fun cooldownRemainingMs(): Long = lockPolicy.cooldownRemainingMs()

    /** 助记词恢复同走 Default（内部 runBlocking + PBKDF2，裁决②） */
    suspend fun recoverWithMnemonic(words: String): Boolean =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            lockPolicy.recoverWithMnemonic(words)
        }

    /**
     * 重置双轨之「抹除」轨道（D-17，二次确认+输入 DELETE 由 UI 把关）。
     * PIN 哈希经 PinLock.clearAllPins 抹除；Keystore 主密钥抹除归 data（VaultDI.reset 链路）。
     */
    fun eraseAll() = viewModelScope.launch {
        runCatching { AppBridge.pin.clearAllPins() }
        repo.save(VaultData())
        settings.setSecurity(security.value.copy(wizardDone = false))
        _pinConfigured.value = false
        _session.update { SessionFlags(wizardDone = false, locked = true) }
    }

    // ── PIN 管理面（向导/设置；PinLock 具体 setter） ──

    fun setRealPin(pin: String) = viewModelScope.launch {
        withContext(kotlinx.coroutines.Dispatchers.Default) { AppBridge.pin.setRealPin(pin) }
        refreshPinConfigured()
    }

    /** 设置页改 PIN 的旧 PIN 校验：纯 verify，不触发解锁路由（GlobalLock 无副作用） */
    suspend fun verifyPinForChange(pin: String): PinOutcome =
        withContext(Dispatchers.Default) { lockPolicy.verifyPin(pin) }

    /** SettingsScreen SAF 写入的暂存字节（Compose launcher 回调无法 suspend） */
    @Volatile
    var pendingExport: ByteArray? = null

    fun setFakePin(pin: String) = viewModelScope.launch {
        withContext(kotlinx.coroutines.Dispatchers.Default) { AppBridge.pin.setFakePin(pin) }
        refreshPinConfigured()
    }

    fun clearFakePin() = viewModelScope.launch { AppBridge.pin.clearFakePin() }

    /** 助记词生成（core.Mnemonic 纯函数；仅 pinMode=MNEMONIC 轨道下 UI 主动调用） */
    fun generateMnemonic(): String = com.lrxstudio.forgeauth.core.Mnemonic.generate()

    /** D-17 双轨切换（委托 data pinMode） */
    fun setMnemonicTrack(enabled: Boolean) = viewModelScope.launch {
        (settings as? DataSettingsBridge)?.setMnemonicTrack(enabled)
    }

    // ── 主屏交互 ──

    fun setQuery(q: String) = _home.update { it.copy(query = q) }

    fun toggleCollapse(groupId: String) = _home.update {
        it.copy(collapsed = it.collapsed.symmetricBalance(groupId))
    }

    private fun Set<String>.symmetricBalance(id: String) =
        if (contains(id)) minus(id) else plus(id)

    fun toggleReveal(id: String) = _home.update { it.copy(revealed = it.revealed.toggleIn(id)) }

    /** 集合成员切换（显形/勾选共用） */
    private fun Set<String>.toggleIn(id: String) =
        if (id in this) minus(id) else plus(id)

    fun toggleSelect(id: String) = _home.update {
        val sel = it.selected.toggleIn(id)
        it.copy(selected = sel)
    }

    fun exitSelection() = _home.update { it.copy(selected = emptySet()) }

    fun unlockAccountRow(id: String) = _home.update { it.copy(unlockedIds = it.unlockedIds.plus(id)) }

    /**
     * 行点击语义（D-16 + 任务书）：
     * requireUnlock 且未放行 → 需逐账目解锁（页面先弹生物）；
     * maskCodes 开且未显形 → 显形；
     * autoCopy 开 → 复制 + toast + 剪贴板自毁。
     * 返回执行动作供页面映射文案。
     */
    fun onRowTap(a: OtpAccount): RowTapResult {
        val s = security.value
        if (a.requireUnlock && !_home.value.unlockedIds.contains(a.id)) return RowTapResult.NeedAccountUnlock
        if (s.autoCopy) {
            copyCode(a)
            return RowTapResult.Copied
        }
        if (s.maskCodes && !_home.value.revealed.contains(a.id)) {
            toggleReveal(a.id)
            return RowTapResult.Revealed
        }
        if (s.maskCodes) { toggleReveal(a.id); return RowTapResult.Masked }
        copyCode(a)
        return RowTapResult.Copied
    }

    enum class RowTapResult { Copied, Revealed, Masked, NeedAccountUnlock }

    /** 复制 + usageStats 自动记录 + ClipboardGuardService（§5） */
    fun copyCode(a: OtpAccount) = viewModelScope.launch {
        val ctx = getApplication<Application>()
        val code = CodeEngineHolder.current.codeFor(a, System.currentTimeMillis() / 1000)
        ctx.getSystemService(Context.CLIPBOARD_SERVICE)
            ?.let { it as ClipboardManager }
            ?.setPrimaryClip(ClipData.newPlainText("OTP", code))
        IntegrationHooks.clipboardGuard(ctx, security.value.clipboardClearSec)
        _events.tryEmit(UiEvent.Copied)
        mutate { d ->
            d.copy(accounts = d.accounts.map {
                if (it.id == a.id) it.copy(copyCount = it.copyCount + 1, lastUsedAt = System.currentTimeMillis())
                else it
            })
        }
    }

    /** HOTP 行内 +1 */
    fun hotpAdvance(id: String) = mutate { d ->
        d.copy(accounts = d.accounts.map { if (it.id == id) it.copy(counter = it.counter + 1) else it })
    }

    // ── 增删改 ──

    fun saveAccount(a: OtpAccount) = mutate { d ->
        val exists = d.accounts.any { it.id == a.id }
        d.copy(
            accounts = if (exists) d.accounts.map { if (it.id == a.id) a else it }
                       else d.accounts + a.copy(sortOrder = d.accounts.size),
        )
    }

    /** 软删 → 回收站（deletedAt 时间戳；30 天清空规则在 data/domain） */
    fun softDelete(ids: Set<String>) = mutate { d ->
        val now = System.currentTimeMillis()
        d.copy(accounts = d.accounts.map { if (ids.contains(it.id)) it.copy(deletedAt = now) else it })
    }.also { exitSelection() }

    fun restore(id: String) = mutate { d ->
        d.copy(accounts = d.accounts.map { if (it.id == id) it.copy(deletedAt = 0L) else it })
    }

    fun purge(ids: Set<String>) = mutate { d ->
        d.copy(accounts = d.accounts.filterNot { ids.contains(it.id) })
    }

    fun moveGroup(ids: Set<String>, groupId: String) = mutate { d ->
        d.copy(accounts = d.accounts.map { if (ids.contains(it.id)) it.copy(groupId = groupId) else it })
    }.also { exitSelection() }

    fun setAccountLock(ids: Set<String>, locked: Boolean) = mutate { d ->
        d.copy(accounts = d.accounts.map { if (ids.contains(it.id)) it.copy(requireUnlock = locked) else it })
    }.also { exitSelection() }

    fun setDecoyVisible(ids: Set<String>, visible: Boolean) = mutate { d ->
        d.copy(accounts = d.accounts.map { if (ids.contains(it.id)) it.copy(decoyVisible = visible) else it })
    }.also { exitSelection() }

    fun createGroup(name: String) = viewModelScope.launch {
        mutate { d ->
            val gid = "g_" + System.currentTimeMillis().toString(36)
            d.copy(groups = d.groups + VaultGroup(gid, name, d.groups.size))
        }
    }

    /**
     * 批量导出选中项为标准 URI 文本（D-09；AppBridge.backup = VaultDI.gateway 已装配）。
     * SAF 文件写入由页面 launcher 完成（§5：ACTION_CREATE_DOCUMENT，无存储权限）。
     */
    fun exportSelected(ids: Set<String>, write: (ByteArray) -> Unit) = viewModelScope.launch {
        runCatching { withContext(Dispatchers.IO) { AppBridge.backup.exportOtpauthUris(ids.toList()) } }
            .onSuccess { write(it.toByteArray()) }
            .onFailure { _events.tryEmit(UiEvent.Message("__export_failed__")) }
    }

    /**
     * 加密/明文备份导出（D-09；core Backup 走 PBKDF2，IO 线程，裁决②同源约束）。
     */
    fun exportVault(password: CharArray?, plaintext: Boolean, write: (ByteArray) -> Unit) =
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { AppBridge.backup.exportVault(password, plaintext) }
            }.onSuccess(write).onFailure {
                _events.tryEmit(UiEvent.Message("__export_failed__"))
            }
        }

    /**
     * SAF 选文件导入（D-09 各格式嗅探；uri 由页面 launcher 授权）。
     * done(成功, 本地化文案由页面映射)
     */
    fun importFrom(uri: android.net.Uri, done: (Boolean, String) -> Unit) = viewModelScope.launch {
        val ctx = getApplication<Application>()
        val result = runCatching {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("uri 不可读")
            AppBridge.backup.detectFormat(bytes) // 嗅探日志用；importVault 内部再分发
            withContext(Dispatchers.IO) { AppBridge.backup.importVault(bytes, null) }
        }
        result.onSuccess { data ->
            data.accounts.forEach { a -> saveAccount(a.copy(id = a.id.ifEmpty { java.util.UUID.randomUUID().toString() })) }
            data.groups.forEach { g -> createGroup(g.name) }
            done(true, "ok")
        }.onFailure {
            done(false, "fail")
        }
    }

    fun togglePinned(id: String) = mutate { d ->
        d.copy(accounts = d.accounts.map { if (it.id == id) it.copy(pinned = !it.pinned) else it })
    }

    // ── 设置写回 ──

    fun setAppearance(a: ForgeAppearance) = viewModelScope.launch { settings.setAppearance(a) }
    fun updateSecurity(block: (SecuritySettings) -> SecuritySettings) = viewModelScope.launch {
        settings.setSecurity(block(security.value))
    }

    /** 显示码字符串（打码规则在此集中：maskCodes 且未显形 → •） */
    fun displayCode(a: OtpAccount, epochSec: Long, s: SecuritySettings, revealed: Boolean): String =
        if (s.maskCodes && !revealed) maskCode(a)
        else formatCode(CodeEngineHolder.current.codeFor(a, epochSec), a.type)

    private fun mutate(block: (VaultData) -> VaultData) = viewModelScope.launch {
        val cur = repo.load()
        repo.save(block(cur))
    }
}

/** 码引擎持有（TODO(S-08 对接)：core/otp 就绪后由 AppBridge 装配处替换为 core 实现） */
object CodeEngineHolder {
    @Volatile
    var current: CodeEngine = CoreCodeEngine // 对接 pass：core/otp 已落盘
}

/** 会话路由标志（进程级，不落盘） */
data class SessionFlags(
    val wizardDone: Boolean? = null,  // null → 用 settings 首查
    val locked: Boolean = true,
    val decoyMode: Boolean = false,   // C-01：影响设置页过滤
)
