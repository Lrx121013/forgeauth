package com.lrxstudio.forgeauth.ui.state

import com.lrxstudio.forgeauth.core.OtpAccount
import com.lrxstudio.forgeauth.core.OtpType
import com.lrxstudio.forgeauth.core.TemplateKind

/**
 * 码生成接缝。
 *
 * TODO(S-08 对接)：forge-core 的 core/otp（Totp/Hotp/Steam/Template）就绪后，
 * DemoCodeEngine 内部改调 core 算法（RFC 6238/4226 向量），UI 侧签名不变。
 * UI 不内嵌任何真实算法与业务常量（任务书约束）；本文件的哈希仅用于原型演示的
 * “伪随机码感”（prototype-v1.html codeFor/h32 同款），标注为示例数据。
 */
interface CodeEngine {
    /** 当前时刻的展示码（未打码原文） */
    fun codeFor(account: OtpAccount, epochSec: Long): String

    /** 剩余秒（TOTP/STEAM 用；HOTP/TEMPLATE 返回 period） */
    fun remainingSec(account: OtpAccount, epochSec: Long): Int

    /** 千分位进度（倒计时环 0f..1f 剩余比例） */
    fun progress(account: OtpAccount, epochSec: Long): Float
}

object DemoCodeEngine : CodeEngine {    private const val B5 = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val STEAM = "23456789BCDFGHJKMNPQRTVWXY"

    private fun h32(s: String): Int {
        var h = 2166136261
        for (c in s) { h = h xor c.code; h *= 16777619 }
        return if (h == Int.MIN_VALUE) 0 else kotlin.math.abs(h)
    }

    override fun codeFor(account: OtpAccount, epochSec: Long): String {
        val period = account.period.coerceAtLeast(1)
        return when (account.type) {
            OtpType.HOTP -> pad(h32(account.secret + ":" + account.counter) % pow10(account.digits), account.digits)
            OtpType.STEAM -> {
                var x = h32(account.secret + ":" + (epochSec / period))
                buildString(7) { repeat(7) { append(STEAM[(x % STEAM.length).let { if (it < 0) it + STEAM.length else it }]); x = (x / STEAM.length).let { if (it < 0) -it else it } } }
            }
            OtpType.TEMPLATE -> {
                val code = pad(h32(account.secret + ":" + (epochSec / period)) % pow10(account.digits), account.digits)
                val tpl = account.template // 跨模块属性不可 smart cast，取本地
                when (tpl?.kind) {
                    TemplateKind.URL -> tpl.pattern.replace("{code}", code).replace("{otp}", code)
                        .replace("{time}", epochSec.toString())
                    TemplateKind.TEXT -> tpl.pattern.replace("{code}", code)
                    TemplateKind.MD5 -> code // 真实 MD5 摘要在 core（O-03），此处占位
                    null -> code
                }
            }
            else -> { // TOTP
                val step = epochSec / period
                pad(h32(account.secret + ":" + step + ":" + account.digits) % pow10(account.digits), account.digits)
            }
        }
    }

    override fun remainingSec(account: OtpAccount, epochSec: Long): Int {
        val p = account.period.coerceAtLeast(1)
        return if (account.type == OtpType.HOTP) p else (p - (epochSec % p)).toInt()
    }

    override fun progress(account: OtpAccount, epochSec: Long): Float {
        val p = account.period.coerceAtLeast(1)
        if (account.type == OtpType.HOTP) return 1f
        return (p - (epochSec % p)) / p.toFloat()
    }

    private fun pow10(n: Int): Int = (1 until n).fold(10) { a, _ -> a * 10 }
    private fun pad(n: Int, digits: Int): String =
        n.toString().padStart(digits.coerceIn(1, 8), '0').takeLast(digits)
}

/**
 * 真实引擎（对接 pass）：分发 core.Otp（RFC 6238/4226 + Steam + Template，forge-core 实现）。
 * core.currentCode 对非法 period 会 require 抛出 → runCatching 兜底为空码（行显示 ••• 占位）。
 * 注意：core STEAM 输出 5 字符（STEAM_CODE_LEN=5），与 spec §5「STEAM 固定 7 位」冲突——已报 lead（R-11）。
 */
object CoreCodeEngine : CodeEngine {
    override fun codeFor(account: OtpAccount, epochSec: Long): String =
        runCatching { com.lrxstudio.forgeauth.core.Otp.currentCode(account, epochSec * 1000L) }
            .getOrDefault("")

    override fun remainingSec(account: OtpAccount, epochSec: Long): Int =
        runCatching { com.lrxstudio.forgeauth.core.Otp.secondsLeft(account, epochSec * 1000L) }
            .getOrDefault(0)

    override fun progress(account: OtpAccount, epochSec: Long): Float {
        val p = when (account.type) {
            OtpType.STEAM -> 30
            else -> account.period.coerceAtLeast(1)
        }
        val left = remainingSec(account, epochSec)
        return (left.toFloat() / p).coerceIn(0f, 1f)
    }
}

/** 展示格式化：6/8 位 → 3-3/4-4 分组，STEAM → 3+4（原型 fmt() 一致） */
fun formatCode(raw: String, type: OtpType): String = when {
    type == OtpType.STEAM && raw.length == 7 -> raw.substring(0, 3) + " " + raw.substring(3)
    raw.length == 8 -> raw.substring(0, 4) + " " + raw.substring(4)
    raw.length >= 4 -> raw.substring(0, raw.length / 2) + " " + raw.substring(raw.length / 2)
    else -> raw
}

/** 打码字符串（maskCodes 开启时展示；长度与码一致，STEAM 7 位） */
fun maskCode(account: OtpAccount): String =
    "•".repeat(if (account.type == OtpType.STEAM) 7 else account.digits.coerceIn(5, 8))
