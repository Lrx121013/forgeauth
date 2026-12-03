package com.lrxstudio.forgeauth.ui.screens.lock

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.navigation.NavHostController
import com.lrxstudio.forgeauth.R
import com.lrxstudio.forgeauth.core.PinMode
import com.lrxstudio.forgeauth.ui.nav.Routes
import com.lrxstudio.forgeauth.ui.state.ForgeViewModel
import com.lrxstudio.forgeauth.ui.theme.ForgeBottomSheet
import com.lrxstudio.forgeauth.ui.theme.ForgeButton
import com.lrxstudio.forgeauth.ui.theme.ForgeButtonVariant
import com.lrxstudio.forgeauth.ui.theme.ForgeDimens
import com.lrxstudio.forgeauth.ui.theme.ForgeMotion
import com.lrxstudio.forgeauth.ui.theme.ForgePressable
import com.lrxstudio.forgeauth.ui.theme.ForgeSheetTitle
import com.lrxstudio.forgeauth.ui.theme.ForgeSpacing
import com.lrxstudio.forgeauth.ui.theme.ForgeTextField
import com.lrxstudio.forgeauth.ui.theme.ForgeType
import com.lrxstudio.forgeauth.ui.theme.LumenSkin
import com.lrxstudio.forgeauth.ui.theme.forgeCardShape
import com.lrxstudio.forgeauth.ui.theme.forgeColors
import com.lrxstudio.forgeauth.ui.theme.forgeMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 锁屏（spec §5 / D-17 / D-18）。原型 #scr-lock 尺寸回扣：
 * 键 72px · PIN 点 12px/间距 12 · 生物按钮 44px · 标题 24/副标 12/提示 12px · 键盘间隙 12px。
 * 真/假 PIN 路由 = LockPolicy.verifyPin → PinMode.VAULT/DECOY（规则不在 UI，任务书约束）。
 * 冷却/重置数值同样只出自 LockPolicy（spec §5：5 次冷却 30s 指数递增、10 次仅提供重置）。
 */
@Composable
fun LockScreen(vm: ForgeViewModel, nav: NavHostController) {
    val cs = forgeColors
    val ctx = LocalContext.current
    // BiometricPrompt 构造要求 FragmentActivity（MainActivity 已改为继承之）
    val activity = ctx as? androidx.fragment.app.FragmentActivity
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val security by vm.security.collectAsState()
    val lockUi by vm.lockUi.collectAsState()

    val defaultHint = stringResource(R.string.lock_hint_default)
    val resetOnly = stringResource(R.string.lock_hint_reset_only)
    val coolTrig = stringResource(R.string.lock_hint_cool_trigger)
    val vaultOk = stringResource(R.string.lock_hint_vault)
    val decoyOk = stringResource(R.string.lock_hint_decoy)
    val mnemonicBad = stringResource(R.string.lock_reset_mnemonic_bad)

    var pin by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf(defaultHint) }
    var hintBad by remember { mutableStateOf(false) }
    var shakeUntil by remember { mutableStateOf(0L) }
    var cooldownLeft by remember { mutableStateOf(vm.cooldownRemainingMs() / 1000) }
    var showReset by remember { mutableStateOf(false) }

    // 冷却倒计时（每秒查 LockPolicy，UI 不持有规则数值）
    LaunchedEffect(cooldownLeft > 0) {
        while (cooldownLeft > 0) {
            delay(1000)
            cooldownLeft = vm.cooldownRemainingMs() / 1000
            if (cooldownLeft <= 0) hint = ctx.getString(R.string.lock_hint_cool_done, lockUi.failCount)
        }
    }

    fun goHome() {
        nav.navigate(Routes.HOME) { popUpTo(Routes.LOCK) { inclusive = true } }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(cs.background)
            .padding(top = ForgeSpacing.sp6),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp3),
    ) {
        Text(
            stringResource(R.string.lock_title),
            fontSize = ForgeType.fs24,
            fontWeight = FontWeight.Bold,
            color = cs.text1,
            letterSpacing = 1.sp,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.lock_sub),
            fontSize = ForgeType.fs12,
            color = cs.text3,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = (-ForgeSpacing.sp2)),
        )

        // PIN 点：4×12px 圆点、间距 12px（Lumen 填点发光 box-shadow 10px）
        Row(
            horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp3),
            modifier = Modifier.height(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(4) { i ->
                val filled = i < pin.length
                val glow by lumenDotGlow(filled)
                Box(
                    Modifier
                        .size(ForgeDimens.dotSize)
                        .graphicsLayer { shadowElevation = glow; clip = false }
                        .border(2.dp, if (filled) cs.primary else cs.outline, CircleShape)
                        .background(if (filled) cs.primary else Color.Transparent, CircleShape),
                )
            }
        }

        // 数字键盘：3 列 × 72px、间隙 12px；左下「重置」、右下「⌫」（原型 #pad）
        KeyboardPad(
            shakeUntil = shakeUntil,
            onShakeEnd = { shakeUntil = 0L },
            onKey = { k ->
                when (k) {
                    "del" -> pin = pin.dropLast(1)
                    "reset" -> showReset = true
                    else -> if (cooldownLeft > 0) {
                        hint = ctx.getString(R.string.lock_hint_cooling, cooldownLeft)
                        hintBad = true
                    } else if (pin.length < 4 && k.length == 1 && k[0].isDigit()) {
                        pin += k
                        if (pin.length == 4) {
                            val entered = pin
                            pin = ""
                            // 裁决②：verifyPin 走 Dispatchers.Default（PBKDF2-600k 防 ANR）
                            scope.launch {
                                val out = vm.submitPin(entered)
                                hintBad = out.mode != PinMode.VAULT && out.mode != PinMode.DECOY
                                hint = when (out.mode) {
                                    PinMode.VAULT -> { goHome(); vaultOk }
                                    PinMode.DECOY -> { goHome(); decoyOk }
                                    PinMode.COOLDOWN -> {
                                        cooldownLeft = out.cooldownMs / 1000
                                        coolTrig
                                    }
                                    else -> {
                                        shakeUntil = System.currentTimeMillis() + 340
                                        if (vm.lockUi.value.resetForced)
                                            ctx.getString(R.string.lock_hint_fail, out.failCount) + " · " + resetOnly
                                        else ctx.getString(R.string.lock_hint_fail, out.failCount)
                                    }
                                }
                            }
                        }
                    }
                }
            },
        )

        if (security.biometricEnabled && activity != null) {
            BioButton(onClick = {
                val prompt = BiometricPrompt(
                    activity,
                    ContextCompat.getMainExecutor(ctx),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            vm.onUnlocked(PinMode.VAULT)
                            goHome()
                        }
                        override fun onAuthenticationError(code: Int, msg: CharSequence) {
                            hint = msg.toString(); hintBad = true
                        }
                    },
                )
                prompt.authenticate(
                    BiometricPrompt.PromptInfo.Builder()
                        .setTitle(ctx.getString(R.string.lock_bio_title))
                        .setNegativeButtonText(ctx.getString(R.string.common_cancel))
                        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                        .build(),
                )
            })
            Text(stringResource(R.string.lock_bio_label), fontSize = ForgeType.fs12, color = cs.text2)
        }

        // 失败/冷却提示（min-height 18 防布局跳动，原型 .hint）
        Text(
            hint,
            fontSize = ForgeType.fs12,
            color = if (hintBad) cs.error else cs.text3,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .height(18.dp)
                .padding(horizontal = ForgeSpacing.sp4),
        )
    }

    // 重置双轨（D-17）：默认抹除（二次确认 + 输入 DELETE）/ 助记词 12 词恢复
    ResetSheet(
        visible = showReset,
        mnemonicEnabled = security.mnemonicEnabled,
        onDismiss = { showReset = false },
        onWipe = { typed ->
            if (typed == "DELETE") {
                showReset = false
                vm.eraseAll()
                nav.navigate(Routes.WIZARD) { popUpTo(0) { inclusive = true } }
            }
        },
        onRecover = { words ->
            // suspend recoverWithMnemonic（内部 runBlocking+PBKDF2）→ Default 线程，裁决②
            scope.launch {
                val ok = vm.recoverWithMnemonic(words)
                hintBad = !ok
                hint = if (ok) vaultOk else mnemonicBad
                if (ok) { showReset = false; goHome() }
            }
        },
    )
}

/** Lumen 填点呼吸发光（原型 [data-theme=lumen] .dots i.f box-shadow） */
@Composable
private fun lumenDotGlow(on: Boolean): State<Float> {
    val m = forgeMotion
    val hasGlow = on && forgeColors.glow != null && m.enabled && m.breathMs > 0
    if (!hasGlow) return remember { mutableFloatStateOf(0f) }
    val t = rememberInfiniteTransition(label = "dotGlow")
    return t.animateFloat(
        0f, 10f,
        infiniteRepeatable(tween(m.breathMs / 2, easing = ForgeMotion.Ease)),
        label = "dotGlowP",
    )
}

/** 抖动：shakeUntil 时间窗内 ±6px 往复（原型 shake .34s） */
@Composable
private fun Modifier.keyboardShake(shakeUntil: Long, onEnd: () -> Unit): Modifier {
    val active = shakeUntil > 0
    if (active) {
        val t = rememberInfiniteTransition(label = "shake")
        val dx by t.animateFloat(
            -6f, 6f,
            infiniteRepeatable(tween(34, easing = ForgeMotion.Ease), RepeatMode.Reverse),
            label = "shakeX",
        )
        LaunchedEffect(shakeUntil) {
            delay((shakeUntil - System.currentTimeMillis()).coerceAtLeast(0L))
            onEnd()
        }
        return graphicsLayer { translationX = dx }
    }
    return this
}

@Composable
private fun KeyboardPad(
    shakeUntil: Long,
    onShakeEnd: () -> Unit,
    onKey: (String) -> Unit,
) {
    val cs = forgeColors
    Column(
        modifier = Modifier.keyboardShake(shakeUntil, onShakeEnd),
        verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp3),
    ) {
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "reset", "0", "del")
            .chunked(3)
            .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp3)) {
                    row.forEach { k ->
                        val isFunc = k == "reset" || k == "del"
                        ForgePressable(
                            modifier = Modifier
                                .size(ForgeDimens.keyH)
                                .clip(forgeCardShape())
                                .background(cs.card),
                            onClick = { onKey(k) },
                        ) { _ ->
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    when (k) {
                                        "reset" -> stringResource(R.string.lock_reset)
                                        "del" -> "⌫"
                                        else -> k
                                    },
                                    fontSize = if (isFunc) ForgeType.fs14 else ForgeType.fs24,
                                    fontFamily = if (isFunc) FontFamily.Default else FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isFunc) cs.text2 else cs.text1,
                                )
                            }
                        }
                    }
                }
            }
    }
}

/** 生物按钮 44px（Lumen 呼吸辉光） */
@Composable
private fun BioButton(onClick: () -> Unit) {
    val cs = forgeColors
    val pulse = LumenSkin.breathPulse()
    Box(
        Modifier
            .size(ForgeDimens.bioBtn)
            .graphicsLayer { shadowElevation = pulse * 8f; clip = false }
            .background(cs.card, CircleShape)
            .border(1.dp, cs.outline, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text("☝", fontSize = 20.sp, color = cs.primary)
    }
}

@Composable
private fun ResetSheet(
    visible: Boolean,
    mnemonicEnabled: Boolean,
    onDismiss: () -> Unit,
    onWipe: (String) -> Unit,
    onRecover: (String) -> Unit,
) {
    var typed by remember { mutableStateOf("") }
    var words by remember { mutableStateOf("") }
    ForgeBottomSheet(visible = visible, onDismiss = onDismiss) {
        ForgeSheetTitle(stringResource(R.string.lock_reset_title))
        Text(
            stringResource(R.string.lock_reset_wipe_desc),
            fontSize = ForgeType.fs14,
            color = forgeColors.text2,
            modifier = Modifier.padding(vertical = ForgeSpacing.sp1),
        )
        if (mnemonicEnabled) {
            Text(
                stringResource(R.string.lock_reset_mnemonic_desc),
                fontSize = ForgeType.fs14,
                color = forgeColors.text2,
                modifier = Modifier.padding(bottom = ForgeSpacing.sp2),
            )
            ForgeTextField(
                value = words,
                onValueChange = { words = it },
                label = stringResource(R.string.lock_reset_mnemonic_label),
                placeholder = stringResource(R.string.lock_reset_mnemonic_ph),
                singleLine = false,
            )
            Spacer(Modifier.height(ForgeSpacing.sp2))
            ForgeButton(
                text = stringResource(R.string.lock_reset_recover_btn),
                onClick = { onRecover(words) },
                variant = ForgeButtonVariant.GHOST,
            )
            Spacer(Modifier.height(ForgeSpacing.sp4))
        }
        Text(
            stringResource(R.string.lock_reset_confirm_tip),
            fontSize = ForgeType.fs14,
            color = forgeColors.error,
            modifier = Modifier.padding(bottom = ForgeSpacing.sp2),
        )
        ForgeTextField(
            value = typed,
            onValueChange = { typed = it },
            placeholder = "DELETE",
            imeAction = androidx.compose.ui.text.input.ImeAction.Done,
        )
        Row(
            Modifier.padding(top = ForgeSpacing.sp4),
            horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
        ) {
            ForgeButton(
                text = stringResource(R.string.lock_reset_wipe_btn),
                onClick = { onWipe(typed.uppercase(Locale.ROOT)) },
                variant = ForgeButtonVariant.DANGER,
            )
            ForgeButton(
                text = stringResource(R.string.common_cancel),
                onClick = onDismiss,
                variant = ForgeButtonVariant.GHOST,
            )
        }
    }
}
