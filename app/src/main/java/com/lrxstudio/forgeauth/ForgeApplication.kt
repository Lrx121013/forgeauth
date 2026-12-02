package com.lrxstudio.forgeauth

import android.app.Application
import com.lrxstudio.forgeauth.ui.state.AppBridge

/**
 * 应用骨架（单 Activity 入口的宿主）。
 *
 * TODO(S-08 对接)：forge-data 的 data/VaultDI.kt 落盘后，在此完成装配：
 *   AppBridge.provider = object : BridgeProvider {
 *       override val vault = VaultDI.vaultRepository(this)
 *       override val lock = VaultDI.lockPolicy(this)
 *       override val backup = VaultDI.backupBridge(this)
 *       override val sync = VaultDI.syncProvider()          // O-01 noop
 *       override val settings = VaultDI.settings(this)      // A-10 DataStore
 *   }
 * 名称以 VaultDI 实际 API 为准（不发明接口名；差异报 lead，R-11）。
 */
class ForgeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // 开发期：AppBridge.provider 保持 FakeBridgeProvider（内存示例数据）。
        // 装配真实依赖仅需替换 provider —— UI 全链路零改动。
    }
}
