package com.niutrip.app.ui.deeplink

import com.niutrip.app.data.remote.ApiException
import com.niutrip.app.data.remote.ApiService
import com.niutrip.app.data.remote.apiCall
import kotlinx.coroutines.CancellationException

enum class IncomingShareDecision { CHECKING, PROMPT, IGNORE, REJECTED }

// Inspect on each opening. A previously valid token may have failed a later review.
suspend fun inspectIncomingShare(
    token: String,
    api: ApiService,
    fromClipboard: Boolean = true,
): IncomingShareDecision = try {
    val share = apiCall { api.inspectShare(token) }
    if (share.is_owner || (fromClipboard && share.is_saved)) IncomingShareDecision.IGNORE
    else IncomingShareDecision.PROMPT
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    if (!fromClipboard && (error as? ApiException)?.shareRejected == true)
        IncomingShareDecision.REJECTED else IncomingShareDecision.IGNORE
}
