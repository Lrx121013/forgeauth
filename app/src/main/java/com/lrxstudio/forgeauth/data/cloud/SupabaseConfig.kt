package com.lrxstudio.forgeauth.data.cloud

/**
 * Supabase 连接配置（C-12）。
 *
 * 两级来源：内置默认（本对象常量，编译进包）→ [CloudPrefs] 运行时覆盖
 * （设置页可改，换项目/CI 自编译场景）。**anon/publishable key 按 Supabase
 * 设计即公开值**（访问必过 RLS，vaults 行策略绑 auth.uid()），入仓库安全；
 * **service_role 永不进客户端/仓库**（教程 §4 红线）。
 *
 * key 缺省/无效时云模块整体惰性禁用：[isReady]=false → UI 置灰指向教程；
 * key 无效（401 Invalid API key）由 [SupabaseHttp] 映射 KEY_BAD 可读错误。
 */
data class SupabaseConfig(val url: String, val anonKey: String) {

    /** 两项齐备才允许发请求（空 = 惰性禁用，不发网络）。 */
    val isReady: Boolean get() = url.isNotBlank() && anonKey.isNotBlank()

    /** PostgREST / GoTrue 共用的 REST 根（去尾斜杠）。 */
    fun endpoint(): String = url.trimEnd('/')

    companion object {
        /** 项目 qlvulemjogplsipihuxz（用户裁决 C-12，2026-12-03）。 */
        const val DEFAULT_URL = "https://qlvulemjogplsipihuxz.supabase.co"

        /**
         * Publishable anon key —— 设计为客户端公开（RLS 兜底）；
         * forge-cloud 实测 /auth/v1/health=200、未建表返回 404 PGRST205（链路通）。
         */
        const val DEFAULT_ANON_KEY = "sb_publishable_MASGVfYyyGMa0rEBi1G1pg_Zy5BeJjM"
    }
}
