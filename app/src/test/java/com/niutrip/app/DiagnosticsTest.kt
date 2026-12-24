package com.niutrip.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.niutrip.app.data.TokenStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DiagnosticsTest {
    @Test fun switchIsDeferredAndStoresAreIndependent() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Environment.initialize(app)
        val staging = Environment.api
        TokenStore(app).save("test-session")
        assertTrue(Environment.select(app, true))
        assertEquals(staging, Environment.api)
        Environment.initialize(app)
        assertEquals("https://niutrip.gyberpunk.cn/api/", Environment.api)
        assertNull(TokenStore(app).token)
        assertNotEquals("niutrip.db", Environment.storage("niutrip.db"))
        Environment.select(app, false)
        Environment.initialize(app)
        assertEquals("test-session", TokenStore(app).token)
    }

    @Test fun framesFollowCauseChainToApplicationFrames() {
        val origin = IllegalStateException("origin")
        origin.stackTrace = arrayOf(
            StackTraceElement("android.os.Handler", "dispatchMessage", "Handler.java", 110),
            StackTraceElement("com.niutrip.app.service.Recorder", "writeBatch", "Recorder.kt", 88))
        val wrapper = RuntimeException("wrapper", origin)
        wrapper.stackTrace = arrayOf(
            StackTraceElement("android.app.ActivityThread", "main", "ActivityThread.java", 7600))
        assertEquals(
            listOf("com.niutrip.app.service.Recorder.writeBatch:88"),
            Diagnostics.frames(wrapper))
    }

    @Test fun framesStopAtCauseCycles() {
        val origin = RuntimeException("origin")
        origin.stackTrace = arrayOf(
            StackTraceElement("com.niutrip.app.service.Recorder", "writeBatch", "Recorder.kt", 88))
        val wrapper = RuntimeException("wrapper", origin)
        wrapper.stackTrace = arrayOf(
            StackTraceElement("android.app.ActivityThread", "main", "ActivityThread.java", 7600))
        origin.initCause(wrapper)
        assertEquals(
            listOf("com.niutrip.app.service.Recorder.writeBatch:88"),
            Diagnostics.frames(wrapper))
    }

    @Test fun crashSurvivesRestartAndRejectingDeletesIt() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        try {
            Diagnostics.install(app)
            Diagnostics.record("server", "503", "/api/tracks/private-id/")
            val first = requireNotNull(Diagnostics.pending.value)
            assertFalse(Json.encodeToString(first).contains("private-id"))
            Diagnostics.record("crash", "IllegalStateException", error = IllegalStateException("private-details"))
            Diagnostics.discard(first)
            Diagnostics.install(app)
            val report = requireNotNull(Diagnostics.pending.value)
            assertEquals("crash", report.kind)
            assertFalse(Json.encodeToString(report).contains("private-details"))
            Diagnostics.discard(report)
            Diagnostics.install(app)
            assertNull(Diagnostics.pending.value)
        } finally { Thread.setDefaultUncaughtExceptionHandler(previous) }
    }
}
