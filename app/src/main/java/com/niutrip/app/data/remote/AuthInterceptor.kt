package com.niutrip.app.data.remote

import android.os.Build
import java.net.URLEncoder
import com.niutrip.app.BuildConfig
import com.niutrip.app.data.TokenStore
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

private const val ACTIVITY = "/user/client-activity/"
private val clientPaths = listOf("/auth/login/", "/auth/sms-login/", "/auth/register/", ACTIVITY)

internal fun Request.withAppInfo(
    osVersion: String? = Build.VERSION.RELEASE,
    deviceModel: String? = Build.MODEL,
): Request {
    if (method != "POST" || clientPaths.none { url.encodedPath.endsWith(it) }) return this
    return newBuilder()
        .header("X-App-Platform", "android")
        .header("X-App-Version", BuildConfig.VERSION_NAME)
        .header("X-App-Build", BuildConfig.VERSION_CODE.toString())
        .apply {
            if (osVersion != null && osVersion.matches(Regex("[0-9][0-9A-Za-z._+-]{0,31}"))) {
                header("X-OS-Version", osVersion)
            }
            val model = deviceModel?.trim().orEmpty()
            if (model.length in 1..100 && !model.equals("unknown", ignoreCase = true)) {
                // OkHttp requires ASCII headers. Keep spaces distinct from literal plus signs.
                header("X-Device-Model", URLEncoder.encode(model, "UTF-8").replace("+", "%20"))
            }
        }
        .build()
}

class AuthInterceptor(private val tokens: TokenStore) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        // Claims and deletion retries are bound to the initiating session.
        if (chain.request().header("Authorization") != null) {
            return chain.proceed(chain.request())
        }
        val request = chain.request().withAppInfo().newBuilder().apply {
            tokens.token?.let { header("Authorization", "Token $it") }
        }.build()
        // An optional report must never sign out a user, including after an account switch.
        return chain.proceed(request).also {
            if (it.code in 500..599) {
                com.niutrip.app.Diagnostics.record("server", it.code.toString(), request.url.encodedPath)
            }
            if (it.code == 401 && !request.url.encodedPath.endsWith(ACTIVITY) &&
                request.header("Authorization") == "Token ${tokens.token}") tokens.clear()
        }
    }
}
