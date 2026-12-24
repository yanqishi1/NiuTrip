package com.niutrip.app.ui.common

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.niutrip.app.BuildConfig
import com.niutrip.app.data.remote.*
import com.niutrip.app.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun LegalLink(label: String, path: String) {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    TextButton(onClick = {
        runCatching { handler.openUri(BuildConfig.SHARE_BASE_URL.trimEnd('/') + "/$path/") }
            .onFailure { Toast.makeText(context, "无法打开网页", Toast.LENGTH_SHORT).show() }
    }, contentPadding = PaddingValues(horizontal = 6.dp)) {
        Text(label, color = Green700, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun LegalLinks() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        LegalLink("隐私政策", "privacy")
        LegalLink("用户协议", "terms")
        LegalLink("联系支持", "support")
    }
}

private val reasons = linkedMapOf("privacy" to "侵犯隐私或侵权", "abuse" to "骚扰或仇恨",
    "sexual" to "色情或不当影像", "violence" to "暴力或威胁", "other" to "其他")

@Composable
fun ContentSafetyMenu(api: ApiService, trackId: String, onBlocked: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<Boolean?>(null) }
    val context = LocalContext.current
    Box {
        IconButton({ menu = true }, Modifier.background(Color.White.copy(.95f), CircleShape)) {
            Icon(Icons.Default.MoreHoriz, "内容安全与举报")
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text("举报内容") }, { menu = false; report = true })
            DropdownMenuItem({ Text("屏蔽分享者", color = Danger) }, { menu = false; report = false })
            LegalLink("联系支持", "support")
        }
    }
    val reporting = report ?: return
    var reason by remember { mutableStateOf("privacy") }
    var details by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) report = null },
        title = { Text(if (reporting) "举报内容" else "屏蔽分享者？") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (reporting) {
                    reasons.forEach { (code, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(reason == code, { reason = code }, enabled = !busy)
                            TextButton({ reason = code }, enabled = !busy) { Text(label, color = Ink) }
                        }
                    }
                    OutlinedTextField(details, { details = it.take(1000) }, enabled = !busy,
                        label = { Text("补充说明（选填）") }, maxLines = 5)
                } else Text("屏蔽后将移除双方已保存的分享，并阻止继续导入。")
                error?.let { Text(it, color = Danger) }
            }
        },
        dismissButton = { TextButton({ report = null }, enabled = !busy) { Text("取消") } },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try {
                        if (reporting) {
                            apiCall { api.report(ReportIn(trackId, reason, details.trim())) }
                            Toast.makeText(context, "举报已收到，我们会及时处理。", Toast.LENGTH_LONG).show()
                        } else {
                            apiCall { api.block(BlockIn(trackId)) }
                            onBlocked()
                        }
                        report = null
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = e.message ?: "提交失败，请重试" }
                    finally { busy = false }
                }
            }) { Text(if (busy) "提交中…" else if (reporting) "提交举报" else "屏蔽分享者") }
        })
}

@Composable
fun BlockedUsersDialog(api: ApiService, dismiss: () -> Unit) {
    var users by remember { mutableStateOf<List<UserDto>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        try { users = apiCall { api.blocks() } }
        catch (e: Exception) { error = e.message ?: "加载失败" }
    }
    AlertDialog(dismiss, title = { Text("已屏蔽的用户") }, text = {
        Column {
            error?.let { Text(it, color = Danger) }
            if (users == null && error == null) CircularProgressIndicator()
            if (users?.isEmpty() == true) Text("暂无屏蔽用户")
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                items(users.orEmpty(), key = { it.user_id }) { user ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(user.username, Modifier.weight(1f))
                        TextButton(enabled = !busy, onClick = {
                            busy = true
                            scope.launch {
                                try {
                                    apiCall { api.unblock(user.user_id) }
                                    users = users.orEmpty() - user
                                    error = null
                                } catch (e: Exception) { error = e.message ?: "解除屏蔽失败" }
                                finally { busy = false }
                            }
                        }) { Text("解除屏蔽") }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(dismiss) { Text("完成") } })
}

@Composable
fun DeleteAccountDialog(busy: Boolean, error: String?, dismiss: () -> Unit, delete: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    var confirmed by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!busy) dismiss() }, title = { Text("删除账号") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("删除账号将永久删除云端账号、轨迹、打卡和照片，撤销全部登录与分享，并清除本机缓存及未同步的轨迹点。操作无法撤销。")
                Text("服务器媒体访问立即失效，文件在 24 小时内清理。备份按隐私政策的期限淘汰。")
                LegalLink("隐私政策", "privacy")
                OutlinedTextField(password, { password = it }, label = { Text("当前密码") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !busy)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(confirmed, { confirmed = it }, enabled = !busy)
                    Text("我确认永久删除账号和数据")
                }
                error?.let { Text(it, color = Danger) }
            }
        }, dismissButton = { TextButton(dismiss, enabled = !busy) { Text("取消") } },
        confirmButton = { TextButton({ delete(password) }, enabled = !busy && confirmed && password.isNotBlank(),
            colors = ButtonDefaults.textButtonColors(contentColor = Danger)) {
            Text(if (busy) "删除中…" else "永久删除账号")
        } })
}
