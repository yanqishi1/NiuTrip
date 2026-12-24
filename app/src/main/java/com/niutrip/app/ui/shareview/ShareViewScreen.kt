package com.niutrip.app.ui.shareview

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.niutrip.app.core.dayColor
import com.niutrip.app.core.RouteGeometry
import com.niutrip.app.core.formatDistance
import com.niutrip.app.ui.common.GonePage
import com.niutrip.app.ui.common.LoadingOrError
import com.niutrip.app.ui.common.absoluteMediaUrl
import com.niutrip.app.ui.detail.map.AMapView
import com.niutrip.app.ui.detail.CheckinDetailSheet
import com.niutrip.app.ui.detail.FullScreenImageViewer
import com.niutrip.app.ui.detail.checkinTimeline
import com.niutrip.app.ui.create.AndroidPermissionChecker
import com.niutrip.app.ui.theme.*

private data class ShareGallery(val images: List<String>, val index: Int)

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun ShareViewScreen(
    viewModel: ShareViewViewModel,
    api: com.niutrip.app.data.remote.ApiService,
    currentUserAvatarUrl: String?,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val data = state.data
    val finished = data?.track?.let {
        it.track_status == "FINISHED" || (it.track_status == null && it.end_time != null)
    } == true
    val timeline = remember(state.days) { checkinTimeline(state.days) }
    val context = LocalContext.current
    val permissionChecker = remember(context) { AndroidPermissionChecker(context) }
    var selectedPointId by remember(state.gone) { mutableStateOf<String?>(null) }
    var gallery by remember(state.gone) { mutableStateOf<ShareGallery?>(null) }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true || grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true) {
            viewModel.focusCurrentLocation()
        } else viewModel.showLocationError("需要定位权限才能跳转到当前位置")
    }
    when {
        state.gone -> GonePage(message = state.goneMessage, onBack = onBack)
        state.loading || state.error != null -> LoadingOrError(state.loading, state.error, viewModel::saveAndLoad)
        data != null -> BoxWithConstraints(Modifier.fillMaxSize()) {
            val panelMaxHeight = maxHeight * .46f
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AMapView(
                        days = state.days,
                        selectedDayIdx = state.selectedDay,
                        latest = if (finished) null else data.latest?.toLite(),
                        latestAvatarUrl = data.track.owner_avatar,
                        showLatestAvatar = true,
                        sharePresentation = true,
                        modifier = Modifier.fillMaxSize(),
                        onPointClick = { selectedPointId = it.id },
                        current = state.current,
                        currentAvatarUrl = currentUserAvatarUrl,
                        focusCurrentRequest = state.currentFocusRequest,
                        focusedCheckin = state.focusedCheckin,
                        checkinFocusRequest = state.checkinFocusRequest,
                        showRouteEnd = finished,
                        legacyDetailDays = state.detailDays,
                        onCameraIdle = viewModel::onCameraIdle,
                    )
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(onClick = onBack, modifier = Modifier.background(Color.White.copy(.95f), CircleShape)) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                            }
                            Column(Modifier.weight(1f).background(Color.White.copy(.95f), RoundedCornerShape(22.dp))
                                .padding(horizontal = 13.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(data.track.track_name, modifier = Modifier.weight(1f, fill = false),
                                        fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (finished) ShareBadge("已结束", Background, Ink)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("👤 ${data.track.owner_username} 的轨迹", modifier = Modifier.weight(1f, fill = false)
                                        .background(Green50, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
                                        color = Green700, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    ShareBadge(when (data.track.share_mode) {
                                        "ONCE" -> "🔗 一次性"; "PRIVATE" -> "🔒 私密"; else -> "🌍 公开"
                                    }, Color(0xFFEDF3FF), Info)
                                }
                            }
                            com.niutrip.app.ui.common.ContentSafetyMenu(api, data.track.track_id, onBack)
                        }
                        if (data.track.share_mode == "ONCE") Text("⚠️ 这是一次性分享，内容已保存到你的列表",
                            modifier = Modifier.fillMaxWidth().background(Color(0xFFFFFDF5), RoundedCornerShape(11.dp)).padding(8.dp),
                            color = Warning, style = MaterialTheme.typography.labelSmall)
                    }
                    state.focusedCheckin?.let { point ->
                        Card(Modifier.align(Alignment.BottomCenter).padding(12.dp).widthIn(max = 280.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(point.name?.takeIf { it.isNotEmpty() } ?: "打卡点", Modifier.weight(1f),
                                        fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                    IconButton({ viewModel.selectDay(state.selectedDay) }, Modifier.size(24.dp)) { Icon(Icons.Default.Close, "关闭打卡详情", Modifier.size(16.dp)) }
                                }
                                Text(point.time.toString().replace('T', ' ').take(16), color = Muted, style = MaterialTheme.typography.labelSmall)
                                point.desc?.takeIf { it.isNotEmpty() }?.let {
                                    Text(it, color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                                if (point.images.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    itemsIndexed(point.images) { index, image ->
                                        AsyncImage(model = absoluteMediaUrl(image), contentDescription = "打卡照片 ${index + 1}", contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(6.dp)).background(Line)
                                                .clickable { gallery = ShareGallery(point.images, index) })
                                    }
                                }
                            }
                        }
                    }
                    SmallFloatingActionButton(
                        onClick = {
                            if (permissionChecker.hasFineLocation()) viewModel.focusCurrentLocation()
                            else locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        },
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = if (data.track.share_mode == "ONCE") 148.dp else 112.dp, end = 16.dp),
                        containerColor = Color.White, contentColor = Green700,
                    ) {
                        if (state.locatingCurrent) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.MyLocation, "跳转到当前位置")
                    }
                }
                Column(Modifier.fillMaxWidth().heightIn(max = panelMaxHeight)
                    .background(Color.White, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .padding(horizontal = 18.dp).padding(top = 10.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.align(Alignment.CenterHorizontally).size(38.dp, 4.dp).background(Line, CircleShape))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        item { ShareDayChip("全程", state.selectedDay == -1, null) { viewModel.selectDay(-1) } }
                        itemsIndexed(state.days) { index, day ->
                            ShareDayChip(day.date.toString().substring(5), state.selectedDay == index, Color(dayColor(index))) { viewModel.selectDay(index) }
                        }
                    }
                    Row(Modifier.fillMaxWidth().background(Color(0xFFF0F8F3), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("总里程", color = Muted, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.weight(1f))
                        Text(formatDistance(data.stats.distance_meters ?: RouteGeometry.totalDistanceMeters(state.days.flatMap { it.points })),
                            color = Green700, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(data.track.track_name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    val start = data.track.start_time?.take(10) ?: data.days.firstOrNull()?.date
                    val end = data.track.end_time?.take(10) ?: data.days.lastOrNull()?.date
                    val range = if (start == null || end == null) "暂无轨迹点" else if (start == end) start else "$start ~ ${end.drop(5)}"
                    Text("$range · ${data.stats.days} 天 · ${data.stats.point_count} 点 · ${data.stats.checkin_count} 打卡 · ${data.stats.view_count} 次浏览 · ${data.stats.viewer_count} 人查看",
                        color = Muted, style = MaterialTheme.typography.labelSmall)
                    LazyColumn(Modifier.weight(1f, fill = false)) {
                        if (timeline.isEmpty()) item {
                            Text("暂无打卡点", Modifier.fillMaxWidth().padding(14.dp), color = Muted,
                                style = MaterialTheme.typography.bodySmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                        itemsIndexed(timeline, key = { _, entry -> entry.point.id }) { _, entry ->
                            val point = entry.point
                            Row(Modifier.fillMaxWidth().clickable { viewModel.focusCheckin(point.id) }.padding(vertical = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                                Text(point.time.toLocalDate().toString().drop(5), Modifier.width(36.dp).padding(top = 3.dp),
                                    color = Muted, style = MaterialTheme.typography.labelSmall)
                                Box(Modifier.padding(top = 5.dp).size(9.dp).border(2.dp, Color(dayColor(entry.dayIndex)), CircleShape))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("📷 ${point.name?.takeIf { it.isNotEmpty() } ?: "打卡点"}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                    point.desc?.takeIf { it.isNotEmpty() }?.let { Text(it, color = Muted, style = MaterialTheme.typography.labelSmall) }
                                    if (point.images.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        itemsIndexed(point.images) { index, image ->
                                            AsyncImage(model = absoluteMediaUrl(image), contentDescription = "打卡照片 ${index + 1}", contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(42.dp).clip(RoundedCornerShape(8.dp)).background(Line)
                                                    .clickable { gallery = ShareGallery(point.images, index) })
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(color = Line)
                        }
                    }
                }
            }
        }
    }
    selectedPointId?.let { pointId ->
        (state.detailDays.values.flatten() + state.days.flatMap { it.points }).firstOrNull { it.id == pointId }?.let { point ->
            CheckinDetailSheet(point = point, editable = false, saving = false,
                onDismiss = { selectedPointId = null }, onSave = { _, _, _, _, _, _, _ -> })
        }
    }
    gallery?.let { FullScreenImageViewer(it.images, it.index) { gallery = null } }
    state.locationError?.let { message ->
        AlertDialog(onDismissRequest = viewModel::dismissLocationError, title = { Text("定位失败") }, text = { Text(message) },
            confirmButton = { TextButton(onClick = viewModel::dismissLocationError) { Text("知道了") } })
    }
}

@Composable private fun ShareBadge(label: String, background: Color, color: Color) {
    Text(label, color = color, style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.background(background, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp))
}

@Composable private fun ShareDayChip(label: String, selected: Boolean, color: Color?, onClick: () -> Unit) {
    Row(Modifier.background(if (selected) Green500 else Color(0xFFF1F3F7), CircleShape).clickable(onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        color?.let { Box(Modifier.size(8.dp).background(it, RoundedCornerShape(3.dp))) }
        Text(label, color = if (selected) Color.White else Muted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
    }
}
