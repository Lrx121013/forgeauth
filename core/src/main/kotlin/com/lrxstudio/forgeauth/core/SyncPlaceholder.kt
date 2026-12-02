package com.lrxstudio.forgeauth.core

/**
 * 同步空实现（spec O-01 / D-10：v1 零网络，Supabase 走 v1.1 变更流程）。
 * data 层装配 VaultRepository 时注入本对象即可保持接口在位。
 */
object NoopSyncProvider : SyncProvider {
    override val id: String get() = "noop"

    override suspend fun push(snapshot: VaultData): Result<Unit> = Result.success(Unit)

    override suspend fun pull(): Result<VaultData> =
        Result.failure(NotImplementedError("ForgeAuth v1 纯本地（D-10）；云端同步为 v1.1 预留接口"))
}
