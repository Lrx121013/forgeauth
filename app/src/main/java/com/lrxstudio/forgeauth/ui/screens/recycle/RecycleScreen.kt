package com.lrxstudio.forgeauth.ui.screens.recycle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.lrxstudio.forgeauth.R
import com.lrxstudio.forgeauth.core.OtpAccount
import com.lrxstudio.forgeauth.ui.state.ForgeViewModel
import com.lrxstudio.forgeauth.ui.theme.ForgeButton
import com.lrxstudio.forgeauth.ui.theme.ForgeButtonVariant
import com.lrxstudio.forgeauth.ui.theme.ForgeCard
import com.lrxstudio.forgeauth.ui.theme.ForgeDialog
import com.lrxstudio.forgeauth.ui.theme.ForgeDimens
import com.lrxstudio.forgeauth.ui.theme.ForgeEmptyState
import com.lrxstudio.forgeauth.ui.theme.ForgeSpacing
import com.lrxstudio.forgeauth.ui.theme.ForgeTopBar
import com.lrxstudio.forgeauth.ui.theme.ForgeType
import com.lrxstudio.forgeauth.ui.theme.forgeColors
import kotlin.math.ceil

/** 回收站（spec §5：deletedAt 非空 → 30 天自动清空；列表 + 恢复/彻底删除） */
@Composable
fun RecycleScreen(vm: ForgeViewModel, nav: NavHostController) {
    val items by vm.recycle.collectAsState()
    var purgeTarget by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().background(forgeColors.background)) {
        ForgeTopBar(
            title = stringResource(R.string.recycle_title),
            subtitle = stringResource(R.string.recycle_sub),
            onBack = { nav.popBackStack() },
        )
        if (items.isEmpty()) {
            ForgeEmptyState(
                title = stringResource(R.string.recycle_empty_title),
                desc = stringResource(R.string.recycle_empty_desc),
                actionLabel = stringResource(R.string.common_back),
                onAction = { nav.popBackStack() },
                glyph = "🗑",
            )
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().padding(horizontal = ForgeSpacing.sp3),
                verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
            ) {
                items(items, key = { it.id }) { acc ->
                    RecycleRow(
                        account = acc,
                        onRestore = { vm.restore(acc.id) },
                        onPurge = { purgeTarget = acc.id },
                    )
                }
            }
        }
    }

    // §5 破坏性操作二次确认
    ForgeDialog(
        visible = purgeTarget != null,
        onDismiss = { purgeTarget = null },
        title = stringResource(R.string.recycle_purge_title),
        text = stringResource(R.string.recycle_purge_desc),
        confirmLabel = stringResource(R.string.recycle_purge),
        danger = true,
        onConfirm = { purgeTarget?.let { vm.purge(setOf(it)) }; purgeTarget = null },
    )
}

@Composable
private fun RecycleRow(account: OtpAccount, onRestore: () -> Unit, onPurge: () -> Unit) {
    val cs = forgeColors
    val daysLeft = daysUntilPurge(account.deletedAt)
    ForgeCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(ForgeDimens.rowH)
                .padding(horizontal = ForgeSpacing.sp3),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
        ) {
            Text(account.icon.ifEmpty { "🗑" }, fontSize = 19.sp)
            Column(Modifier.weight(1f)) {
                Text(
                    account.label,
                    fontSize = ForgeType.fs16,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.text1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.recycle_days_left, daysLeft),
                    fontSize = ForgeType.fs12,
                    // 临期 ≤3 天转 error 强调（30 天规则提示）
                    color = if (daysLeft <= 3) cs.error else cs.text3,
                )
            }
            ForgeButton(
                text = stringResource(R.string.recycle_restore),
                onClick = onRestore,
                variant = ForgeButtonVariant.GHOST,
            )
            Spacer(Modifier.size(ForgeSpacing.sp1))
            ForgeButton(
                text = stringResource(R.string.recycle_purge),
                onClick = onPurge,
                variant = ForgeButtonVariant.DANGER,
            )
        }
    }
}

/**
 * 剩余天数：30 天规则常量口径在 spec §5；
 * 数值源应属 domain（30 天清空器归 data 定时任务），UI 仅显示派生倒计时。
 * TODO(S-08 跟进)：改由 repo 提供 remainingDays 字段后删除本地换算。
 */
private fun daysUntilPurge(deletedAt: Long, nowMs: Long = System.currentTimeMillis()): Int {
    val ms = deletedAt + DAY_MS * PURGE_DAYS - nowMs
    return if (ms <= 0) 0 else ceil(ms / DAY_MS.toDouble()).toInt()
}

private const val DAY_MS = 86_400_000L
private const val PURGE_DAYS = 30
