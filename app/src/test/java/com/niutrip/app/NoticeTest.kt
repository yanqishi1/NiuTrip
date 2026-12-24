package com.niutrip.app

import com.niutrip.app.data.remote.AppNotice
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NoticeTest {
    @Test fun retriesOfflineAndEmptyThenStopsUntilDismissed() = runTest {
        var calls = 0
        val message = waitForNotice {
            when (++calls) {
                1 -> throw IOException("offline")
                2 -> null
                else -> Json.decodeFromString<AppNotice>("""{"id":1,"title":"更新","body":"详情"}""")
            }
        }
        assertEquals("更新", message.title)
        assertEquals(120_000L, currentTime)
        advanceTimeBy(60_000)
        assertEquals(3, calls)
    }

    @Test fun backgroundStopsPolling() = runTest {
        var calls = 0
        val polling = launch { waitForNotice { calls++; null } }
        runCurrent()
        polling.cancelAndJoin()
        advanceTimeBy(120_000)
        assertEquals(1, calls)
    }
}
