package com.lrxstudio.forgeauth.ui.screens.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.lrxstudio.forgeauth.R
import com.lrxstudio.forgeauth.core.OtpAccount
import com.lrxstudio.forgeauth.ui.state.ForgeViewModel
import com.lrxstudio.forgeauth.ui.theme.ForgeCard
import com.lrxstudio.forgeauth.ui.theme.ForgeDimens
import com.lrxstudio.forgeauth.ui.theme.ForgeEmptyState
import com.lrxstudio.forgeauth.ui.theme.ForgeSegmented
import com.lrxstudio.forgeauth.ui.theme.ForgeSpacing
import com.lrxstudio.forgeauth.ui.theme.ForgeTopBar
import com.lrxstudio.forgeauth.ui.theme.ForgeType
import com.lrxstudio.forgeauth.ui.theme.forgeColors
import java.text.DateFormat
import java.util.Date

/**
 * 使用统计小页（D-13：copyCount/lastUsed 排序列表）。
 * 数据面 = OtpAccount.usageStats（自动记录在仓库写入路径，UI 只展示）。
 */
@Composable
fun StatsScreen(vm: ForgeViewModel, nav: NavHostController) {
    val all by vm.stats.collectAsState()
    val cs = forgeColors
    var byCopies by remember { mutableStateOf(true) }

    // 双排序视图（copyCount 降序 / lastUsedAt 降序）
    val list = remember(all, byCopies) {
        if (byCopies) all.sortedByDescending { it.copyCount }
        else all.sortedByDescending { it.lastUsedAt }
    }

    Column(Modifier.fillMaxSize().background(cs.background)) {
        ForgeTopBar(
            title = stringResource(R.string.stats_title),
            subtitle = stringResource(R.string.stats_sub),
            onBack = { nav.popBackStack() },
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ForgeSpacing.sp3, vertical = ForgeSpacing.sp2),
        ) {
            ForgeSegmented(
                options = listOf(
                    stringResource(R.string.stats_by_copies),
                    stringResource(R.string.stats_by_recent),
                ),
                selectedIndex = if (byCopies) 0 else 1,
                onSelect = { byCopies = it == 0 },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (list.isEmpty()) {
            ForgeEmptyState(
                title = stringResource(R.string.stats_empty),
                desc = stringResource(R.string.stats_empty_desc),
                actionLabel = stringResource(R.string.common_back),
                onAction = { nav.popBackStack() },
                glyph = "📊",
            )
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().padding(horizontal = ForgeSpacing.sp3),
                verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
            ) {
                items(list, key = { "s_${it.id}" }) { acc ->
                    StatsRow(acc)
                }
            }
        }
    }
}

@Composable
private fun StatsRow(account: OtpAccount) {
    val cs = forgeColors
    ForgeCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(ForgeDimens.rowH)
                .padding(horizontal = ForgeSpacing.sp3),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
        ) {
            Text(account.icon.ifEmpty { "🔑" }, fontSize = 19.sp)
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
                    account.lastUsedAt.takeIf { it > 0 }
                        ?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) }
                        ?: "",
                    fontSize = ForgeType.fs12,
                    color = cs.text3,
                )
            }
            // 复制次数 32→24 等宽（字阶表内取 24）
            Text(
                "${account.copyCount}",
                fontSize = ForgeType.fs24,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = cs.accent,
            )
            Text(
                stringResource(R.string.stats_times),
                fontSize = 10.sp,
                color = cs.text3,
            )
        }
    }
}
