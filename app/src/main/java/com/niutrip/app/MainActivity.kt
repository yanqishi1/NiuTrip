package com.niutrip.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import com.niutrip.app.ui.deeplink.DeepLinkHandler
import com.niutrip.app.ui.nav.AppNav
import com.niutrip.app.ui.theme.NiuTripTheme

class MainActivity : ComponentActivity() {
    private val pendingToken = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingToken.value = DeepLinkHandler.parse(intent?.data)
        val debugTrackId = if (BuildConfig.DEBUG) intent.getStringExtra("debug_track_id") else null
        setContent {
            NiuTripTheme {
                val container = (application as NiuTripApp).container
                val cleanup by container.cleanup.collectAsState()
                var launched by rememberSaveable { mutableStateOf(container.launchFinished) }
                if (!launched) LaunchScreen {
                    container.launchFinished = true
                    launched = true
                }
                else if (cleanup != AppContainer.Cleanup.READY) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (cleanup == AppContainer.Cleanup.BUSY) CircularProgressIndicator()
                        else Button(container::retryCleanup) { Text("重试清理本机账号数据") }
                    }
                } else Box {
                    AppNav(
                        container = container,
                        pendingToken = pendingToken.value,
                        debugTrackId = debugTrackId,
                        consumeToken = { pendingToken.value = null },
                    )
                    NoticeBanner(container)
                    ErrorPrompt()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingToken.value = DeepLinkHandler.parse(intent.data)
    }
}
