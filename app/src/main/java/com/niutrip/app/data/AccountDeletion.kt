package com.niutrip.app.data

import android.app.Application
import android.content.Context
import coil.imageLoader
import com.niutrip.app.data.local.AppDatabase
import com.niutrip.app.data.remote.*
import com.niutrip.app.service.TrackRecordingService
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Persist the operation ID across network failures. Only purge local data after server confirmation. */
class AccountDeletion(
    private val app: Application,
    private val api: ApiService,
    private val tokens: TokenStore,
    private val db: AppDatabase,
) {
    private val prefs = app.getSharedPreferences(com.niutrip.app.Environment.storage("account_cleanup"), Context.MODE_PRIVATE)
    val pendingCleanup get() = prefs.getBoolean("confirmed", false)

    suspend fun delete(password: String) = withContext(Dispatchers.IO + NonCancellable) {
        val user = tokens.cacheOwnerKey ?: error("请重新登录")
        val session = tokens.token ?: error("请重新登录")
        val id = prefs.getString(user, null) ?: UUID.randomUUID().toString().also { requestId ->
            // Pending points on this phone can also belong to another account.
            val owned = apiCall { api.tracks("mine") }.map { it.track_id }.toSet()
            check(prefs.edit().putString(user, requestId).putStringSet(requestId, owned).commit())
        }
        check(session == tokens.token) { "登录状态已改变" }
        try {
            apiCall { api.deleteAccount("Token $session", id, DeleteAccountIn(password)) }
        } catch (e: ApiException) {
            if (e.code == 400) prefs.edit().remove(user).remove(id).commit()
            throw e
        }
        check(prefs.edit().putBoolean("confirmed", true).putString("request", id).putString("owner", user).commit())
        finishCleanup()
    }

    fun finishCleanup() {
        if (!pendingCleanup) return
        val request = requireNotNull(prefs.getString("request", null))
        val owner = requireNotNull(prefs.getString("owner", null))
        val owned = prefs.getStringSet(request, emptySet()).orEmpty()
        TrackRecordingService.stop(app)
        db.runInTransaction {
            val sql = db.openHelper.writableDatabase
            for (id in owned) sql.execSQL("DELETE FROM pending_points WHERE trackId = ?", arrayOf(id))
            for (table in listOf("tracks", "cloud_points", "point_sync_state", "route_lod_cache")) {
                sql.execSQL("DELETE FROM $table")
            }
        }
        app.imageLoader.memoryCache?.clear()
        app.imageLoader.diskCache?.clear()
        for (folder in listOf("track_shares", "poster_sessions", "camera")) {
            app.cacheDir.resolve(folder).deleteRecursively()
        }
        if (tokens.cacheOwnerKey == owner) tokens.clear()
        prefs.edit().remove(owner).remove(request).remove("request").remove("owner").remove("confirmed").commit()
    }
}
