package com.lrxstudio.forgeauth.integration

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/**
 * Glance Widget 的 BroadcastReceiver 宿主（manifest `.integration.ForgeWidgetProvider` 已声明）。
 *
 * Glance 机制：系统触发 APPWIDGET_UPDATE → 基类自动调 [ForgeWidget].provideGlance 渲染。
 * 因 `forge_widget_info.xml` 的 `updatePeriodMillis=0`（系统最小 30min，索性关自动刷新），
 * 主动刷新走 [update]，或由 [GlobalLock.unlock] 内部触发的 [ForgeWidget.updateAll]。
 *
 * ── UI 对接契约 ────────────────────────────────────────────────────────
 *  - 数据变更后（增删账目、改置顶、切 widgetMode）想让 Widget 立即反映：
 *        ForgeWidgetProvider.update(context)   // 等价于 ForgeWidget.updateAll
 *  - 无需手动注册；manifest 已接好 receiver + @xml/forge_widget_info 元数据。
 *  - 配置 Activity（选账目）暂缺：先固定取第一个 pinned（lead 裁决）。将来加
 *    android:configureActivity 时，由数据层同步改 res/xml/forge_widget_info.xml。
 */
class ForgeWidgetProvider : GlanceAppWidgetReceiver() {

    override val glanceAppWidget: GlanceAppWidget = ForgeWidget()

    companion object {
        /** 外部触发刷新（薄封装，让调用点在 provider 语义下更可读）。 */
        fun update(context: Context) = ForgeWidget.updateAll(context)
    }
}
