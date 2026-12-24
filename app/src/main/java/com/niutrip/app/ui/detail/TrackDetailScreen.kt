package com.niutrip.app.ui.detail

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.niutrip.app.core.asTrackStatus
import com.niutrip.app.core.dayColor
import com.niutrip.app.core.TrackStateMachine
import com.niutrip.app.core.formatDistance
import com.niutrip.app.ui.common.LoadingOrError
import com.niutrip.app.ui.common.CameraImage
import com.niutrip.app.ui.common.ImageSourceSheet
import com.niutrip.app.ui.common.RecordingPermissionDialog
import com.niutrip.app.ui.common.StatusPill
import com.niutrip.app.ui.common.TrackCover
import com.niutrip.app.ui.common.createCameraImage
import com.niutrip.app.ui.common.hasCamera
import com.niutrip.app.ui.create.AndroidPermissionChecker
import com.niutrip.app.ui.create.openAppPermissionSettings
import com.niutrip.app.ui.create.requestBatteryWhitelist
import com.niutrip.app.ui.detail.map.AMapView
import com.niutrip.app.ui.detail.map.ALL_DAYS_SELECTION
import com.niutrip.app.ui.theme.*

private data class TimelinePhotoGallery(
    val groups: List<PointPhotoGroup>, val pointId: String, val imageIndex: Int,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun TrackDetailScreen(
    viewModel: TrackDetailViewModel,
    container: com.niutrip.app.AppContainer,
    readOnly: Boolean,
    currentUserAvatarUrl: String?,
    onBack: () -> Unit,
    onCheckin: (String) -> Unit,
    onShare: (String) -> Unit,
    onStartService: (String, String, String) -> Unit,
    onPauseService: (String, String, String) -> Unit,
    isServicePaused: (String) -> Boolean,
    onStopService: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val trackId = state.track?.track_id
    val tokens = container.tokenStore
    var pendingAction by remember(trackId) { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    fun withNotice(mode: String, action: () -> Unit) {
        if (tokens.acceptedRecordingNotice(mode)) action() else pendingAction = mode to action
    }
    pendingAction?.let { (mode, action) ->
        com.niutrip.app.ui.common.RecordingNotice(mode == "AUTO", {
            pendingAction = null
            tokens.acceptRecordingNotice(mode)
            action()
        }, { pendingAction = null })
    }
    var recordingPaused by remember(trackId) {
        mutableStateOf(trackId?.let(isServicePaused) == true)
    }
    val automaticRecording = !readOnly && state.track?.track_status == "RECORDING" &&
        state.track?.track_record_mode == "AUTO"
    val backgroundRecording = automaticRecording && !recordingPaused && tokens.acceptedRecordingNotice("AUTO")
    val permissionChecker = remember(context) { AndroidPermissionChecker(context) }
    var permissionRefresh by remember { mutableIntStateOf(0) }
    var showRecordingPermissions by remember { mutableStateOf(false) }
    val recordingPermissions = remember(permissionRefresh) { permissionChecker.status() }
    var showImageSource by remember { mutableStateOf(false) }
    var selectedPointId by remember { mutableStateOf<String?>(null) }
    var timelineExpanded by rememberSaveable { mutableStateOf(false) }
    var timelineGallery by remember { mutableStateOf<TimelinePhotoGallery?>(null) }
    val timeline = remember(state.days) { checkinTimeline(state.days) }
    val focusedCheckin = timeline.firstOrNull { it.point.id == state.focusedCheckinId }?.point
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val expandedPanelHeight = configuration.screenHeightDp.dp * .70f
    var collapsedPanelInsetPx by remember(configuration, density) { mutableIntStateOf(0) }
    val panelInsetPx = if (timelineExpanded) with(density) { expandedPanelHeight.roundToPx() }
        else collapsedPanelInsetPx
    var pendingCameraImage by remember { mutableStateOf<CameraImage?>(null) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        it?.let(viewModel::updateImage)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        pendingCameraImage?.let { image ->
            if (captured) viewModel.updateImage(image.uri) else image.file.delete()
        }
        pendingCameraImage = null
    }
    val fineLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissionRefresh++ }
    val selfLocationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        permissionRefresh++
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true || grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true) {
            viewModel.focusCurrentLocation(recordPoint = backgroundRecording)
        } else viewModel.showError("需要定位权限才能跳转到当前位置")
    }
    var manualCheckin by rememberSaveable { mutableStateOf(false) }
    val manualPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) {
            if (manualCheckin) trackId?.let(onCheckin)
            else viewModel.focusCurrentLocation(recordPoint = true)
        } else viewModel.showError("未获得定位权限，无法记录当前位置")
    }
    fun manualLocation(checkin: Boolean) {
        if (permissionChecker.hasFineLocation()) {
            if (checkin) trackId?.let(onCheckin) else viewModel.focusCurrentLocation(recordPoint = true)
        } else {
            manualCheckin = checkin
            manualPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }
    val backgroundLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permissionRefresh++ }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permissionRefresh++ }
    DisposableEffect(lifecycle, trackId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionRefresh++
                recordingPaused = trackId?.let(isServicePaused) == true || !tokens.acceptedRecordingNotice("AUTO")
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // 进入/返回本页都刷新：打卡发布完 popBackStack 回来立即可见新点位与计数
    LaunchedEffect(Unit) { viewModel.load() }
    var menu by remember { mutableStateOf(false) }; var rename by remember { mutableStateOf(false) }; var delete by remember { mutableStateOf(false) }
    var finishPrompt by remember { mutableStateOf(false) }
    var exitPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(automaticRecording, trackId) {
        if (automaticRecording && !tokens.acceptedRecordingNotice("AUTO")) recordingPaused = true
    }
    val requestBack = { if (backgroundRecording) exitPrompt = true else onBack() }
    BackHandler(enabled = backgroundRecording) { exitPrompt = true }
    LaunchedEffect(state.deleted) { if (state.deleted) onBack() }
    Box(Modifier.fillMaxSize()) {
        if (state.loading || state.error != null && state.track == null) LoadingOrError(state.loading, state.error, viewModel::load)
        else {
            AMapView(
                days = state.days,
                selectedDayIdx = state.selectedDay,
                latest = state.days.lastOrNull()?.points?.lastOrNull(),
                modifier = Modifier.fillMaxSize(),
                onPointClick = { selectedPointId = it.id },
                current = state.current,
                currentAvatarUrl = currentUserAvatarUrl,
                focusCurrentRequest = state.currentFocusRequest,
                focusedCheckin = focusedCheckin,
                checkinFocusRequest = state.checkinFocusRequest,
                bottomInsetPx = panelInsetPx,
                showFullRoute = state.fullRouteFocused,
                showRouteEnd = state.track?.track_status == "FINISHED",
                routeGeometry = state.routeGeometry,
                renderModel = state.renderModel,
                liveTail = state.liveTail,
                onCameraIdle = viewModel::onCameraIdle,
            )
            TopAppBar(title = { Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.track?.track_name.orEmpty(), Modifier.weight(1f), fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(8.dp)); state.track?.let {
                    StatusPill(
                        if (automaticRecording && recordingPaused) "已暂停" else statusText(it.track_status),
                        if (automaticRecording && recordingPaused) Warning else statusColor(it.track_status),
                    )
                }
            } }, navigationIcon = { IconButton(onClick = requestBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
                actions = { if (readOnly && trackId != null) com.niutrip.app.ui.common.ContentSafetyMenu(container.api, trackId, onBack) else if (!readOnly) Box { IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "更多") }; DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("更换代表图") },
                        onClick = {
                            menu = false
                            showImageSource = true
                        },
                        leadingIcon = { Icon(Icons.Default.Edit, null) },
                        enabled = !state.updatingImage,
                    )
                    DropdownMenuItem({ Text("修改名称") }, onClick = { menu = false; rename = true })
                    DropdownMenuItem({ Text("删除轨迹", color = Danger) }, onClick = { menu = false; delete = true })
                } } }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White.copy(alpha = .94f)))
            SmallFloatingActionButton(
                onClick = {
                    if (permissionChecker.hasFineLocation()) viewModel.focusCurrentLocation(recordPoint = backgroundRecording)
                    else selfLocationPermission.launch(arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    ))
                },
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 84.dp, end = 16.dp),
                containerColor = Color.White,
                contentColor = Green700,
            ) {
                if (state.locatingCurrent) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.MyLocation,
                    if (backgroundRecording) "定位并记录轨迹点" else "跳转到当前位置")
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .then(if (timelineExpanded) Modifier.height(expandedPanelHeight) else Modifier)
                .onSizeChanged { if (!timelineExpanded) collapsedPanelInsetPx = it.height }
                .background(Color.White, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp).navigationBarsPadding()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TrackCover(state.track?.track_img_url.orEmpty(), Modifier.size(44.dp), "轨迹代表图")
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (readOnly) "只读轨迹" else "行程轨迹", fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium)
                        Text(formatDistance(state.totalDistanceMeters), color = Green700,
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (state.updatingImage) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    IconButton({ timelineExpanded = !timelineExpanded }) {
                        Icon(if (timelineExpanded) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                            if (timelineExpanded) "收起时间轴" else "展开时间轴")
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    item { DayChip("全程", state.fullRouteFocused, Green500) {
                        viewModel.selectDay(ALL_DAYS_SELECTION)
                    } }
                    itemsIndexed(state.days) { index, day -> DayChip(day.date.toString().substring(5), state.selectedDay == index, Color(dayColor(index))) { viewModel.selectDay(index) } }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    // 统计恒用服务端真值：本地只加载了粗线（抽稀）与局部细点，数点会偏小
                    Stat("${state.track?.point_count ?: 0}", "轨迹点", Modifier.weight(1f))
                    Stat("${state.track?.checkin_count ?: 0}", "打卡", Modifier.weight(1f))
                    Stat("${state.days.size}", "天数", Modifier.weight(1f))
                    Stat("${state.track?.view_count ?: 0}", "查看次数", Modifier.weight(1f))
                    Stat("${state.track?.viewer_count ?: 0}", "查看人数", Modifier.weight(1f))
                }
                val track = state.track
                if (!readOnly && track != null) {
                    Spacer(Modifier.height(8.dp))
                    when {
                        track.track_status == "FINISHED" -> {
                            OutlinedButton({ onShare(track.track_id) }, Modifier.fillMaxWidth()) { Text("分享") }
                        }
                        TrackStateMachine.canStart(track.track_status.asTrackStatus()) -> Row(
                            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button({
                                withNotice(track.track_record_mode) {
                                    if (track.track_record_mode == "MANUAL") {
                                        viewModel.changeStatus("RECORDING") { manualLocation(false) }
                                    } else if (permissionChecker.status().canRecordInBackground) {
                                        viewModel.changeStatus("RECORDING") {
                                            onStartService(it.track_id, it.track_name, it.track_record_mode)
                                            recordingPaused = false
                                        }
                                    } else {
                                        permissionRefresh++
                                        showRecordingPermissions = true
                                    }
                                }
                            }, Modifier.weight(1f)) { Text("开始记录") }
                            OutlinedButton({ onShare(track.track_id) }, Modifier.weight(1f)) { Text("分享") }
                        }
                        TrackStateMachine.canFinish(track.track_status.asTrackStatus()) && track.track_record_mode == "AUTO" -> {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (recordingPaused) Button(
                                    onClick = {
                                        withNotice("AUTO") {
                                            if (permissionChecker.status().canRecordInBackground) {
                                                onStartService(track.track_id, track.track_name, track.track_record_mode)
                                                recordingPaused = false
                                            } else {
                                                permissionRefresh++
                                                showRecordingPermissions = true
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = Green500),
                                ) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("继续记录") }
                                else Button(
                                    onClick = {
                                        onPauseService(track.track_id, track.track_name, track.track_record_mode)
                                        recordingPaused = true
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = Warning),
                                ) { Icon(Icons.Default.Pause, null); Spacer(Modifier.width(6.dp)); Text("暂停记录") }
                                OutlinedButton(
                                    onClick = { finishPrompt = true },
                                    modifier = Modifier.weight(1f),
                                    enabled = !state.changingStatus,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger),
                                ) { Text("结束记录") }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton({ withNotice("MANUAL") { manualLocation(true) } }, Modifier.weight(1f)) { Text("手动打卡") }
                                OutlinedButton({ onShare(track.track_id) }, Modifier.weight(1f)) { Text("分享") }
                            }
                        }
                        else -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { finishPrompt = true },
                                modifier = Modifier.weight(1f),
                                enabled = !state.changingStatus,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger),
                            ) { Text("结束记录") }
                            if (TrackStateMachine.canCheckin(track.track_status.asTrackStatus())) {
                                OutlinedButton({ withNotice("MANUAL") { manualLocation(true) } }, Modifier.weight(1f)) { Text("手动打卡") }
                            }
                            OutlinedButton({ onShare(track.track_id) }, Modifier.weight(1f)) { Text("分享") }
                        }
                    }
                }
                if (timelineExpanded) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("打卡时间轴", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.width(8.dp))
                        Text("${timeline.size}", color = Muted, style = MaterialTheme.typography.labelMedium)
                    }
                    HorizontalDivider(color = Line)
                    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 8.dp)) {
                        if (timeline.isEmpty()) item {
                            Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                                Text("暂无打卡点", color = Muted, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        itemsIndexed(timeline, key = { _, entry -> entry.point.id }) { index, entry ->
                            CheckinTimelineRow(entry, selected = entry.point.id == state.focusedCheckinId,
                                first = index == 0,
                                last = index == timeline.lastIndex,
                                onClick = {
                                    timelineExpanded = false
                                    viewModel.focusCheckin(entry.point.id)
                                    selectedPointId = entry.point.id
                                },
                                onImageClick = {
                                    timelineGallery = TimelinePhotoGallery(timelinePhotoGroups(timeline), entry.point.id, it)
                                })
                        }
                    }
                }
            }
        }
    }
    if (rename) {
        var value by remember(state.track?.track_name) { mutableStateOf(state.track?.track_name.orEmpty()) }
        AlertDialog({ rename = false }, title = { Text("修改轨迹名称") }, text = { OutlinedTextField(value, { value = it }, singleLine = true) }, confirmButton = { TextButton({ viewModel.rename(value); rename = false }) { Text("保存") } }, dismissButton = { TextButton({ rename = false }) { Text("取消") } })
    }
    if (delete) AlertDialog({ delete = false }, title = { Text("删除轨迹？") }, text = { Text("轨迹会从列表移除，此操作不可撤销。") }, confirmButton = { TextButton({
        delete = false
        if (automaticRecording) onStopService()
        viewModel.delete()
    }) { Text("删除", color = Danger) } }, dismissButton = { TextButton({ delete = false }) { Text("取消") } })
    if (finishPrompt) AlertDialog(
        onDismissRequest = { finishPrompt = false },
        title = { Text("结束这条轨迹？") },
        text = { Text("结束后将停止记录当前位置，轨迹不能继续记录。") },
        confirmButton = {
            TextButton(onClick = {
                finishPrompt = false
                state.track?.let { track ->
                    if (automaticRecording) onPauseService(track.track_id, track.track_name, track.track_record_mode)
                    else onStopService()
                }
                recordingPaused = true
                viewModel.changeStatus("FINISHED") { onStopService() }
            }) { Text("结束轨迹", color = Danger) }
        },
        dismissButton = {
            TextButton(onClick = { finishPrompt = false }) { Text("手误，继续记录") }
        },
    )
    if (exitPrompt) AlertDialog(
        onDismissRequest = { exitPrompt = false },
        text = { Text("退出页面后，APP 会默默在后台运行，并继续记录轨迹点。你可以随时回来查看。") },
        confirmButton = { TextButton(onClick = { exitPrompt = false; onBack() }) { Text("确定") } },
    )
    // 操作失败（如"已有正在记录的轨迹"的 409）弹窗提示；首屏加载失败走 LoadingOrError，不在此重复
    if (state.error != null && state.track != null) AlertDialog({ viewModel.dismissError() },
        title = { Text("操作失败") }, text = { Text(state.error.orEmpty()) },
        confirmButton = { TextButton({ viewModel.dismissError() }) { Text("知道了") } })
    selectedPointId?.let { pointId ->
        state.days.flatMap { it.points }
            .firstOrNull { it.id == pointId }?.let { point ->
            CheckinDetailSheet(
                point = point,
                editable = !readOnly,
                saving = state.updatingPoint,
                onDismiss = { selectedPointId = null },
                onSave = { name, desc, longitude, latitude, existingImages, newImages, annotate ->
                    viewModel.updatePoint(point.id, point.isCheckin, name, desc, longitude, latitude,
                        existingImages, newImages, shareAnnotation = annotate) {
                        selectedPointId = null
                    }
                },
                onDelete = {
                    viewModel.deletePoint(point.id) {
                        selectedPointId = null
                    }
                },
            )
        }
    }
    if (showImageSource) ImageSourceSheet(
        onDismiss = { showImageSource = false },
        cameraAvailable = hasCamera(context),
        onTakePhoto = {
            showImageSource = false
            createCameraImage(context).also { pendingCameraImage = it; camera.launch(it.uri) }
        },
        onChoosePhoto = {
            showImageSource = false
            imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
    )
    timelineGallery?.let { gallery ->
        FullScreenImageViewer(gallery.groups, gallery.pointId, gallery.imageIndex, onDismiss = { timelineGallery = null })
    }
    if (showRecordingPermissions) RecordingPermissionDialog(
        status = recordingPermissions,
        onFineLocation = { fineLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) },
        onBackgroundLocation = {
            if (!recordingPermissions.fineLocation) fineLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            else if (Build.VERSION.SDK_INT == 29) backgroundLocation.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            else openAppPermissionSettings(context)
        },
        onBatteryWhitelist = { requestBatteryWhitelist(context) },
        onNotifications = {
            if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            else permissionRefresh++
        },
        onDismiss = { showRecordingPermissions = false },
        onReady = {
            val track = state.track
            if (track != null && permissionChecker.status().canRecordInBackground) {
                showRecordingPermissions = false
                if (track.track_status == "RECORDING") {
                    onStartService(track.track_id, track.track_name, track.track_record_mode)
                    recordingPaused = false
                } else {
                    viewModel.changeStatus("RECORDING") {
                        onStartService(it.track_id, it.track_name, it.track_record_mode)
                        recordingPaused = false
                    }
                }
            } else permissionRefresh++
        },
    )
}

@Composable private fun DayChip(label: String, selected: Boolean, color: Color, onClick: () -> Unit) {
    Text(label, color = if (selected) Color.White else Muted, modifier = Modifier.background(if (selected) color else Color(0xFFF1F3F7), RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp), style = MaterialTheme.typography.labelMedium)
}
@Composable private fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, color = Muted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}
private fun statusText(status: String) = when (status) { "RECORDING" -> "记录中"; "FINISHED" -> "已结束"; else -> "未开始" }
private fun statusColor(status: String) = when (status) { "RECORDING" -> Green700; "FINISHED" -> Muted; else -> Warning }
