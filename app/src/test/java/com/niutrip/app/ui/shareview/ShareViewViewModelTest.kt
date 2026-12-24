package com.niutrip.app.ui.shareview

import com.niutrip.app.core.GeoBbox
import com.niutrip.app.data.remote.ApiException
import com.niutrip.app.data.remote.PointDto
import com.niutrip.app.data.remote.ShareDayDto
import com.niutrip.app.ui.detail.checkinTimeline
import com.niutrip.app.data.remote.ShareDataDto
import com.niutrip.app.data.remote.ShareStatsDto
import com.niutrip.app.data.remote.ShareTrackDto
import com.niutrip.app.data.remote.StubApi
import com.niutrip.app.service.LocResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShareViewViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private val data = ShareDataDto(
        track = ShareTrackDto("t1", "分享轨迹", "", null, null, "AUTO", "好友", "PUBLIC"),
        stats = ShareStatsDto(0, 0, 0),
    )

    @Test fun expiredAndRejectedSharesHaveDifferentMessages() = runTest {
        for (rejected in listOf(false, true)) {
            val api = object : StubApi() {
                override suspend fun shareSave(token: String): Nothing =
                    throw ApiException(404, "审核未通过", shareRejected = rejected)
            }
            val vm = ShareViewViewModel("token", api) { LocResult.Failure("unused") }
            assertEquals(if (rejected) "审核未通过" else "链接已失效", vm.state.value.goneMessage)
            assertEquals(true, vm.state.value.gone)
        }
    }

    @Test fun rejectionClearsLoadedTrackAndShowsReason() = runTest {
        val api = object : StubApi() {
            override suspend fun shareSave(token: String) = data
            override suspend fun sharePoints(token: String, bbox: String): Nothing =
                throw ApiException(404, "审核未通过", shareRejected = true)
        }
        val vm = ShareViewViewModel("token", api) { LocResult.Failure("unused") }
        assertEquals(data, vm.state.value.data)
        vm.onCameraIdle(GeoBbox(113.0, 23.0, 114.0, 24.0), 18f)
        assertEquals(ShareViewState(loading = false, gone = true, goneMessage = "审核未通过"), vm.state.value)
    }

    @Test fun `shared track location button focuses current position`() = runTest {
        val api = object : StubApi() {
            override suspend fun shareSave(token: String) = data
        }
        val viewModel = ShareViewViewModel("token", api) {
            LocResult.Success(113.3, 23.1, 1_700_000_000_000)
        }
        viewModel.focusCurrentLocation()
        assertEquals(113.3, viewModel.state.value.current?.lon ?: 0.0, 1e-9)
        assertEquals(1, viewModel.state.value.currentFocusRequest)
        assertFalse(viewModel.state.value.locatingCurrent)
    }

    @Test fun `shared track location failure is visible`() = runTest {
        val api = object : StubApi() {
            override suspend fun shareSave(token: String) = data
        }
        val viewModel = ShareViewViewModel("token", api) { LocResult.Failure("定位超时") }
        viewModel.focusCurrentLocation()
        assertEquals("定位超时", viewModel.state.value.locationError)
        assertFalse(viewModel.state.value.locatingCurrent)
    }
    @Test fun `timeline keeps all days and repeated cross-day clicks focus the selected checkin`() = runTest {
        val early = PointDto("early", longitude = 113.3, latitude = 23.1,
            point_time = "2026-03-01T08:00:00", point_source = "MANUAL", point_img_url = listOf("/photo.jpg"))
        val late = early.copy(point_id = "late", point_time = "2026-03-02T08:00:00")
        val auto = late.copy(point_id = "auto", point_source = "AUTO")
        val api = object : StubApi() {
            override suspend fun shareSave(token: String) = data.copy(days = listOf(
                ShareDayDto("2026-03-01", listOf(early)), ShareDayDto("2026-03-02", listOf(late, auto))))
        }
        val vm = ShareViewViewModel("token", api) { LocResult.Failure("unused") }
        vm.selectDay(0)
        assertEquals(listOf("late", "early"), checkinTimeline(vm.state.value.days).map { it.point.id })
        vm.focusCheckin("late")
        assertEquals(-1, vm.state.value.selectedDay)
        assertEquals("late", vm.state.value.focusedCheckin?.id)
        assertEquals(listOf("/photo.jpg"), vm.state.value.focusedCheckin?.images)
        vm.focusCheckin("late")
        assertEquals(2, vm.state.value.checkinFocusRequest)
        vm.selectDay(1)
        vm.focusCheckin("late")
        assertEquals(1, vm.state.value.selectedDay)
        vm.selectDay(0)
        assertEquals(null, vm.state.value.focusedCheckin)
        vm.focusCheckin("auto")
        assertEquals(3, vm.state.value.checkinFocusRequest)
    }

}
