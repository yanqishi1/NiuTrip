package com.niutrip.app.data.remote

import com.niutrip.app.BuildConfig
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Test

class AppInfoTest {
    private fun post(path: String) = Request.Builder().url("https://example.org/api/$path")
        .post("".toRequestBody()).build().withAppInfo("15", "小米 15+")

    @Test fun usesInstalledVersionForLoginAndForegroundOnly() {
        for (path in listOf("auth/register/", "auth/login/", "auth/sms-login/", "user/client-activity/")) {
            val request = post(path)
            assertEquals("android", request.header("X-App-Platform"))
            assertEquals("15", request.header("X-OS-Version"))
            assertEquals("%E5%B0%8F%E7%B1%B3%2015%2B", request.header("X-Device-Model"))
            assertEquals(BuildConfig.VERSION_NAME, request.header("X-App-Version"))
            assertEquals(BuildConfig.VERSION_CODE.toString(), request.header("X-App-Build"))
        }
        for (path in listOf("tracks/123/points/", "user/notices/claim/", "auth/sms-code/")) {
            assertNull(post(path).header("X-OS-Version"))
            assertNull(post(path).header("X-Device-Model"))
        }
        assertNull(post("tracks/123/points/").header("X-App-Platform"))
        assertNull(post("auth/sms-code/").header("X-App-Version"))
    }
}
