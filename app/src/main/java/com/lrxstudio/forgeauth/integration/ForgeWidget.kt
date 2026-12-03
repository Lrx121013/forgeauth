package com.lrxstudio.forgeauth.integration

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lrxstudio.forgeauth.MainActivity
import com.lrxstudio.forgeauth.R
import com.lrxstudio.forgeauth.core.Otp
import com.lrxstudio.forgeauth.core.OtpAccount
import com.lrxstudio.forgeauth.data.SettingsStore
import com.lrxstudio.forgeauth.data.VaultDI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 主屏单卡 Widget（D-12 / 验收 A-13）。选中账目：第一个 pinned，其次 sortOrder 最小（过滤软删）。
 *
 * 显示规则（C-03 裁决，A-13 优先级最高）：
 *  - [GlobalLock] 锁定态 → **一律打码**（锁外永不显明文），点开进 App 认证。
 *  - 未锁 & widgetMode=PLAIN  → 明文码 + 倒计时进度条（默认，兑现 D-12「不进 App 看码」）。
 *  - 未锁 & widgetMode=MASKED → 打码 + 点开 App 解锁。
 *
 * ── UI 对接契约 ────────────────────────────────────────────────────────
 *  - 认证通过（[GlobalLock.unlock]）后 GlobalLock 已自动 [updateAll]，UI 不必再刷。
 *  - 账目增删 / 改置顶后想立刻反映：`ForgeWidget.updateAll(context)`。
 *  - 点击卡片 → 打开 [MainActivity]。
 *
 * ⚠ 已知限制（登记 C-05 待用户复核）：
 *  1) 无 30s 自动刷新：`updatePeriodMillis=0` + 不引 WorkManager。渲染时按「当前时刻」算码/进度，
 *     两次刷新（点击、解锁、数据变更主动刷）之间不实时走动。
 *  2) 倒计时为**线性条**非 §7 圆环：glance 1.1.1 无 Canvas 稳定路径（本环境已核 AAR 源）。
 *  3) glance 1.1.1 RowScope 无比例 weight（仅 defaultWeight 二值展开）→ 进度条宽度由
 *     `GlanceAppWidgetManager.getAppWidgetSizes(id)` 实际卡宽按分数换算 Dp（C-13 后 API 事实）。
 */
class ForgeWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // init 幂等：Widget 早于 Application.onCreate 渲染的极端场景也能自举
        val graph = runCatching { VaultDI.init(context) }.getOrNull()

        val account: OtpAccount? = graph?.let { g ->
            runCatching {
                g.repo.load().accounts
                    .filter { it.deletedAt == 0L }
                    .sortedWith(compareByDescending<OtpAccount> { it.pinned }.thenBy { it.sortOrder })
                    .firstOrNull()
            }.getOrNull()
        }
        val widgetMode: SettingsStore.WidgetMode? =
            graph?.let { runCatching { it.settings.snapshot().widgetMode }.getOrNull() }
        val locked = GlobalLock.lockedNow

        // 实际卡宽（渲染后减 2×12dp 内边距得内容宽）；拿不到时按 minWidth 160 兜底
        val cardWidthDp = runCatching {
            GlanceAppWidgetManager(context).getAppWidgetSizes(id).maxOfOrNull { it.width }
        }.getOrNull() ?: 160.dp

        provideContent { Card(account, widgetMode, locked, (cardWidthDp - 24.dp).coerceAtLeast(40.dp)) }
    }

    @Composable
    private fun Card(
        account: OtpAccount?,
        widgetMode: SettingsStore.WidgetMode?,
        locked: Boolean,
        contentWidth: androidx.compose.ui.unit.Dp,
    ) {
        val ctx = LocalContext.current
        val plain = !locked && widgetMode == SettingsStore.WidgetMode.PLAIN
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(ColorProvider(CARD_BG))
                .padding(12.dp)
                .clickable(actionStartActivity<MainActivity>()),
        ) {
            // 顶部：账号名（defaultWeight 撑开，秒数自然靠右）
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                Text(
                    text = account?.let { it.issuer.ifBlank { it.label } }
                        ?: ctx.getString(R.string.app_name),
                    style = TextStyle(color = ColorProvider(COLOR_SUB), fontSize = 12.sp),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                if (account != null && plain) {
                    Text(
                        text = "${account.left()}s",
                        style = TextStyle(color = ColorProvider(COLOR_SUB), fontSize = 12.sp),
                    )
                }
            }

            // 中部：码（明文 / 打码）；glance Text 无 textAlign 参数，对齐走 TextStyle
            Spacer(modifier = GlanceModifier.height(6.dp))
            val shown = when {
                account == null -> "—"
                locked -> mask(codeOf(account))                 // 锁定：强制打码（A-13）
                plain -> codeOf(account)                        // PLAIN 明文
                else -> mask(codeOf(account))                   // MASKED
            }
            Text(
                text = shown,
                style = TextStyle(
                    color = ColorProvider(if (plain) COLOR_CODE else COLOR_SUB),
                    fontSize = if (account == null) 20.sp else 26.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
                modifier = GlanceModifier.fillMaxWidth(),
            )

            // 底部：倒计时条（仅未锁 PLAIN）或提示行
            Spacer(modifier = GlanceModifier.height(8.dp))
            if (account != null && plain) {
                CountdownBar(account, contentWidth)
            } else {
                Text(
                    text = if (account == null) ctx.getString(R.string.widget_no_account)
                           else ctx.getString(R.string.widget_locked_label),
                    style = TextStyle(
                        color = ColorProvider(COLOR_HINT),
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                    ),
                    modifier = GlanceModifier.fillMaxWidth(),
                )
            }
        }
    }

    /** 线性倒计时条：已用段按实际分数占固定 Dp，剩余段 defaultWeight 填满（mint 高亮）。 */
    @Composable
    private fun CountdownBar(account: OtpAccount, contentWidth: androidx.compose.ui.unit.Dp) {
        val period = account.period.coerceAtLeast(1)
        val left = account.left().coerceIn(0, period)
        val usedFrac = ((period - left).toFloat() / period).coerceIn(0f, 1f)
        Row(modifier = GlanceModifier.fillMaxWidth().height(3.dp)) {
            Box(
                modifier = GlanceModifier
                    .width(contentWidth * usedFrac)
                    .height(3.dp)
                    .background(ColorProvider(COLOR_TRACK)),
            ) {}
            Box(
                modifier = GlanceModifier
                    .defaultWeight()
                    .height(3.dp)
                    .background(ColorProvider(COLOR_MINT)),
            ) {}
        }
    }

    // ── 取码 / 剩余秒 / 打码（对 core.Otp 的薄封装，异常降级为占位）──────
    private fun codeOf(acc: OtpAccount): String =
        runCatching { Otp.currentCode(acc, System.currentTimeMillis()) }.getOrDefault("——————")

    private fun OtpAccount.left(): Int =
        runCatching { Otp.secondsLeft(this, System.currentTimeMillis()) }.getOrDefault(period)

    /** D-16 打码：保留末 2 位，其余圆点（长度<2 全遮）。 */
    private fun mask(code: String): String {
        if (code.length < 2) return "•".repeat(code.length.coerceAtLeast(1))
        return "•".repeat(code.length - 2) + code.takeLast(2)
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        // Lumen 深色卡配色（spec §7）；主题无关性：Widget 固定深色，与三主题切换解耦
        private val CARD_BG = Color(0xFF161D26)
        private val COLOR_CODE = Color(0xFFE8EDF4)
        private val COLOR_SUB = Color(0xFF9AA4B2)
        private val COLOR_HINT = Color(0xFF6C7686)
        private val COLOR_TRACK = Color(0xFF22303F)
        private val COLOR_MINT = Color(0xFF34E0C8)

        /**
         * 主动刷新所有 Widget 实例（解锁 / 数据变更后调用）。
         * glance 1.1.1 官方路径：`GlanceAppWidget.updateAll(context)` 顶层扩展（内部逐 id update）。
         * 非挂起包装：内部起协程，调用点（如 GlobalLock.unlock）无需 suspend。
         */
        fun updateAll(context: Context) {
            val app = context.applicationContext
            scope.launch { runCatching { ForgeWidget().updateAll(app) } }
        }
    }
}
