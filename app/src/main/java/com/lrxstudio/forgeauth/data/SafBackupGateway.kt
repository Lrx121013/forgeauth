package com.lrxstudio.forgeauth.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.lrxstudio.forgeauth.core.Backup
import com.lrxstudio.forgeauth.core.BackupBridge
import com.lrxstudio.forgeauth.core.OtpAccount
import com.lrxstudio.forgeauth.core.VaultData
import com.lrxstudio.forgeauth.core.VaultGroup
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * SAF 备份网关（D-09 / spec §5：备份走系统 SAF，无存储权限；A-06 自有格式 + 嗅探各源）。
 *
 * 职责划分（严格按 core/Contracts.kt）：
 *  - 真正的编解码 / 格式嗅探 / otpauth 生成全部**转调 core.Backup**（forge-core 实现）。
 *  - 本类只做两件事：① SAF 的 Uri↔ByteArray IO（contentResolver）；② 导入后的**本地优先合并**
 *    （spec 指派：按 id+label 去重、保留本地 sortOrder）。
 *
 * ── UI 对接契约 ────────────────────────────────────────────────────────
 *  导出：
 *    val bytes = gateway.exportVault(password, plaintext)         // BackupBridge 方法
 *    val uri = SAF.createDocument(...) 已选好的目标 Uri
 *    gateway.writeToUri(uri, bytes)
 *    或直接： gateway.exportToUri(password, plaintext, uri)
 *  导入：
 *    val uri = 用户经 ACTION_OPEN_DOCUMENT 选中的文件
 *    val format = gateway.detectFormat(gateway.readFromUri(uri))   // 可选，供先弹口令框/预览
 *    val merged = gateway.importVault(gateway.readFromUri(uri), password)  // 已合并，含本地
 *    repo.save(merged)                                            // 由 UI 决定何时落盘
 *
 *  合并规则（本类裁决，可回 lead 复核）：
 *    重复判定 = id 相同 **或** label（忽略大小写/首尾空白）相同。
 *    重复时保留**本地**条目（其 sortOrder / counter / usageStats 不变），不覆盖；
 *    仅把「本地没有的新条目」追加到列表尾部，sortOrder 从本地最大值之后续排。
 *    分组按 name（忽略大小写）合并，保留本地 groupId。
 *
 *  ⚠ 合并只返回内存结果，不自动写库——写盘时机由 UI（确认弹窗后）调用 repo.save 决定。
 * ──────────────────────────────────────────────────────────────────────
 */
class SafBackupGateway(
    context: Context,
    private val repo: VaultFileStore,
) : BackupBridge {

    private val appContext = context.applicationContext
    private val resolver get() = appContext.contentResolver

    // ── BackupBridge 实现 ────────────────────────────────────────────────

    override suspend fun exportVault(password: CharArray?, plaintext: Boolean): ByteArray {
        val vault = currentVault()
        return Backup.encode(vault, password, plaintext)
    }

    override suspend fun importVault(bytes: ByteArray, password: CharArray?): VaultData {
        val incoming = decodeIncoming(bytes, password)
        return mergeLocalFirst(currentVault(), incoming)
    }

    override suspend fun exportOtpauthUris(ids: List<String>?): String =
        Backup.toOtpauthUris(currentVault(), ids)

    override fun detectFormat(bytes: ByteArray): String = Backup.detect(bytes)

    // ── SAF IO ──────────────────────────────────────────────────────────

    /** 读 SAF Uri 全部字节（ACTION_OPEN_DOCUMENT 结果）。 */
    suspend fun readFromUri(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IOException("无法打开输入流：$uri")
    }

    /** 写 SAF Uri（ACTION_CREATE_DOCUMENT 结果，mode="w" 覆盖）。 */
    suspend fun writeToUri(uri: Uri, bytes: ByteArray): Unit = withContext(Dispatchers.IO) {
        resolver.openOutputStream(uri, "w")?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: throw IOException("无法打开输出流：$uri")
        Unit
    }

    /** 便捷：导出直写目标 Uri（一次挂起完成）。 */
    suspend fun exportToUri(password: CharArray?, plaintext: Boolean, uri: Uri) {
        writeToUri(uri, exportVault(password, plaintext))
    }

    /** 便捷：从 Uri 导入并合并（不落盘，返回合并结果给 UI 预览/确认）。 */
    suspend fun importFromUri(uri: Uri, password: CharArray?): VaultData =
        importVault(readFromUri(uri), password)

    // ── 内部 ────────────────────────────────────────────────────────────

    private suspend fun decodeIncoming(bytes: ByteArray, password: CharArray?): VaultData {
        val format = Backup.detect(bytes)
        return if (format == "forgeauth") Backup.decode(bytes, password)
        else Backup.parseForeign(bytes, format, password)
    }

    private suspend fun currentVault(): VaultData = repo.load()

    /** 本地优先合并：保留本地条目与 sortOrder，只追加新条目/新分组（单遍循环，incoming 内部也去重）。 */
    private fun mergeLocalFirst(local: VaultData, incoming: VaultData): VaultData {
        val seenLabels = local.accounts.mapTo(mutableSetOf()) { labelKey(it.label) }
        val seenIds = local.accounts.mapTo(mutableSetOf()) { it.id }
        var nextOrder = (local.accounts.maxOfOrNull { it.sortOrder } ?: 0) + 1

        val additions = ArrayList<OtpAccount>()   // 需要 import core.OtpAccount
        for (acc in incoming.accounts) {
            val lk = labelKey(acc.label)
            if (acc.id in seenIds || lk in seenLabels) continue   // 重复 → 保留本地
            additions += acc.copy(sortOrder = nextOrder++)
            seenIds += acc.id; seenLabels += lk
        }

        // 分组按 name（忽略大小写）合并
        val localGroupNames = local.groups.mapTo(mutableSetOf()) { it.name.lowercase().trim() }
        val newGroups = incoming.groups.filter { it.name.lowercase().trim() !in localGroupNames }
            .map { VaultGroup(id = it.id, name = it.name, order = it.order) }

        return local.copy(
            accounts = local.accounts + additions,
            groups = local.groups + newGroups,
            updatedAt = System.currentTimeMillis(),
        )
    }

    private fun labelKey(label: String): String = label.trim().lowercase()

    companion object {
        /** 供 UI 构造「选择要导入的文件」意图（ACTION_OPEN_DOCUMENT，多选关）。 */
        fun openDocumentIntent(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            // 常见备份/文本 MIME 放白名单，其余 * 允许（个别 SAF 客户端支持 EXTRA_MIME_TYPES）
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("application/json", "application/octet-stream", "text/plain"),
            )
        }

        /** 供 UI 构造「导出文件保存位置」意图。 */
        fun createDocumentIntent(suggestedName: String, mime: String = "application/octet-stream"): Intent =
            Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = mime
                putExtra(Intent.EXTRA_TITLE, suggestedName)
            }
    }
}
