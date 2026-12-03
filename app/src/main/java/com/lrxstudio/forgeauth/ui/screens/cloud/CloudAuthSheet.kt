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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lrxstudio.forgeauth.R
import com.lrxstudio.forgeauth.data.cloud.HttpAuthApi
import com.lrxstudio.forgeauth.ui.state.AppBridge
import com.lrxstudio.forgeauth.ui.theme.ForgeBottomSheet
import com.lrxstudio.forgeauth.ui.theme.ForgeButton
import com.lrxstudio.forgeauth.ui.theme.ForgeButtonVariant
import com.lrxstudio.forgeauth.ui.theme.ForgeDimens
import com.lrxstudio.forgeauth.ui.theme.ForgeSegmented
import com.lrxstudio.forgeauth.ui.theme.ForgeSheetTitle
import com.lrxstudio.forgeauth.ui.theme.ForgeSpacing
import com.lrxstudio.forgeauth.ui.theme.ForgeTextField
import com.lrxstudio.forgeauth.ui.theme.ForgeType
import com.lrxstudio.forgeauth.ui.theme.forgeColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 登录/注册成功产物（云屏 onLoggedIn 联动 D-25 自动拉取）。 */
data class CloudAuthSession(val token: String, val email: String)

/**
 * 注册 / 登录底部面板（C-08 D-24；教程 §3.6 的 App 侧入口）。
 *
 * 三模式（ForgeSegmented，段控件 36/热区 44 按 §7）：
 *  0 = 注册（邮箱 + 验证码 + 密码≥8）
 *  1 = 验证码登录（邮箱 + 验证码）
 *  2 = 密码登录（邮箱 + 密码）
 *
 * 验证码：sendCode(scene=register|login) 成功后本地 60s 倒计时
 * （服务端 codes 集合同样 60s 硬限频，双保险，D-24）。
 * 失败按 cloudErrorRes 行内红字提示，无云环境指向教程（降级文案）。
 * 敏感面自查：这是**邮箱验证码/会话**表单，不是系统支付/密码框；
 * 密码字段用 KeyboardType.Password，输入不回填、成功即弃。
 */
@Composable
fun CloudAuthSheet(
    visible: Boolean,
    mode: Int,
    onModeChange: (Int) -> Unit,
    onDismiss: () -> Unit,
    onDone: (CloudAuthSession?) -> Unit,
) {
    val cs = forgeColors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = AppBridge.cloud.api

    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var errText by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var countdown by remember { mutableStateOf(0) }
    LaunchedEffect(countdown) {
        while (countdown > 0) { delay(1000); countdown-- }
    }

    ForgeBottomSheet(visible = visible, onDismiss = onDismiss) {
        ForgeSheetTitle(stringResource(if (mode == 0) R.string.cloud_sheet_register else R.string.cloud_sheet_login))

        ForgeSegmented(
            options = listOf(
                stringResource(R.string.cloud_tab_register),
                stringResource(R.string.cloud_tab_code),
                stringResource(R.string.cloud_tab_pass),
            ),
            selectedIndex = mode,
            onSelect = { onModeChange(it); errText = null },
            modifier = Modifier.fillMaxWidth().height(ForgeDimens.segH),
        )

        Column(
            Modifier.fillMaxWidth().padding(top = ForgeSpacing.sp3),
            verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
        ) {
            ForgeTextField(
                value = email,
                onValueChange = { email = it.trim() },
                label = stringResource(R.string.cloud_field_email),
                placeholder = "you@example.com",
                singleLine = true,
                keyboardType = KeyboardType.Email,
                imeAction = if (mode == 2) ImeAction.Done else ImeAction.Next,
            )

            if (mode != 2) {
                Row(horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2)) {
                    ForgeTextField(
                        value = code,
                        onValueChange = { if (it.all(Char::isDigit) && it.length <= 6) code = it },
                        label = stringResource(R.string.cloud_field_code),
                        singleLine = true,
                        monospace = true,
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = if (mode == 1) ImeAction.Done else ImeAction.Next,
                        modifier = Modifier.weight(1f),
                    )
                    ForgeButton(
                        text = if (countdown > 0)
                            stringResource(R.string.cloud_code_resend_in, countdown)
                        else stringResource(R.string.cloud_code_send),
                        onClick = {
                            errText = null
                            scope.launch {
                                busy = true
                                try {
                                    api.sendCode(email, if (mode == 0) "register" else "login")
                                    countdown = 60
                                } catch (e: Exception) {
                                    errText = cloudErrorText(e, ctx)
                                }
                                busy = false
                            }
                        },
                        variant = ForgeButtonVariant.GHOST,
                        enabled = !busy && countdown == 0 && email.contains('@'),
                    )
                }
            }

            if (mode != 1) {
                ForgeTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = stringResource(R.string.cloud_field_pass),
                    singleLine = true,
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                    error = errText != null,
                    errorMsg = errText,
                )
            } else {
                // 验证码轨错误提示挂在 code 行下（避免双字段重复红字）
                errText?.let {
                    Text(it, fontSize = ForgeType.fs12, color = cs.error)
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = ForgeSpacing.sp1),
                horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
            ) {
                ForgeButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = onDismiss,
                    variant = ForgeButtonVariant.GHOST,
                    enabled = !busy,
                )
                ForgeButton(
                    text = stringResource(if (mode == 0) R.string.cloud_action_register else R.string.cloud_action_login),
                    onClick = {
                        errText = null
                        scope.launch {
                            busy = true
                            try {
                                val s = when (mode) {
                                    0 -> api.register(email, code, password)
                                    1 -> api.loginCode(email, code)
                                    else -> api.loginPassword(email, password)
                                }
                                password = ""
                                onDone(CloudAuthSession(s.token, email))
                            } catch (e: Exception) {
                                errText = cloudErrorText(e, ctx)
                            }
                            busy = false
                        }
                    },
                    enabled = !busy && email.contains('@') &&
                        (mode != 1 || code.length == 6) &&
                        (mode == 1 || password.length >= 8),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 异常 → 可读文案（CloudApiException 码表 + 兜底）。 */
private fun cloudErrorText(e: Throwable, ctx: android.content.Context): String {
    val code = (e as? HttpAuthApi.CloudApiException)?.code ?: HttpAuthApi.ERR_NETWORK
    return ctx.getString(cloudErrorRes(code))
}
