package com.lrxstudio.forgeauth

import android.app.Application
import com.lrxstudio.forgeauth.data.VaultDI
import com.lrxstudio.forgeauth.ui.state.AppBridge

/**
 * 应用骨架（单 Activity 宿主）。
 *
 * 装配顺序（lead 裁决 ⑤）：
 *   1. VaultDI.init(this) —— 必须最先（内部 warm GlobalLock、建单例图，不做 IO）；
 *   2. AppBridge.attach(this) —— UI 依赖面切换到 data 真实实现。
 * 未 init 的任何依赖访问都会抛 IllegalStateException（数据层「明确报错」原则，UI 不 catch）。
 */
class ForgeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        VaultDI.init(this)
        AppBridge.attach(this)
    }
}
