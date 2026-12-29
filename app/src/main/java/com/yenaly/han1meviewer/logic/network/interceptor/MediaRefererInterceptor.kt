package com.yenaly.han1meviewer.logic.network.interceptor

import com.yenaly.han1meviewer.HANIME_BASE_URL
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

/**
 * 部分镜像站的影片 CDN 会校验 Referer，缺失时只返回占位影片。
 * 经 HttpUrl 规范化，避免自定义镜像地址里的非 ASCII 字符导致请求头异常。
 */
fun mediaReferer(): String? = HANIME_BASE_URL.toHttpUrlOrNull()?.toString()

object MediaRefererInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val referer = mediaReferer() ?: return chain.proceed(chain.request())
        val request = chain.request().newBuilder()
            .header("Referer", referer)
            .build()
        return chain.proceed(request)
    }
}
