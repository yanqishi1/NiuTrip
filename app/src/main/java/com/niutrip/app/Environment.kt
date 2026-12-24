package com.niutrip.app

import android.app.Activity
import android.content.Context
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.niutrip.app.service.TrackRecordingService

/** Freeze the origin and all stores together for the lifetime of the process. */
internal object Environment {
    private fun prefs(context: Context) = context.getSharedPreferences("environment", Context.MODE_PRIVATE)
    var production = !BuildConfig.DEBUG
        private set
    fun initialize(context: Context) {
        production = !BuildConfig.DEBUG || prefs(context).getBoolean("production", false)
    }
    fun select(context: Context, target: Boolean) =
        BuildConfig.DEBUG && prefs(context).edit().putBoolean("production", target).commit()

    val host get() = if (production) BuildConfig.PRODUCTION_HOST else BuildConfig.SITE_HOST
    val share get() = if (production) "https://$host" else BuildConfig.SHARE_BASE_URL
    val api get() = if (production) "$share/api/" else BuildConfig.API_BASE_URL
    fun storage(name: String) = if (production) "$name.production" else name
}

@Composable
internal fun EnvironmentButton() {
    if (!BuildConfig.DEBUG) return
    val context = LocalContext.current
    var prompt by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val target = if (Environment.production) "测试环境" else "正式环境"
    TextButton({ prompt = true }) {
        Text("当前为" + (if (Environment.production) "正式环境" else "测试环境") + " · 切换环境")
    }
    if (prompt) AlertDialog(
        onDismissRequest = { prompt = false },
        title = { Text("切换到$target？") },
        text = { Text(error ?: "将关闭应用，请重新打开。两个环境的账号、轨迹和离线数据独立保存。正式环境的操作会影响真实数据。") },
        confirmButton = {
            if (error == null) TextButton({
                if (TrackRecordingService.active(context) != null) {
                    error = "请先结束正在记录或已暂停的轨迹。"
                } else if (context is Activity && Environment.select(context, !Environment.production)) {
                    context.finishAndRemoveTask()
                    android.os.Process.killProcess(android.os.Process.myPid())
                } else error = "切换失败，请重试。"
            }) { Text("切换并关闭") }
        },
        dismissButton = { TextButton({ prompt = false; error = null }) { Text(if (error == null) "取消" else "知道了") } }
    )
}
