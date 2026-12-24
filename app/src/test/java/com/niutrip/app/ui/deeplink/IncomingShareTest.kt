package com.niutrip.app.ui.deeplink

import com.niutrip.app.data.remote.ApiException
import com.niutrip.app.data.remote.ShareInspectOut
import com.niutrip.app.data.remote.StubApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class IncomingShareTest {

    @Test fun rejectedLinkIsOnlyReportedOnExplicitOpen() = runTest {
        var rejected = false
        val api = object : StubApi() {
            override suspend fun inspectShare(token: String): ShareInspectOut {
                if (rejected) throw ApiException(404, "已停止分享", shareRejected = true)
                return ShareInspectOut(is_owner = false)
            }
        }
        assertEquals(IncomingShareDecision.PROMPT, inspectIncomingShare("same", api, false))
        rejected = true
        assertEquals(IncomingShareDecision.REJECTED, inspectIncomingShare("same", api, false))
        assertEquals(IncomingShareDecision.IGNORE, inspectIncomingShare("same", api, true))
    }

    @Test fun `own share link is ignored`() = runTest {
        val api = object : StubApi() {
            override suspend fun inspectShare(token: String) = ShareInspectOut(is_owner = true)
        }
        val decision = inspectIncomingShare("mine", api)
        assertEquals(IncomingShareDecision.IGNORE, decision)
    }

    @Test fun `another users share link prompts`() = runTest {
        val api = object : StubApi() {
            override suspend fun inspectShare(token: String) = ShareInspectOut(is_owner = false)
        }
        val decision = inspectIncomingShare("theirs", api)
        assertEquals(IncomingShareDecision.PROMPT, decision)
    }

    @Test fun `already saved clipboard share is ignored`() = runTest {
        val api = object : StubApi() {
            override suspend fun inspectShare(token: String) = ShareInspectOut(is_owner = false, is_saved = true)
        }
        val decision = inspectIncomingShare("saved", api, fromClipboard = true)
        assertEquals(IncomingShareDecision.IGNORE, decision)
    }

    @Test fun `already saved explicit link can still be opened`() = runTest {
        val api = object : StubApi() {
            override suspend fun inspectShare(token: String) = ShareInspectOut(is_owner = false, is_saved = true)
        }
        val decision = inspectIncomingShare("saved", api, fromClipboard = false)
        assertEquals(IncomingShareDecision.PROMPT, decision)
    }

    @Test fun `invalid or unreachable share link does not prompt`() = runTest {
        val api = object : StubApi() {
            override suspend fun inspectShare(token: String): ShareInspectOut = error("offline")
        }
        val decision = inspectIncomingShare("bad", api)
        assertEquals(IncomingShareDecision.IGNORE, decision)
    }
}
