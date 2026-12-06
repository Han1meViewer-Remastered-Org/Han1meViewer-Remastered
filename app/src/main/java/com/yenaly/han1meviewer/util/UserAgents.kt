package com.yenaly.han1meviewer.util

import android.content.Context
import android.webkit.WebSettings
import com.yenaly.han1meviewer.USER_AGENT

/**
 * 启动时从系统 WebView 读到的 UA。普通请求在没有手动覆盖时用它，
 * 避免默认字符串里的 Chrome 版本和内核真实版本对不上。
 */
@Volatile
var deviceUserAgent: String = USER_AGENT
    private set

fun installDeviceUserAgent(context: Context) {
    val raw = runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull()
    deviceUserAgent = normalizeWebViewUserAgent(raw)
}

/**
 * 把 Android WebView 自带的 UA 规整成「看起来像普通 Chrome 移动版」的形式：
 * 去掉 `; wv`、`Build/xxx`、`Version/4.0` 这几个 WebView 专属标记，
 * 其余部分（**尤其是 Chrome 主版本号**）原样保留。
 *
 * 为什么必须保留真实版本号：WebView 发出的请求会自动带上 `sec-ch-ua` 系列请求头，
 * 里面的 Chrome 版本取自内核实际版本，**无法**被 [android.webkit.WebSettings.setUserAgentString] 覆盖。
 * 如果 UA 字符串里硬写一个远新于内核的版本（本应用默认 [USER_AGENT] 写的是 Chrome/149），
 * Cloudflare 交叉校验时会发现两者对不上，判定为可疑客户端——表现就是挑战页面能正常加载，
 * 但交互式验证组件迟迟不渲染，用户永远等不到那个勾选框。
 *
 * @param rawUserAgent WebView 未被覆盖时自带的 UA（`settings.userAgentString` 的初始值）
 * @return 规整后的 UA；识别不出 Chrome 内核时退回内置的 [USER_AGENT]
 */
fun normalizeWebViewUserAgent(rawUserAgent: String?): String {
    if (rawUserAgent.isNullOrBlank()) return USER_AGENT
    val normalized = rawUserAgent
        .toOkHttpHeaderValue()
        .replace("; wv)", ")")
        .replace(BUILD_TAG_REGEX, "")
        .replace(WEBVIEW_VERSION_TAG_REGEX, "")
        .replace(MULTI_SPACE_REGEX, " ")
        .replace(" )", ")")
        .trim()
    return if (normalized.contains("Chrome/")) normalized else USER_AGENT
}

/**
 * OkHttp 只接受制表符和 \u0020..\u007e。机型名、手动粘贴的 UA 里一旦出现
 * 中文、控制符或其它非 ASCII，[okhttp3.Headers.Builder.header] 会直接抛
 * IllegalArgumentException，请求还没发出去进程就崩了。
 * 这里只删掉非法字符，Chrome 版本号那些 ASCII 原样留下。
 */
fun String.toOkHttpHeaderValue(): String = buildString(length) {
    for (c in this@toOkHttpHeaderValue) {
        if (c == '\t' || c in '\u0020'..'\u007e') append(c)
    }
}

/** 滤完非法字符后，仍然得像浏览器 UA。插件清单、手填的「User-Agent」不能拿去当请求头。 */
fun String.isSendableUserAgent(): Boolean = contains("Chrome/") || contains("Mozilla/")

/**
 * 从 UA 字符串里取出 Chrome 主版本号，取不到返回 null。
 * 只信任正则实际匹配到的结果，匹配不上一律按「无法识别」处理。
 */
fun extractChromeMajorVersion(userAgent: String?): Int? =
    userAgent?.let { CHROME_VERSION_REGEX.find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }

private val BUILD_TAG_REGEX = Regex("""\sBuild/[^;)]*""")
private val WEBVIEW_VERSION_TAG_REGEX = Regex("""\sVersion/\d+(\.\d+)*""")
private val MULTI_SPACE_REGEX = Regex("""\s+""")
private val CHROME_VERSION_REGEX = Regex("""Chrome/(\d+)[\d.]*""")
