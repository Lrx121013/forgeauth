package com.lrxstudio.forgeauth

import android.app.Application
import com.lrxstudio.forgeauth.data.VaultDI
import com.lrxstudio.forgeauth.data.cloud.CloudDI
import com.lrxstudio.forgeauth.ui.state.AppBridge

/**
 * 应用骨架（单 Activity 宿主）。
 *
 * 装配顺序（C-11 起恢复纯 onCreate 装配；EMAS/Sophix 已全线撤除）：
 *   1. VaultDI.init(this) —— data 单例图，必须最先；
 *   2. AppBridge.attach(this) —— UI 依赖面切真实实现；
 *   3. CloudDI.init(this) —— Supabase 云模块（C-12），必须晚于 VaultDI.init。
 * 未 init 的任何依赖访问都会抛 IllegalStateException（数据层「明确报错」原则）。
 */
class ForgeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        com.lrxstudio.forgeauth.integration.CrashReporter.install(this) // 第一行：兜住后续全部装配期异常
        VaultDI.init(this)
        AppBridge.attach(this)
        CloudDI.init(this)   // C-12 云模块（零 IO，云未就绪也安全）
    }
}
