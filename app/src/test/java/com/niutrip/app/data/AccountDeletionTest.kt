package com.niutrip.app.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.niutrip.app.data.local.AppDatabase
import com.niutrip.app.data.local.PendingPointEntity
import com.niutrip.app.data.remote.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AccountDeletionTest {
    @Test fun retryKeepsOperationIdAndOnlyErasesOwnedPendingPoints() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val tokens = TokenStore(app).apply { save("session", "one") }
        val ids = mutableListOf<String>()
        val api = object : StubApi() {
            override suspend fun tracks(scope: String) = listOf(TrackDto("mine", "test",
                track_record_mode = "MANUAL", track_status = "FINISHED"))
            override suspend fun deleteAccount(auth: String, requestId: String, body: DeleteAccountIn) {
                assertEquals("Token session", auth)
                ids.add(requestId)
                if (body.password == "wrong") throw ApiException(400, "wrong")
                if (ids.size == 2) throw IOException("offline")
            }
        }
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        try {
            val dao = db.pendingPointDao()
            for (id in listOf("mine", "other")) {
                dao.insert(PendingPointEntity(trackId = id, pointId = id, lon = 0.0, lat = 0.0,
                    time = 1, source = "AUTO", createdAt = 1))
            }
            val deletion = AccountDeletion(app, api, tokens, db)
            assertTrue(runCatching { deletion.delete("wrong") }.exceptionOrNull() is ApiException)
            assertTrue(runCatching { deletion.delete("correct") }.exceptionOrNull() is IOException)
            assertEquals("session", tokens.token)
            assertEquals(2, dao.count())
            deletion.delete("correct")
            assertNotEquals(ids[0], ids[1])
            assertEquals(ids[1], ids[2])
            assertNull(tokens.token)
            assertEquals(0, dao.count("mine"))
            assertEquals(1, dao.count("other"))
        } finally { db.close() }
    }
}
