package com.lrxstudio.forgeauth.ui.state

import com.lrxstudio.forgeauth.ui.theme.ForgeAppearance
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 设置契约（spec A-10：DataStore(Preferences) 持久化，由 forge-data 在 data/ 落地）。
 *
 * TODO(S-08 对接)：data/VaultDI.kt 出现后——
 *   1. 本接口的持久化实现迁移到 data 层（DataStore）；
 *   2. AppBridge.settings 改指向 VaultDI.settings()，不新增仓库接口名；
 *   3. ui 只通过本契约读写，字段名以 data 成员最终定义对齐（R-11 若命名冲突问 lead）。
 *
 * 字段来源：spec §5/§2 D-07/D-13/D-16 + §9 C-01。
 */
interface SettingsStore {
    val appearance: StateFlow<ForgeAppearance>
    val security: StateFlow<SecuritySettings>

    suspend fun setAppearance(a: ForgeAppearance)
    suspend fun setSecurity(s: SecuritySettings)
}

/**
 * 安全/行为类设置（UI 需要的只读面；真源在 data 层加密存储）。
 * 冷却秒数等业务规则不在这里（在 LockPolicy，spec §5）。
 */
data class SecuritySettings(
    /** D-16 默认打码显示+点击显形 */
    val maskCodes: Boolean = true,
    /** D-16 点行=复制（autoCopy 开时） */
    val autoCopy: Boolean = false,
    /** §5 剪贴板自毁：复制后 N 秒清空（30/60/120/0=关） */
    val clipboardClearSec: Int = 60,
    /** §5 防截屏 FLAG_SECURE 全局开 */
    val blockScreenshots: Boolean = true,
    /** D-11 生物解锁 */
    val biometricEnabled: Boolean = false,
    /** 首启 6 步向导完成标记（D-19） */
    val wizardDone: Boolean = false,
    /** 界面语言覆盖："zh"/"en"；null=跟随系统（D-05） */
    val languageTag: String? = null,
    /** D-17 助记词恢复轨道开启 */
    val mnemonicEnabled: Boolean = false,
    /** PIN 是否已设置（data 层以验证器查询为准，这里仅 UI 路由缓存） */
    val pinConfigured: Boolean = false,
)

/**
 * 开发期内存实现（数据不落盘！TODO(S-08 对接) 换 data 层 DataStore 实现）。
 */
class InMemorySettingsStore(initialAppearance: ForgeAppearance = ForgeAppearance()) : SettingsStore {
    private val _appearance = MutableStateFlow(initialAppearance)
    override val appearance: StateFlow<ForgeAppearance> = _appearance.asStateFlow()
    private val _security = MutableStateFlow(SecuritySettings())
    override val security: StateFlow<SecuritySettings> = _security.asStateFlow()

    override suspend fun setAppearance(a: ForgeAppearance) { _appearance.value = a }
    override suspend fun setSecurity(s: SecuritySettings) { _security.value = s }
}
