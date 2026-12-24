package com.niutrip.app

import android.content.Context
import android.os.Build
import android.util.AtomicFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.time.Instant
import java.util.UUID

@Serializable
internal data class ErrorReport(
    val kind: String, val code: String, val component: String, val frames: List<String>,
    val event_id: String, val occurred_at: String, val platform: String, val version: String,
    val build: String, val system: String, val model: String,
)

internal object Diagnostics {
    private var file: AtomicFile? = null
    val pending = MutableStateFlow<ErrorReport?>(null)
    private val seen = mutableSetOf<String>()

    fun install(context: Context) {
        val store = AtomicFile(File(context.noBackupFilesDir, Environment.storage("incident.json")))
        file = store
        pending.value = runCatching { Json.decodeFromString<ErrorReport>(store.readFully().decodeToString()) }.getOrNull()
        pending.value?.let { seen.add(it.kind + it.code) }
        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                record("crash", error.javaClass.simpleName, error = error)
            } finally {
                previous.uncaughtException(thread, error)
            }
        }
    }

    // Never persist Throwable.message, HTTP bodies, query parameters or path identifiers.
    fun frames(error: Throwable?): List<String> {
        if (error == null) return emptyList()
        val chain = ArrayList<Throwable>(4)
        val visited = HashSet<Throwable>()
        var current: Throwable? = error
        while (current != null && visited.add(current)) {
            chain.add(current)
            current = current.cause
        }
        val collected = ArrayList<String>(12)
        for (level in chain.indices.reversed()) {  // Root cause carries the origin frame.
            for (element in chain[level].stackTrace) {
                if (collected.size == 12) return collected
                if (!element.className.startsWith("com.niutrip.app.")) continue
                collected.add("${element.className}.${element.methodName}:${element.lineNumber}"
                    .replace(Regex("[^A-Za-z0-9_.$:<>+-]"), "_").take(160))
            }
        }
        return collected
    }

    @Synchronized
    fun record(kind: String, code: String, path: String = "", error: Throwable? = null) {
        val store = file ?: return
        if (kind != "crash" && (pending.value != null || !seen.add(kind + code))) return
        runCatching {
            val module = path.substringAfter("/api/", "").substringBefore('/')
                .takeIf { it in setOf("auth", "tracks", "user", "upload", "share") } ?: if (path.isEmpty()) "app" else "api"
            val report = ErrorReport(kind, code.replace(Regex("[^A-Za-z0-9_.$-]"), "_").take(128).ifEmpty { "Unknown" },
                module, frames(error), UUID.randomUUID().toString(), Instant.now().toString(), "android",
                BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toString(), Build.VERSION.RELEASE.take(32),
                Build.MODEL.replace(Regex("[^A-Za-z0-9_.,()+ -]"), "_").take(100).ifBlank { "Unknown" })
            val bytes = Json.encodeToString(report).encodeToByteArray()
            val output = store.startWrite()
            try {
                output.write(bytes)
                store.finishWrite(output)
            } catch (failure: Exception) {
                store.failWrite(output)
                throw failure
            }
            pending.value = report
        }
    }

    @Synchronized
    fun discard(report: ErrorReport) {
        if (pending.value != report) return
        file?.delete()
        pending.value = null
    }

    // Separate transport: no token, cookies, redirects or recursion on upload errors.
    suspend fun submit(report: ErrorReport) = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url(Environment.api + "app-errors/")
                .post(Json.encodeToString(report).toRequestBody("application/json".toMediaType())).build()
            OkHttpClient.Builder().followRedirects(false).build().newCall(request).execute().use { it.code == 204 }
        }.getOrDefault(false)
    }
}

@Composable
internal fun ErrorPrompt() {
    val value by Diagnostics.pending.collectAsState()
    val report = value ?: return
    val scope = rememberCoroutineScope()
    var sending by remember(report) { mutableStateOf(false) }
    var failed by remember(report) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = {}, title = {
        Text(if (failed) "上报失败" else if (report.kind == "crash") "上次运行意外中断" else "应用遇到了问题")
    }, text = {
        Text("错误代码 " + report.code + "\n是否上报以帮助修复？报告包含事件编号、时间、设备型号、系统和应用版本、错误类型、模块及调用栈摘要，不含账号、位置和轨迹。")
    }, confirmButton = {
        TextButton(enabled = !sending, onClick = {
            sending = true
            scope.launch {
                if (Diagnostics.submit(report)) Diagnostics.discard(report) else failed = true
                sending = false
            }
        }) { Text(if (sending) "正在上报…" else if (failed) "重试" else "上报") }
    }, dismissButton = {
        TextButton(enabled = !sending, onClick = { Diagnostics.discard(report) }) { Text("不发送并删除") }
    })
}
