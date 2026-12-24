package com.niutrip.app

import android.annotation.SuppressLint
import android.webkit.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.*
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit

@Serializable
internal data class LaunchAd(
    val mode: String,
    val url: String,
    val duration: Int,
    @SerialName("package") val packaged: Boolean = false,
) {
    fun allows(target: URI): Boolean {
        val origin = URI(url)
        return target.scheme.equals("https", true) && target.host != null && target.userInfo == null &&
            target.host.equals(origin.host, true) && target.port == origin.port && (!packaged || target == origin)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val asset = Regex("ios/launch/assets/[1-9][0-9]*/[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}/index[.]html")
        fun parse(data: String, base: String): LaunchAd? = runCatching {
            val ad = json.decodeFromString<LaunchAd>(data)
            require(ad.mode == "web" && ad.duration in 1..15)
            require(ad.allows(URI(ad.url)))
            if (ad.packaged) {
                require(base.startsWith("https://") && ad.url.startsWith(base))
                require(asset.matches(ad.url.removePrefix(base)))
            }
            ad
        }.getOrNull()
    }
}

// Dedicated unauthenticated client. The existing launch endpoint serves both apps.
private val launchClient by lazy {
    OkHttpClient.Builder().followRedirects(false).callTimeout(2, TimeUnit.SECONDS).build()
}

private suspend fun fetchLaunchAd(): LaunchAd? = withContext(Dispatchers.IO) {
    val base = com.niutrip.app.Environment.api
    runCatching {
        val request = Request.Builder().url(base + "ios/launch/").header("Cache-Control", "no-cache").build()
        val call = launchClient.newCall(request)
        call.timeout().timeout(1, TimeUnit.SECONDS)
        call.execute().use {
            if (it.code == 200) LaunchAd.parse(it.body!!.string(), base) else null
        }
    }.getOrNull()
}

@Composable
internal fun LaunchScreen(finish: () -> Unit) {
    var ad by remember { mutableStateOf<LaunchAd?>(null) }
    var ready by remember { mutableStateOf(false) }
    var logoElapsed by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) finish() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) { ad = fetchLaunchAd() }
    LaunchedEffect(Unit) {
        delay(1000)
        logoElapsed = true
        if (ad == null) finish()
        else {
            delay(1500)
            if (!ready) finish()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.White), contentAlignment = Alignment.Center) {
        ad?.let { page ->
            LaunchPage(page, { ready = true }, {
                if (ready || logoElapsed) finish() else ad = null
            })
        }
        if (ready) {
            val progress = remember { Animatable(1f) }
            LaunchedEffect(Unit) {
                val ms = requireNotNull(ad).duration * 1000
                launch { progress.animateTo(0f, tween(ms, easing = LinearEasing)) }
                delay(ms.toLong())
                finish()
            }
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("广告", Modifier.background(Color.Black.copy(.6f), CircleShape)
                    .padding(horizontal = 9.dp, vertical = 5.dp), color = Color.White, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(.72f))
                    .clickable(onClickLabel = "跳过广告", onClick = finish), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize().padding(3.dp)) {
                        drawCircle(Color.White.copy(.3f), style = Stroke(2.dp.toPx()))
                        drawArc(Color.White, -90f, progress.value * 360, false,
                            style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
                    }
                    Text("跳过", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
        } else {
            Column(Modifier.fillMaxSize().background(Color.White),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Image(painterResource(R.drawable.launch_logo), null, Modifier.size(128.dp))
                Spacer(Modifier.height(14.dp))
                Text("旅行牛牛", fontSize = 25.sp, fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp, color = Color(0xFF1C335C))
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LaunchPage(ad: LaunchAd, ready: () -> Unit, failed: () -> Unit) {
    val latestFailure by rememberUpdatedState(failed)
    val latestReady by rememberUpdatedState(ready)
    AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
        WebView(context).apply {
            settings.apply {
                javaScriptEnabled = ad.packaged
                allowFileAccess = false
                allowContentAccess = false
                setGeolocationEnabled(false)
                mediaPlaybackRequiresUserGesture = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_NO_CACHE
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            setDownloadListener { _, _, _, _, _ -> latestFailure() }
            isLongClickable = false
            webViewClient = object : WebViewClient() {
                @Volatile private var loaded = false
                @Volatile private var rejected = false

                // Isolate ad requests from both the user's session and the WebView cookie store.
                // Preserve the server's CSP, including the sandbox for hosted HTML packages.
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val url = request.url.toString()
                    val result = runCatching {
                        require(request.method == "GET" && request.url.scheme == "https")
                        if (request.isForMainFrame) require(!loaded && allowed(url))
                        if (ad.packaged) require(url.startsWith(ad.url.removeSuffix("index.html")))
                        val call = launchClient.newCall(Request.Builder().url(url).build())
                        val response = call.execute()
                        val type = response.body?.contentType()
                        if (response.code != 200 || type == null ||
                            (request.isForMainFrame && (type.type != "text" || type.subtype != "html"))) {
                            response.close()
                            error("Invalid launch content")
                        }
                        val headers = response.headers.names().filterNot { it.equals("Set-Cookie", true) }
                            .associateWith { response.header(it).orEmpty() }
                        WebResourceResponse("${type.type}/${type.subtype}", type.charset()?.name(), 200,
                            "OK", headers, response.body!!.byteStream())
                    }.getOrNull()
                    if (result != null) return result
                    if (request.isForMainFrame) {
                        rejected = true
                        view.post { latestFailure() }
                    }
                    return WebResourceResponse("text/plain", "UTF-8", 403, "Unavailable",
                        emptyMap(), ByteArrayInputStream(byteArrayOf()))
                }

                private fun allowed(url: String) = runCatching { ad.allows(URI(url)) }.getOrDefault(false)
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                    loaded || !request.isForMainFrame || !allowed(request.url.toString())

                override fun onPageFinished(view: WebView, url: String) {
                    if (!loaded && !rejected && allowed(url)) {
                        loaded = true
                        latestReady()
                    }
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) { rejected = true; latestFailure() }
                }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, error: WebResourceResponse) {
                    if (request.isForMainFrame) { rejected = true; latestFailure() }
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    latestFailure()
                    return true
                }
            }
            loadUrl(ad.url)
        }
    }, onRelease = {
        it.webViewClient = WebViewClient()
        it.stopLoading()
        it.destroy()
    })
}
