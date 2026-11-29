package com.niutrip.app.ui.detail.map

import android.graphics.Color
import android.graphics.Bitmap
import android.os.Bundle
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.*
import com.niutrip.app.R
import com.niutrip.app.core.DETAIL_ZOOM
import com.niutrip.app.core.DayGroup
import com.niutrip.app.core.GeoBbox
import com.niutrip.app.core.PointLite
import com.niutrip.app.core.RouteGeometry
import com.niutrip.app.core.dayColor
import com.niutrip.app.core.route.RouteRenderModel
import com.niutrip.app.ui.common.absoluteMediaUrl
import com.niutrip.app.ui.detail.RouteGeometryState
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import java.time.LocalDate
import kotlin.math.floor

internal const val ALL_DAYS_SELECTION = -1
internal const val INITIAL_CAMERA_POINT_LIMIT = 50
internal const val MAX_DETAIL_ROUTE_POINTS = 6_000

@Composable fun AMapView(
    days: List<DayGroup>,
    selectedDayIdx: Int,
    latest: PointLite?,
    modifier: Modifier = Modifier,
    onPointClick: (PointLite) -> Unit = {},
    current: PointLite? = null,  // 地图上的当前位置图标
    currentAvatarUrl: String? = null,
    focusCurrentRequest: Int = 0,
    focusedCheckin: PointLite? = null,
    checkinFocusRequest: Int = 0,
    bottomInsetPx: Int = 0,
    showFullRoute: Boolean = true,
    showEndpoints: Boolean = true,
    showRouteEnd: Boolean = true,
    /** 轨迹几何状态（方案 §6.7）：Ready 时轨迹线来自本地 RouteGeometryIndex。 */
    routeGeometry: RouteGeometryState = RouteGeometryState.Empty,
    /** 相机静止后按 key 生成的渲染模型；key 不变则不重建。 */
    renderModel: RouteRenderModel? = null,
    /** 录制中尾部全精度附加线（方案 §5.3）。 */
    liveTail: List<PointLite> = emptyList(),
    /**
     * 分享查看页过渡期专用（方案 §6.2）：网络 bbox 细点按日替换粗线。
     * 详情页已迁移本地 LOD，不再使用；迁移完成后删除。
     */
    legacyDetailDays: Map<LocalDate, List<PointLite>> = emptyMap(),
    /** 相机静止回调：只更新本地视口/zoom，不触发网络。 */
    onCameraIdle: ((GeoBbox, Float) -> Unit)? = null,
    latestAvatarUrl: String? = null,
    showLatestAvatar: Boolean = false,
    sharePresentation: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember { TextureMapView(context).apply { onCreate(Bundle()) } }
    val cameraMemory = remember { MapCameraMemory() }
    val overlays = remember { MapOverlays() }
    val routeRegistry = remember(mapView) { MapPolylineRegistry(mapView.map) }
    val routeController = remember(mapView) { RouteOverlayController(routeRegistry) }
    var visibleViewport by remember { mutableStateOf<MapViewport?>(null) }
    var visibleZoom by remember { mutableFloatStateOf(mapView.map.cameraPosition.zoom) }
    val markerPresentation = if (sharePresentation) shareMarkerPresentationForZoom(visibleZoom) else markerPresentationForZoom(visibleZoom)
    // 分享查看页过渡：高缩放且有局部数据时按日期整组替换粗线（详情页不受影响）
    val legacyDetailActive = legacyDetailDays.isNotEmpty() && visibleZoom >= DETAIL_ZOOM
    val drawDays = remember(days, legacyDetailDays, legacyDetailActive) {
        if (!legacyDetailActive) days
        else days.map { day -> legacyDetailDays[day.date]?.let { day.copy(points = it) } ?: day }
    }
    val visibleDays = remember(drawDays, selectedDayIdx) {
        visibleDaysForSelection(drawDays, selectedDayIdx)
    }
    val visiblePoints = remember(visibleDays) { visibleDays.flatMap(DayGroup::points) }
    // 起终点 pin / fitView / 最新位置恒用全局（粗线）数据——端点可能在已拉区域之外
    val coarseVisibleDays = remember(days, selectedDayIdx) {
        visibleDaysForSelection(days, selectedDayIdx)
    }
    val coarsePoints = remember(coarseVisibleDays) { coarseVisibleDays.flatMap(DayGroup::points) }
    // 保守路径（Preview/Building/Ready 首帧）：完整点直接绘制（方案 §6.5）
    val routePaths = remember(drawDays, selectedDayIdx) { visibleRoutePaths(drawDays, selectedDayIdx) }
    val detailViewport = visibleViewport.takeIf { legacyDetailActive }
    val renderedRoutePaths = remember(routePaths, detailViewport) {
        detailViewport?.let { routePathsInViewport(routePaths, it) } ?: routePaths
    }
    val routeLimit = remember(renderedRoutePaths, detailViewport, sharePresentation) {
        // 分享接口已抽稀；网页直接画返回点，原生端不再二次抽点改变路线形状。
        if (sharePresentation) renderedRoutePaths.sumOf { it.points.size }
        else if (detailViewport == null) {
            routePointBudget(renderedRoutePaths.asSequence()
                .flatMap { it.points.asSequence() }.asIterable())
        } else {
            minOf(MAX_DETAIL_ROUTE_POINTS, renderedRoutePaths.sumOf { it.points.size })
        }
    }
    val autoPointSpacingDp = if (sharePresentation) when { visibleZoom < 16 -> 14f; visibleZoom < 18 -> 11f; else -> 9f } else autoPointSpacingDpForZoom(visibleZoom)
    val autoPointLimit = if (sharePresentation) Int.MAX_VALUE else autoPointLimitForZoom(visibleZoom)
    val dayIndexByDate = remember(days) {
        days.mapIndexed { index, day -> day.date to index }.toMap()
    }
    val thumbnailRequests = if (markerPresentation.checkinStyle == CheckinMarkerStyle.CARD) {
        visibleThumbnailRequests(
            points = visiblePoints,
            viewport = visibleViewport,
        )
    } else emptyList()
    var thumbnails by remember { mutableStateOf<Map<ThumbnailRequest, Bitmap>>(emptyMap()) }
    val autoDotCache = remember { mutableMapOf<Int, Bitmap>() }   // 自动点圆圈按当日色缓存
    LaunchedEffect(thumbnailRequests) {
        val requested = thumbnailRequests.toSet()
        var loaded = thumbnails.filterKeys(requested::contains)
        thumbnails = loaded
        thumbnailRequests.filterNot(loaded::containsKey).forEach { request ->
            runCatching {
                val imageRequest = ImageRequest.Builder(context).data(absoluteMediaUrl(request.path))
                    .allowHardware(false).size(192).build()
                val result = context.imageLoader.execute(imageRequest) as? SuccessResult
                result?.drawable?.toBitmap()
            }.getOrNull()?.let { bitmap ->
                loaded = loaded + (request to bitmap)
                thumbnails = loaded
            }
        }
    }
    val avatarRequest = currentAvatarUrl?.takeIf { current != null && it.isNotBlank() }
    // 未设置头像（或网络加载失败）时回退默认头像资源
    val avatarData: Any = avatarRequest?.let { absoluteMediaUrl(it) } ?: R.drawable.default_head
    val currentAvatar by produceState<Bitmap?>(null, avatarData) {
        value = runCatching {
            val request = ImageRequest.Builder(context).data(avatarData)
                .allowHardware(false).size(144).build()
            val result = context.imageLoader.execute(request) as? SuccessResult
            result?.drawable?.toBitmap()
        }.getOrNull() ?: runCatching {
            val request = ImageRequest.Builder(context).data(R.drawable.default_head)
                .allowHardware(false).size(144).build()
            val result = context.imageLoader.execute(request) as? SuccessResult
            result?.drawable?.toBitmap()
        }.getOrNull()
    }
    val latestAvatarData: Any = latestAvatarUrl?.takeIf(String::isNotBlank)?.let { absoluteMediaUrl(it) } ?: R.drawable.default_head
    val latestAvatar by produceState<Bitmap?>(null, latestAvatarData, showLatestAvatar) {
        if (showLatestAvatar) {
            value = runCatching {
                val request = ImageRequest.Builder(context).data(latestAvatarData).allowHardware(false).size(144).build()
                (context.imageLoader.execute(request) as? SuccessResult)?.drawable?.toBitmap()
            }.getOrNull() ?: runCatching {
                val request = ImageRequest.Builder(context).data(R.drawable.default_head).allowHardware(false).size(144).build()
                (context.imageLoader.execute(request) as? SuccessResult)?.drawable?.toBitmap()
            }.getOrNull()
        }
    }
    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event -> when (event) {
            Lifecycle.Event.ON_RESUME -> mapView.onResume()
            Lifecycle.Event.ON_PAUSE -> mapView.onPause()
            Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
            else -> Unit
        } }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); mapView.onDestroy() }
    }
    AndroidView(factory = { mapView }, modifier = modifier) { view ->
        val map = view.map
        map.uiSettings.isZoomControlsEnabled = false
        if (focusedCheckin == null && cameraMemory.hadCheckinFocus && view.width > 0 && view.height > 0) {
            map.setPointToCenter(view.width / 2, view.height / 2)
        }
        cameraMemory.hadCheckinFocus = focusedCheckin != null
        // —— 轨迹线双模式（方案 §6.7）——
        // Ready + 当前 generation 渲染模型：本地 LOD 原子切换（先 add 新层后 remove 旧层）
        val readyGeometry = routeGeometry as? RouteGeometryState.Ready
        val readyModel = renderModel?.takeIf {
            readyGeometry != null && it.key.generation == readyGeometry.generation
        }
        if (readyGeometry != null && readyModel != null) {
            routeController.replace(readyModel, readyGeometry.index)
            // 切到控制器后再移除保守层，避免空白帧
            if (overlays.legacyPolylines.isNotEmpty()) {
                overlays.legacyPolylines.forEach(Polyline::remove)
                overlays.legacyPolylines.clear()
                overlays.routeDays = null
            }
            // 录制尾部全精度附加线（最后日颜色；选中其他日时不画）
            val tailKey = liveTail.takeIf {
                it.size >= 2 && (selectedDayIdx == ALL_DAYS_SELECTION || selectedDayIdx == days.lastIndex)
            }?.let { it.map(PointLite::id) to days.lastIndex }
            if (overlays.tailKey != tailKey) {
                val freshTail = tailKey?.let {
                    map.addPolyline(PolylineOptions()
                        .addAll(liveTail.map { point -> LatLng(point.lat, point.lon) })
                        .width(10f).color(dayColor(days.lastIndex.coerceAtLeast(0)).toInt()))
                }
                overlays.tailPolyline?.remove()
                overlays.tailPolyline = freshTail
                overlays.tailKey = tailKey
            }
        } else {
            routeController.clear()
            overlays.tailPolyline?.remove()
            overlays.tailPolyline = null
            overlays.tailKey = null
            // 保守路径：overview 粗线 / 完整点直接绘制（方案回滚级别 1 同款）
            if (overlays.routeDays !== drawDays || overlays.routeIndex != selectedDayIdx ||
                overlays.routeLimit != routeLimit || overlays.routeViewport != detailViewport) {
                val fresh = mutableListOf<Polyline>()
                val pathLimits = routePathPointLimits(renderedRoutePaths, routeLimit)
                renderedRoutePaths.forEachIndexed { index, path ->
                    val limit = pathLimits[index]
                    val points = sampledRoutePoints(path.points, limit).map { LatLng(it.lat, it.lon) }
                    if (points.size >= 2) fresh += map.addPolyline(
                        PolylineOptions().addAll(points).width(if (sharePresentation) 5f * context.resources.displayMetrics.density else 10f).color(dayColor(path.dayIndex).toInt()))
                }
                // 新层 add 完成后再移除旧层（方案 §2.4.6）
                overlays.legacyPolylines.forEach(Polyline::remove)
                overlays.legacyPolylines.clear()
                overlays.legacyPolylines += fresh
                overlays.routeDays = drawDays
                overlays.routeIndex = selectedDayIdx
                overlays.routeLimit = routeLimit
                overlays.routeViewport = detailViewport
            }
        }
        val hasPoints = coarsePoints.isNotEmpty()
        if (cameraMemory.selectedDayIdx != selectedDayIdx ||
            cameraMemory.showFullRoute != showFullRoute ||
            !cameraMemory.hadPoints && hasPoints) {
            cameraMemory.selectedDayIdx = selectedDayIdx
            cameraMemory.showFullRoute = showFullRoute
            val cameraPoints = when {
                selectedDayIdx in days.indices || showFullRoute -> coarsePoints
                else -> cameraPointsNearCurrent(coarsePoints, current)
            }
            animateToPoints(map, cameraPoints)
        }
        cameraMemory.hadPoints = hasPoints
        if (overlays.markerDays !== drawDays || overlays.markerIndex != selectedDayIdx ||
            overlays.markerPresentation != markerPresentation || overlays.viewport != visibleViewport ||
            overlays.thumbnails !== thumbnails || overlays.current != current ||
            overlays.avatar !== currentAvatar || overlays.latest != latest ||
            overlays.latestAvatar !== latestAvatar || overlays.showLatestAvatar != showLatestAvatar ||
            overlays.autoPointSpacingDp != autoPointSpacingDp || overlays.autoPointLimit != autoPointLimit ||
            overlays.showEndpoints != showEndpoints || overlays.showRouteEnd != showRouteEnd) {
        overlays.markers.forEach(Marker::remove)
        overlays.circles.forEach(Circle::remove)
        overlays.markers.clear()
        overlays.circles.clear()
        overlays.pointLookup.clear()
        val pointLookup = overlays.pointLookup
        val endpointSpecs = if (showEndpoints) {
            RouteGeometry.endpoints(coarseVisibleDays)?.let { endpoints ->
                routeEndpointTypes(
                    showRouteEnd = showRouteEnd,
                    samePoint = endpoints.start.id == endpoints.end.id,
                ).map { type ->
                    when (type) {
                        EndpointMarkerType.START -> EndpointSpec(endpoints.start, "起点", type)
                        EndpointMarkerType.END -> EndpointSpec(endpoints.end, "终点", type)
                        EndpointMarkerType.ROUND_TRIP -> EndpointSpec(endpoints.start, "起点 / 终点", type)
                    }
                }
            }.orEmpty()
        } else emptyList()
        val representedEndpointSpecs = current?.takeUnless { sharePresentation }?.let { location ->
            endpointSpecs.filter { spec ->
                RouteGeometry.distanceMeters(location.lat, location.lon, spec.point.lat, spec.point.lon) <= 50.0
            }
        }.orEmpty()
        val representedTypes = representedEndpointSpecs.map(EndpointSpec::type).toSet()
        val currentEndpointType = combinedEndpointType(representedTypes)
        val endpointPointIds = if (sharePresentation) listOfNotNull(coarsePoints.firstOrNull()?.id, coarsePoints.lastOrNull()?.id).toSet()
            else endpointSpecs.mapTo(mutableSetOf()) { it.point.id }
        val reservedPositions = endpointSpecs.asSequence()
            .filterNot { it.type in representedTypes }
            .map { map.projection.toScreenLocation(LatLng(it.point.lat, it.point.lon)).toMarkerScreenPoint() }
            .toMutableList()
            .apply {
                current?.let {
                    add(map.projection.toScreenLocation(LatLng(it.lat, it.lon)).toMarkerScreenPoint())
                }
            }
        // 首帧相机尚未静止（viewport 为 null）时也照常画打卡点：
        // 标记按经纬度定位，只有去重用到投影，不存在位置错误
        val checkinCandidates = if (markerPresentation.checkinStyle == CheckinMarkerStyle.HIDDEN) {
            emptyList()
        } else {
            visiblePoints
                .filter { it.isCheckin && it.id !in endpointPointIds }
                .filter { visibleViewport?.contains(it) != false }
        }
        val visibleCheckinIds = nonOverlappingMarkerIndices(
            points = checkinCandidates.map {
                map.projection.toScreenLocation(LatLng(it.lat, it.lon)).toMarkerScreenPoint()
            },
            reserved = if (sharePresentation) emptyList() else reservedPositions,
            minHorizontalPx = markerPresentation.minHorizontalSpacingDp * context.resources.displayMetrics.density,
            minVerticalPx = markerPresentation.minVerticalSpacingDp * context.resources.displayMetrics.density,
        ).mapTo(mutableSetOf()) { checkinCandidates[it].id }
        val autoCandidates = if (markerPresentation.showAutoPoints && visibleViewport != null) {
            visiblePoints.filter { !it.isCheckin && visibleViewport?.contains(it) == true }
        } else emptyList()
        val visibleAutoIds = nonOverlappingAutoMarkerIndices(
            autoCandidates.map { map.projection.toScreenLocation(LatLng(it.lat, it.lon)).toMarkerScreenPoint() },
            minSpacingPx = autoPointSpacingDp * context.resources.displayMetrics.density,
            maxMarkers = autoPointLimit,
        ).mapTo(mutableSetOf()) { autoCandidates[it].id }
        val markerPoints = checkinCandidates.filter { it.id in visibleCheckinIds } +
            autoCandidates.filter { it.id in visibleAutoIds }
        markerPoints.forEach { point ->
            val index = dayIndexByDate[point.time.toLocalDate()] ?: 0
            val position = LatLng(point.lat, point.lon)
            if (point.isCheckin && point.id in visibleCheckinIds) {
                val thumbnail = point.images.firstOrNull()?.let { path ->
                    thumbnails[ThumbnailRequest(point.id, path)]
                }
                val icon = if (sharePresentation) createShareCheckinBitmap(context, visibleZoom >= 12 && point.images.isNotEmpty(), thumbnail) else when (markerPresentation.checkinStyle) {
                    CheckinMarkerStyle.HIDDEN -> null
                    CheckinMarkerStyle.COMPACT -> createCompactCheckinMarkerBitmap(context)
                    CheckinMarkerStyle.CARD -> createCheckinMarkerBitmap(
                        context, point.name, thumbnail, markerPresentation.checkinScale)
                }
                if (icon == null) return@forEach
                val marker = map.addMarker(MarkerOptions().position(position).title(point.name ?: "旅途打卡")
                    .icon(BitmapDescriptorFactory.fromBitmap(icon))
                    .anchor(.5f, if (sharePresentation) .5f else 1f))
                overlays.markers += marker
                pointLookup[marker.id] = point
            } else if (!point.isCheckin && point.id in visibleAutoIds) {
                // 自动轨迹点：白底彩边圆圈（与 Web 分享页 CircleMarker 一致）
                val dayColorInt = dayColor(index).toInt()
                val marker = map.addMarker(MarkerOptions().position(position)
                    .icon(BitmapDescriptorFactory.fromBitmap(
                        autoDotCache.getOrPut(dayColorInt) {
                            createAutoPointDotBitmap(context, dayColorInt)
                        }))
                    .anchor(.5f, .5f)
                    .zIndex(1f))
                overlays.markers += marker
                pointLookup[marker.id] = point
            }
        }
        endpointSpecs.filterNot { it.type in representedTypes }.forEach { spec ->
            val artwork = if (sharePresentation) createShareEndpointArtwork(context, spec.type) else when (markerPresentation.endpointStyle) {
                EndpointMarkerStyle.COMPACT -> createCompactEndpointMarkerArtwork(context, spec.type)
                EndpointMarkerStyle.SIGN -> createEndpointMarkerArtwork(
                    context, spec.type, markerPresentation.endpointScale)
            }
            val marker = map.addMarker(
                MarkerOptions().position(LatLng(spec.point.lat, spec.point.lon)).title(spec.title)
                    .icon(BitmapDescriptorFactory.fromBitmap(artwork.bitmap))
                    .anchor(artwork.anchorU, artwork.anchorV)
                    .zIndex(6f),
            )
            overlays.markers += marker
            pointLookup[marker.id] = spec.point
        }
        latest?.takeIf { showLatestAvatar || coarseVisibleDays.any { day -> day.points.any { point -> point.id == it.id } } }?.let {
            val position = LatLng(it.lat, it.lon)
            overlays.circles += map.addCircle(CircleOptions().center(position).radius(35.0).fillColor(0x3300B96B).strokeColor(0xFF00B96B.toInt()).strokeWidth(3f))
        }
        if (showLatestAvatar && latest != null) {
            val age = java.time.Duration.between(latest.time, java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai"))).toMinutes()
            val relative = when { age < 1 -> "刚刚"; age < 60 -> "$age 分钟前"; age < 1440 -> "${age / 60} 小时前"; else -> "${age / 1440} 天前" }
            val artwork = createCurrentLocationMarkerArtwork(context, latestAvatar, labelText = "最新位置 · ${relative}上报")
            val marker = map.addMarker(MarkerOptions().position(LatLng(latest.lat, latest.lon))
                .title("最新位置").icon(BitmapDescriptorFactory.fromBitmap(artwork.bitmap))
                .anchor(artwork.anchorU, artwork.anchorV).zIndex(9f))
            overlays.markers += marker
        }
        if (current != null) {
            val position = LatLng(current.lat, current.lon)
            val visibleCurrentEndpointType = currentEndpointType.takeIf {
                markerPresentation.endpointStyle == EndpointMarkerStyle.SIGN
            }
            val artwork = createCurrentLocationMarkerArtwork(context, currentAvatar, visibleCurrentEndpointType)
            overlays.circles += map.addCircle(CircleOptions().center(position).radius(35.0).fillColor(0x2600B96B).strokeColor(0x9900B96B.toInt()).strokeWidth(2f))
            val marker = map.addMarker(MarkerOptions().position(position)
                .title(currentEndpointType?.let { "当前位置 · ${it.label}" } ?: "当前位置")
                .icon(BitmapDescriptorFactory.fromBitmap(artwork.bitmap))
                .anchor(artwork.anchorU, artwork.anchorV)
                    .zIndex(10f))
            overlays.markers += marker
            representedEndpointSpecs.lastOrNull()?.let {
                pointLookup[marker.id] = it.point
            }
        }
        overlays.markerDays = drawDays
        overlays.markerIndex = selectedDayIdx
        overlays.markerPresentation = markerPresentation
        overlays.viewport = visibleViewport
        overlays.thumbnails = thumbnails
        overlays.current = current
        overlays.avatar = currentAvatar
        overlays.latest = latest
        overlays.latestAvatar = latestAvatar
        overlays.showLatestAvatar = showLatestAvatar
        overlays.autoPointSpacingDp = autoPointSpacingDp
        overlays.autoPointLimit = autoPointLimit
        overlays.showEndpoints = showEndpoints
        overlays.showRouteEnd = showRouteEnd
        }
        if (current != null && (!hasPoints && cameraMemory.focusRequest == -1 ||
                focusCurrentRequest > cameraMemory.focusRequest)) {
            cameraMemory.focusRequest = focusCurrentRequest
            if (selectedDayIdx == ALL_DAYS_SELECTION) {
                animateToPoints(map, cameraPointsNearCurrent(coarsePoints, current))
            } else {
                map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(current.lat, current.lon), 16f))
            }
        }
        val extraFocusedCheckin = focusedCheckin?.takeIf { point ->
            overlays.pointLookup.values.none { it.id == point.id }
        }
        if (overlays.focusedCheckin != extraFocusedCheckin) {
            overlays.focusedMarker?.remove()
            overlays.focusedMarker = extraFocusedCheckin?.let { point ->
                map.addMarker(MarkerOptions().position(LatLng(point.lat, point.lon))
                    .title(point.name ?: "旅途打卡")
                    .icon(BitmapDescriptorFactory.fromBitmap(createCompactCheckinMarkerBitmap(context)))
                    .anchor(.5f, 1f).zIndex(12f))
            }
            overlays.focusedCheckin = extraFocusedCheckin
        }
        if (focusedCheckin != null && cameraMemory.checkinFocusRequest != checkinFocusRequest && view.width > 0 && view.height > 0) {
            cameraMemory.checkinFocusRequest = checkinFocusRequest
            // Keep the selected stop above the bottom panel.
            map.setPointToCenter(view.width / 2, (view.height - bottomInsetPx).coerceAtLeast(view.height / 4) / 2)
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(focusedCheckin.lat, focusedCheckin.lon), 16f))
        }
        map.setOnMarkerClickListener { marker ->
            if (marker.id == overlays.focusedMarker?.id) focusedCheckin?.let(onPointClick)
            else overlays.pointLookup[marker.id]?.let(onPointClick)
            true
        }
        overlays.cameraIdle = onCameraIdle
        if (overlays.listenerMap !== map) {
            overlays.listenerMap = map
            map.setOnCameraChangeListener(object : AMap.OnCameraChangeListener {
                override fun onCameraChange(position: CameraPosition) = Unit
                override fun onCameraChangeFinish(position: CameraPosition) {
                    val bounds = map.projection.visibleRegion.latLngBounds
                    visibleViewport = bounds.toMapViewport()
                    visibleZoom = position.zoom
                    overlays.cameraIdle?.invoke(
                        GeoBbox(
                            minLng = bounds.southwest.longitude,
                            minLat = bounds.southwest.latitude,
                            maxLng = bounds.northeast.longitude,
                            maxLat = bounds.northeast.latitude,
                        ),
                        position.zoom,
                    )
                }
            })
        }
    }
}

private fun animateToPoints(map: AMap, points: List<PointLite>) {
    val first = points.firstOrNull() ?: return
    val hasSpan = points.any { it.lat != first.lat || it.lon != first.lon }
    if (!hasSpan) {
        map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(first.lat, first.lon), 15f))
        return
    }
    val bounds = LatLngBounds.builder().apply {
        points.forEach { include(LatLng(it.lat, it.lon)) }
    }.build()
    runCatching { map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 90)) }
}

private class MapCameraMemory(
    var selectedDayIdx: Int? = null,
    var showFullRoute: Boolean? = null,
    var focusRequest: Int = -1,
    var checkinFocusRequest: Int = -1,
    var hadCheckinFocus: Boolean = false,
    var hadPoints: Boolean = false,
)

private class MapOverlays {
    var focusedCheckin: PointLite? = null
    var focusedMarker: Marker? = null
    var routeDays: List<DayGroup>? = null
    var routeIndex = -2
    var routeLimit = 0
    var routeViewport: MapViewport? = null
    /** 保守路径（非 Ready）的轨迹线。 */
    val legacyPolylines = mutableListOf<Polyline>()
    /** 录制尾部附加线。 */
    var tailPolyline: Polyline? = null
    var tailKey: Pair<List<String>, Int>? = null
    /** 相机静止回调（每次重组刷新，避免一次性 listener 持有过期闭包）。 */
    var cameraIdle: ((GeoBbox, Float) -> Unit)? = null
    var markerDays: List<DayGroup>? = null
    var markerIndex = -2
    var markerPresentation: MarkerPresentation? = null
    var viewport: MapViewport? = null
    var thumbnails: Map<ThumbnailRequest, Bitmap>? = null
    var current: PointLite? = null
    var avatar: Bitmap? = null
    var latest: PointLite? = null
    var latestAvatar: Bitmap? = null
    var showLatestAvatar = false
    var autoPointSpacingDp = 0f
    var autoPointLimit = 0
    var showEndpoints = false
    var showRouteEnd = false
    var listenerMap: AMap? = null
    val markers = mutableListOf<Marker>()
    val circles = mutableListOf<Circle>()
    val pointLookup = mutableMapOf<String, PointLite>()
}

internal data class RoutePath(val dayIndex: Int, val points: List<PointLite>)

internal fun visibleDaysForSelection(
    days: List<DayGroup>,
    selectedDayIdx: Int,
): List<DayGroup> = when {
    selectedDayIdx in days.indices -> listOf(days[selectedDayIdx])
    else -> days
}

internal fun cameraPointsNearCurrent(
    points: List<PointLite>,
    current: PointLite?,
    limit: Int = INITIAL_CAMERA_POINT_LIMIT,
): List<PointLite> {
    if (points.isEmpty()) return listOfNotNull(current)
    if (current == null) return points.takeLast(limit)
    val anchor = current
    val closestIndex = points.indices.minBy { index ->
        val point = points[index]
        RouteGeometry.distanceMeters(anchor.lat, anchor.lon, point.lat, point.lon)
    }
    val windowSize = minOf(limit, points.size)
    val windowStart = (closestIndex - windowSize / 2)
        .coerceIn(0, points.size - windowSize)
    val window = points.subList(windowStart, windowStart + windowSize)
    return window + current
}

internal fun visibleRoutePaths(days: List<DayGroup>, selectedDayIdx: Int): List<RoutePath> {
    if (selectedDayIdx in days.indices) {
        return listOf(RoutePath(selectedDayIdx, RouteGeometry.orderedPath(days[selectedDayIdx].points)))
    }
    var previousEnd: PointLite? = null
    return visibleDaysForSelection(days, selectedDayIdx).mapNotNull { day ->
        val points = RouteGeometry.orderedPath(day.points)
        if (points.isEmpty()) return@mapNotNull null
        val connected = previousEnd?.let { listOf(it) + points } ?: points
        previousEnd = points.last()
        RoutePath(days.indexOfFirst { it.date == day.date }.coerceAtLeast(0), connected)
    }
}

internal fun routePathsInViewport(
    paths: List<RoutePath>,
    viewport: MapViewport,
): List<RoutePath> = buildList {
    paths.forEach { path ->
        var index = 0
        while (index < path.points.size) {
            while (index < path.points.size && !viewport.contains(path.points[index])) index++
            if (index == path.points.size) break
            val firstInside = index
            while (index < path.points.size && viewport.contains(path.points[index])) index++
            val start = maxOf(0, firstInside - 1)
            val endExclusive = minOf(path.points.size, index + 1)
            val segment = path.points.subList(start, endExclusive)
            if (segment.size >= 2) add(RoutePath(path.dayIndex, segment))
        }
    }
}

internal fun sampledRoutePoints(points: List<PointLite>, limit: Int): List<PointLite> {
    if (points.size <= limit) return points
    if (limit <= 1) return points.take(1)
    if (limit == 2) return listOf(points.first(), points.last())

    val sampled = ArrayList<PointLite>(limit)
    val every = (points.size - 2).toDouble() / (limit - 2)
    var selectedIndex = 0
    sampled += points.first()
    for (bucket in 0 until limit - 2) {
        val averageStart = (floor((bucket + 1) * every) + 1).toInt().coerceAtMost(points.size)
        val averageEnd = (floor((bucket + 2) * every) + 1).toInt().coerceAtMost(points.size)
        var averageLon = 0.0
        var averageLat = 0.0
        for (index in averageStart until averageEnd) {
            averageLon += points[index].lon
            averageLat += points[index].lat
        }
        val averageSize = averageEnd - averageStart
        if (averageSize > 0) {
            averageLon /= averageSize
            averageLat /= averageSize
        } else {
            averageLon = points.last().lon
            averageLat = points.last().lat
        }

        val rangeStart = (floor(bucket * every) + 1).toInt()
        val rangeEnd = (floor((bucket + 1) * every) + 1).toInt()
            .coerceIn(rangeStart + 1, points.lastIndex)
        val anchor = points[selectedIndex]
        var maxArea = -1.0
        var nextIndex = rangeStart
        for (index in rangeStart until rangeEnd) {
            val candidate = points[index]
            val area = kotlin.math.abs(
                (anchor.lon - averageLon) * (candidate.lat - anchor.lat) -
                    (anchor.lon - candidate.lon) * (averageLat - anchor.lat),
            )
            if (area > maxArea) {
                maxArea = area
                nextIndex = index
            }
        }
        sampled += points[nextIndex]
        selectedIndex = nextIndex
    }
    sampled += points.last()
    return sampled
}

internal fun routePointBudget(points: Iterable<PointLite>): Int {
    var pointCount = 0
    var minLat = Double.POSITIVE_INFINITY
    var maxLat = Double.NEGATIVE_INFINITY
    var minLon = Double.POSITIVE_INFINITY
    var maxLon = Double.NEGATIVE_INFINITY
    points.forEach { point ->
        pointCount++
        minLat = minOf(minLat, point.lat)
        maxLat = maxOf(maxLat, point.lat)
        minLon = minOf(minLon, point.lon)
        maxLon = maxOf(maxLon, point.lon)
    }
    if (pointCount <= 2) return pointCount
    val spanMeters = RouteGeometry.distanceMeters(minLat, minLon, maxLat, maxLon)
    return when {
        spanMeters > 1_000_000 -> 500
        spanMeters > 300_000 -> 700
        spanMeters > 100_000 -> 1_000
        spanMeters > 30_000 -> 1_400
        else -> 2_000
    }
}

internal fun routePathPointLimits(paths: List<RoutePath>, totalLimit: Int): List<Int> {
    val pointCount = paths.sumOf { it.points.size }
    if (pointCount <= totalLimit) return paths.map { it.points.size }
    return paths.map { path ->
        maxOf(2, (totalLimit.toLong() * path.points.size / pointCount).toInt())
            .coerceAtMost(path.points.size)
    }
}

internal fun nonOverlappingAutoMarkerIndices(
    points: List<MarkerScreenPoint>,
    minSpacingPx: Float,
    maxMarkers: Int = Int.MAX_VALUE,
): List<Int> {
    val occupied = mutableMapOf<Pair<Int, Int>, MutableList<MarkerScreenPoint>>()
    val result = mutableListOf<Int>()
    points.forEachIndexed { index, point ->
        if (result.size == maxMarkers) return result
        val cell = kotlin.math.floor(point.x / minSpacingPx).toInt() to
            kotlin.math.floor(point.y / minSpacingPx).toInt()
        val overlaps = (-1..1).any { dx -> (-1..1).any { dy ->
            occupied[(cell.first + dx) to (cell.second + dy)]?.any { other ->
                kotlin.math.abs(point.x - other.x) < minSpacingPx &&
                    kotlin.math.abs(point.y - other.y) < minSpacingPx
            } == true
        } }
        if (!overlaps) {
            occupied.getOrPut(cell) { mutableListOf() } += point
            result += index
        }
    }
    return result
}

internal fun autoPointSpacingDpForZoom(zoom: Float): Float = when {
    zoom < 16f -> 16f
    zoom < 18f -> 8f
    else -> 4f
}

internal fun autoPointLimitForZoom(zoom: Float): Int = when {
    zoom < 16f -> 240
    zoom < 18f -> 1_000
    else -> 3_000
}

private data class EndpointSpec(
    val point: PointLite,
    val title: String,
    val type: EndpointMarkerType,
)

internal enum class CheckinMarkerStyle { HIDDEN, COMPACT, CARD }
internal enum class EndpointMarkerStyle { COMPACT, SIGN }

internal data class MarkerPresentation(
    val showAutoPoints: Boolean,
    val checkinStyle: CheckinMarkerStyle,
    val endpointStyle: EndpointMarkerStyle,
    val checkinScale: Float,
    val endpointScale: Float,
    val minHorizontalSpacingDp: Float,
    val minVerticalSpacingDp: Float,
)

internal fun markerPresentationForZoom(zoom: Float): MarkerPresentation = when {
    // 低缩放（全程视图）打卡点必须全显：COMPACT 小点 + 0 间距（不做去重）；
    // 12 级起的卡片档维持既有去重，避免大卡片互相压盖
    zoom < 10f -> MarkerPresentation(
        false, CheckinMarkerStyle.COMPACT, EndpointMarkerStyle.COMPACT, .5f, .5f, 0f, 0f)
    zoom < 12f -> MarkerPresentation(
        false, CheckinMarkerStyle.COMPACT, EndpointMarkerStyle.COMPACT, .5f, .5f, 0f, 0f)
    zoom < 14f -> MarkerPresentation(
        false, CheckinMarkerStyle.CARD, EndpointMarkerStyle.SIGN, .7f, .7f, 82f, 72f)
    zoom < 16f -> MarkerPresentation(
        true, CheckinMarkerStyle.CARD, EndpointMarkerStyle.SIGN, .85f, .85f, 100f, 86f)
    else -> MarkerPresentation(
        true, CheckinMarkerStyle.CARD, EndpointMarkerStyle.SIGN, 1f, 1f, 116f, 100f)
}

internal data class MarkerScreenPoint(val x: Int, val y: Int)

internal fun nonOverlappingMarkerIndices(
    points: List<MarkerScreenPoint>,
    reserved: List<MarkerScreenPoint>,
    minHorizontalPx: Float,
    minVerticalPx: Float,
): List<Int> {
    val accepted = mutableListOf<MarkerScreenPoint>()
    return points.indices.filter { index ->
        val candidate = points[index]
        val overlaps = (reserved.asSequence() + accepted.asSequence()).any { occupied ->
            kotlin.math.abs(candidate.x - occupied.x) < minHorizontalPx &&
                kotlin.math.abs(candidate.y - occupied.y) < minVerticalPx
        }
        if (!overlaps) accepted += candidate
        !overlaps
    }
}

private fun android.graphics.Point.toMarkerScreenPoint() = MarkerScreenPoint(x, y)

internal data class ThumbnailRequest(val pointId: String, val path: String)

internal data class MapViewport(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double,
) {
    fun contains(point: PointLite): Boolean {
        if (point.lat !in south..north) return false
        return if (west <= east) point.lon in west..east else point.lon >= west || point.lon <= east
    }
}

internal fun visibleThumbnailRequests(
    points: List<PointLite>,
    viewport: MapViewport?,
): List<ThumbnailRequest> {
    if (viewport == null) return emptyList()
    return points.asSequence()
        .filter(PointLite::isCheckin)
        .filter(viewport::contains)
        .mapNotNull { point ->
            point.images.firstOrNull()?.let { ThumbnailRequest(point.id, it) }
        }
        .distinct()
        .toList()
}

private fun LatLngBounds.toMapViewport() = MapViewport(
    south = southwest.latitude,
    west = southwest.longitude,
    north = northeast.latitude,
    east = northeast.longitude,
)

internal fun combinedEndpointType(types: Set<EndpointMarkerType>): EndpointMarkerType? = when {
    EndpointMarkerType.ROUND_TRIP in types -> EndpointMarkerType.ROUND_TRIP
    EndpointMarkerType.START in types && EndpointMarkerType.END in types -> EndpointMarkerType.ROUND_TRIP
    EndpointMarkerType.START in types -> EndpointMarkerType.START
    EndpointMarkerType.END in types -> EndpointMarkerType.END
    else -> null
}

internal fun routeEndpointTypes(
    showRouteEnd: Boolean,
    samePoint: Boolean,
): List<EndpointMarkerType> = when {
    !showRouteEnd -> listOf(EndpointMarkerType.START)
    samePoint -> listOf(EndpointMarkerType.ROUND_TRIP)
    else -> listOf(EndpointMarkerType.START, EndpointMarkerType.END)
}

/** 分享页缩放与去重规则对应 webapp/mapPresentation.ts。 */
internal fun shareMarkerPresentationForZoom(zoom: Float): MarkerPresentation {
    val spacing = when { zoom < 10 -> 36f; zoom < 12 -> 44f; zoom < 14 -> 64f; else -> 76f }
    return MarkerPresentation(zoom >= 14, if (zoom < 12) CheckinMarkerStyle.COMPACT else CheckinMarkerStyle.CARD,
        EndpointMarkerStyle.SIGN, 1f, 1f, spacing, spacing)
}
