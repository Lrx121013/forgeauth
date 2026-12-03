package com.lrxstudio.forgeauth

import android.app.Application
import android.content.Context
import com.lrxstudio.forgeauth.data.cloud.CloudDI
import com.lrxstudio.forgeauth.data.VaultDI
import com.lrxstudio.forgeauth.integration.EmasInit
import com.lrxstudio.forgeauth.ui.state.AppBridge

/**
 * 应用骨架（单 Activity 宿主）。
 *
 * 装配顺序（lead 裁决 ⑤ + C-08 forge-cloud §3a）：
 *   0. attachBaseContext：Sophix 必须最先（EMAS 文档要求，且在 super 前用入参
 *      base 读 assets——此时 this.assets 尚不可用，EmasInit 已按此设计）；
 *      无 SDK/无凭据 json 时反射静默跳过，离线路径零破坏。
 *   1. VaultDI.init(this) —— data 单例图；
 *   2. AppBridge.attach(this) —— UI 依赖面切真实实现；
 *   3. CloudDI.init(this) —— 云模块（C-08），必须晚于 VaultDI.init；
 *   4. EmasInit.feedback(this) —— 反馈入口（当前依赖注释态=空操作，C-09）。
 * 未 init 的任何依赖访问都会抛 IllegalStateException（数据层「明确报错」原则）。
 */
class ForgeApplication : Application() {
    override fun attachBaseContext(base: Context) {
        EmasInit.sophix(this, base) // C-08 D-26，必须在 super 之前
        super.attachBaseContext(base)
    }

    override fun onCreate() {
        super.onCreate()
        VaultDI.init(this)
        AppBridge.attach(this)
        CloudDI.init(this)
        EmasInit.feedback(this)
    }
}
