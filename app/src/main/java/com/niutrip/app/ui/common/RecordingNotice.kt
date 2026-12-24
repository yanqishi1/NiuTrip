package com.niutrip.app.ui.common

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun RecordingNotice(auto: Boolean, accept: () -> Unit, dismiss: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(if (auto) "自动记录与位置同步" else "手动记录与位置同步") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (auto) {
                    Text("开始后，旅行牛牛会持续获取你的精确位置和时间，用于绘制路线和统计行程。锁屏或切换应用时也会继续记录。")
                    Text("你可以在轨迹详情中暂停或结束记录，也可以在系统设置中关闭定位。")
                } else {
                    Text("仅手动模式开始时会尝试获取一次起点。打卡时会记录你确认的地点和时间。手动打卡本身不会开启持续定位。")
                }
                Text("位置和时间会上传到旅行牛牛服务器，保存到你的账号。离线时先缓存在本机，联网后自动补传。")
                Text("轨迹默认私密。如果已开启分享，持有有效链接的人可能看到新增的位置。")
                LegalLink("查看隐私政策", "privacy")
            }
        }, confirmButton = { Button(accept) { Text("同意并继续") } },
        dismissButton = { TextButton(dismiss) { Text("暂不记录") } })
}
