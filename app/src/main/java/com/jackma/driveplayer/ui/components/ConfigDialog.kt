package com.jackma.driveplayer.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jackma.driveplayer.BuildConfig
import com.jackma.driveplayer.data.model.OAuthConfig
import com.jackma.driveplayer.data.model.RedirectMode

@Composable
fun OAuthConfigDialog(
    initialConfig: OAuthConfig,
    onDismiss: () -> Unit,
    onSave: (OAuthConfig) -> Unit
) {
    var clientId by remember(initialConfig) { mutableStateOf(initialConfig.clientId) }
    var clientSecret by remember(initialConfig) { mutableStateOf(initialConfig.clientSecret.orEmpty()) }
    var redirectMode by remember(initialConfig) {
        val defaultMode = if (
            initialConfig.clientId.isBlank() &&
            BuildConfig.DEFAULT_OAUTH_CLIENT_ID.isBlank()
        ) {
            RedirectMode.LOOPBACK
        } else {
            initialConfig.redirectMode
        }
        mutableStateOf(defaultMode)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = "OAuth Client ID 配置")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = if (redirectMode == RedirectMode.LOOPBACK) {
                        "免重编译推荐：在 Google Cloud Console 启用 Google Drive API，创建「桌面应用 (Desktop app)」类型 OAuth 2.0 客户端，并粘贴生成的 Client ID 与 Client Secret（桌面应用换取与刷新令牌通常需要填写 Client Secret）。"
                    } else {
                        "自编译推荐：在 Google Cloud Console 启用 Google Drive API，创建「Android」类型 OAuth 2.0 客户端（无需 Client Secret，需将 Client ID 写入 local.properties 重新编译以注册反向 Scheme）。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = clientId,
                    onValueChange = { clientId = it },
                    label = { Text("Client ID *") },
                    placeholder = { Text("xxx.apps.googleusercontent.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = clientSecret,
                    onValueChange = { clientSecret = it },
                    label = {
                        Text(
                            if (redirectMode == RedirectMode.LOOPBACK) {
                                "Client Secret *（桌面应用客户端需填写）"
                            } else {
                                "Client Secret（Android 客户端留空即可）"
                            }
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (redirectMode == RedirectMode.LOOPBACK && clientId.isNotBlank() && clientSecret.isBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "提示：Google 桌面应用类型客户端在换取令牌时通常要求提供 Client Secret，留空可能报 invalid_client。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "回调方式",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))

                RedirectModeOption(
                    selected = redirectMode == RedirectMode.CUSTOM_SCHEME,
                    title = "Android 自定义 Scheme (推荐)",
                    subtitle = "标准 Android OAuth 客户端（反向 Client ID 回调，无需 Client Secret）",
                    onClick = { redirectMode = RedirectMode.CUSTOM_SCHEME }
                )

                RedirectModeOption(
                    selected = redirectMode == RedirectMode.LOOPBACK,
                    title = "本地回环 (LOOPBACK)",
                    subtitle = "适用于 Google「桌面应用」类型 Client ID（127.0.0.1 回调）",
                    onClick = { redirectMode = RedirectMode.LOOPBACK }
                )

                val builtInClientId = BuildConfig.DEFAULT_OAUTH_CLIENT_ID.trim()
                val trimmedInput = clientId.trim()
                val schemeMismatch = redirectMode == RedirectMode.CUSTOM_SCHEME &&
                    trimmedInput.isNotEmpty() &&
                    !trimmedInput.equals(builtInClientId, ignoreCase = true)
                if (schemeMismatch) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (builtInClientId.isEmpty()) {
                                "注意：当前安装包未内置 Android 回调 Scheme，直接用「Android 自定义 Scheme」登录将无法接收浏览器回跳。请将此 Client ID 写入 local.properties 重新编译，或改选「本地回环 (LOOPBACK)」并配合桌面应用 Client ID。"
                            } else {
                                "注意：输入的 Client ID 与当前安装包编译期注册的回调 Scheme 不一致，使用「Android 自定义 Scheme」将无法接收回跳。请通过 local.properties 重新编译，或改用「本地回环 (LOOPBACK)」。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = clientId.isNotBlank(),
                onClick = {
                    onSave(
                        OAuthConfig(
                            clientId = clientId.trim(),
                            clientSecret = clientSecret.trim(),
                            redirectMode = redirectMode
                        )
                    )
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun RedirectModeOption(
    selected: Boolean,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 8.dp, start = 4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
