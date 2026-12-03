package com.lrxstudio.forgeauth.ui.screens.cloud

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.lrxstudio.forgeauth.R
import com.lrxstudio.forgeauth.data.cloud.SupabaseHttp
import com.lrxstudio.forgeauth.ui.state.AppBridge
import com.lrxstudio.forgeauth.ui.theme.ForgeBottomSheet
import com.lrxstudio.forgeauth.ui.theme.ForgeButton
import com.lrxstudio.forgeauth.ui.theme.ForgeButtonVariant
import com.lrxstudio.forgeauth.ui.theme.ForgeDimens
import com.lrxstudio.forgeauth.ui.theme.ForgeSheetTitle
import com.lrxstudio.forgeauth.ui.theme.ForgeSpacing
import com.lrxstudio.forgeauth.ui.theme.ForgeTextField
import com.lrxstudio.forgeauth.ui.theme.ForgeType
import com.lrxstudio.forgeauth.ui.theme.forgeColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 验证成功产物（云屏据此触发自动拉取）。 */
data class CloudAuthSession(val email: String, val uid: String)

/**
 * 登录/注册统一底部面板（C-12：Supabase Auth 邮件 OTP，**无密码流**）。
 *
 * 流（GoTrueAuth 契约，教程 §2 开启 OTP 后即通）：
 *  邮箱 → 「发送验证码」（/auth/v1/otp，60s 限频双保险：本地倒计时+GoTrue 429）
 *      → 6 位码 → 「验证登录」（/auth/v1/verify，未注册自动建号=create_user）
 *
 * 错误映射复用 [cloudErrorRes]（OTP_* / RATE_LIMIT / KEY_BAD / TABLE_MISSING …）。
 */
@Composable
fun CloudAuthSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onDone: (CloudAuthSession?) -> Unit,
) {
    val cs = forgeColors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth = AppBridge.cloud.auth

    var step by remember { mutableIntStateOf(0) }       // 0 邮箱 / 1 输码
    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var errText by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(0) }
    LaunchedEffect(countdown) { while (countdown > 0) { delay(1000); countdown-- } }

    /** 提交 6 位码 → verify → onDone（会话已由 GoTrueAuth 落 CloudPrefs） */
    fun submit() {
        if (busy || code.length != 6) return
        errText = null
        scope.launch {
            busy = true
            try {
                val ok = auth.verifyOtp(email, code)
                onDone(CloudAuthSession(ok.email, ok.uid))
            } catch (e: Exception) {
                errText = ctx.getString(cloudErrorRes(e.cloudCode()))
            }
            busy = false
        }
    }

    ForgeBottomSheet(visible = visible, onDismiss = onDismiss) {
        ForgeSheetTitle(stringResource(R.string.cloud_sheet_title))

        Column(
            Modifier.fillMaxWidth().padding(top = ForgeSpacing.sp2),
            verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
        ) {
            Text(stringResource(R.string.cloud_sheet_desc),
                fontSize = ForgeType.fs12, color = cs.text3)

            ForgeTextField(
                value = email,
                onValueChange = { email = it.trim() },
                label = stringResource(R.string.cloud_field_email),
                placeholder = "you@example.com",
                singleLine = true,
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next,
            )

            if (step == 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2)) {
                    ForgeTextField(
                        value = code,
                        onValueChange = { if (it.all(Char::isDigit) && it.length <= 6) code = it },
                        label = stringResource(R.string.cloud_field_code),
                        singleLine = true,
                        monospace = true,
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done,
                        onImeAction = { submit() },
                        error = errText != null,
                        errorMsg = errText,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2)) {
                ForgeButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = onDismiss,
                    variant = ForgeButtonVariant.GHOST,
                    enabled = !busy,
                )
                if (step == 0) {
                    ForgeButton(
                        text = if (countdown > 0)
                            stringResource(R.string.cloud_code_resend_in, countdown)
                        else stringResource(R.string.cloud_code_send),
                        onClick = {
                            errText = null
                            scope.launch {
                                busy = true
                                try {
                                    auth.sendOtp(email)
                                    step = 1
                                    countdown = 60
                                } catch (e: Exception) {
                                    errText = ctx.getString(cloudErrorRes(e.cloudCode()))
                                }
                                busy = false
                            }
                        },
                        enabled = !busy && countdown == 0 && email.contains('@'),
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    ForgeButton(
                        text = stringResource(R.string.common_back),
                        onClick = { step = 0; code = ""; errText = null },
                        variant = ForgeButtonVariant.GHOST,
                        enabled = !busy,
                    )
                    ForgeButton(
                        text = stringResource(R.string.cloud_verify),
                        onClick = { submit() },
                        enabled = !busy && code.length == 6,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (step == 1) {
                ForgeButton(
                    text = if (countdown > 0)
                        stringResource(R.string.cloud_code_resend_in, countdown)
                    else stringResource(R.string.cloud_code_resend),
                    onClick = {
                        errText = null
                        scope.launch {
                            busy = true
                            try { auth.sendOtp(email); countdown = 60 }
                            catch (e: Exception) { errText = ctx.getString(cloudErrorRes(e.cloudCode())) }
                            busy = false
                        }
                    },
                    variant = ForgeButtonVariant.GHOST,
                    enabled = !busy && countdown == 0,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** 异常 → 稳定码（SupabaseException 原样，其余归 NETWORK）。 */
internal fun Throwable.cloudCode(): String =
    (this as? SupabaseHttp.SupabaseException)?.code ?: SupabaseHttp.NETWORK
