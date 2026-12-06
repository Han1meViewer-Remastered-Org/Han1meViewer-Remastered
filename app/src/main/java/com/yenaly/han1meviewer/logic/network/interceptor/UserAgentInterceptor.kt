package com.yenaly.han1meviewer.logic.network.interceptor

import com.yenaly.han1meviewer.Preferences
import com.yenaly.han1meviewer.USER_AGENT
import com.yenaly.han1meviewer.util.isSendableUserAgent
import com.yenaly.han1meviewer.util.toOkHttpHeaderValue
import okhttp3.Interceptor
import okhttp3.Response

object UserAgentInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        // 手动导入 Cloudflare Cookie 时用与之绑定的 UA，否则用本机 WebView UA。
        // 再滤一次：覆盖值或机型名里的非 ASCII 会让 OkHttp 在 header() 里直接抛异常。
        val candidate = Preferences.effectiveUserAgent.toOkHttpHeaderValue().trim()
        val userAgent = if (candidate.isSendableUserAgent()) candidate else USER_AGENT
        val request = chain.request().newBuilder()
            .header("User-Agent", userAgent)
            .build()
        return chain.proceed(request)
    }
}
