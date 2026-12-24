package com.niutrip.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.niutrip.app.ui.theme.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.niutrip.app.data.remote.AppNotice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

@Composable
internal fun NoticeBanner(container: AppContainer) {
    val session by container.tokenStore.session.collectAsState()
    val token = session?.takeIf { it.isNotBlank() } ?: return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var notice by remember(token) { mutableStateOf<AppNotice?>(null) }

    LaunchedEffect(token, lifecycle, notice?.id) {
        if (notice != null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val next = waitForNotice { container.api.claimNotice("Token $token").body() }
            if (token == container.tokenStore.token) notice = next
        }
    }

    notice?.let { message ->
        NoticeCard(message) { notice = null }
    }
}

@Composable
internal fun NoticeCard(message: AppNotice, dismiss: () -> Unit) {
    Surface(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
        shape = RoundedCornerShape(16.dp), color = Color.White, shadowElevation = 7.dp,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(30.dp).background(Green50, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Notifications, null, Modifier.size(18.dp), tint = Green700)
                }
                Text(message.title, color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(message.body, Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
                color = Ink.copy(alpha = .82f), fontSize = 15.sp, lineHeight = 21.sp)
            Button(onClick = dismiss, modifier = Modifier.align(Alignment.CenterHorizontally)
                .widthIn(min = 112.dp).heightIn(min = 44.dp), shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Green500)) {
                Text("确认", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

internal suspend fun waitForNotice(claim: suspend () -> AppNotice?): AppNotice {
    while (true) {
        currentCoroutineContext().ensureActive()
        try {
            claim()?.let { return it }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Optional endpoint, including old servers and offline sessions.
        }
        delay(60_000)
    }
}
