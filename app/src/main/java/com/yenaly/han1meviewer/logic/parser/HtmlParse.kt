package com.yenaly.han1meviewer.logic.parser

import com.yenaly.han1meviewer.replaceBackupMediaCdnHost
import okhttp3.ResponseBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

internal fun String.toHtmlBody(): Element = Jsoup.parse(this).body()

internal fun ResponseBody.toHtmlBody(): Element {
    if (com.yenaly.han1meviewer.Preferences.useBackupMediaCdn) {
        return use { string().replaceBackupMediaCdnHost() }.toHtmlBody()
    }
    val charsetName = contentType()?.charset()?.name() ?: "UTF-8"
    return byteStream().use { input ->
        Jsoup.parse(input, charsetName, "").body()
    }
}
