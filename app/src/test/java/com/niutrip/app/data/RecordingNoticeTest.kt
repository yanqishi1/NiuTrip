package com.niutrip.app.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RecordingNoticeTest {
    @Test fun consentIsScopedByAccountAndMode() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val store = TokenStore(app)
        store.save("a", "one")
        store.acceptRecordingNotice("MANUAL")
        assertFalse(store.acceptedRecordingNotice("AUTO"))
        assertTrue(TokenStore(app).acceptedRecordingNotice("MANUAL"))
        store.save("b", "two")
        assertFalse(store.acceptedRecordingNotice("MANUAL"))
        store.acceptRecordingNotice("AUTO")
        store.clear()
        assertFalse(store.acceptedRecordingNotice("AUTO"))
    }
}
