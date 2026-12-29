package com.yenaly.han1meviewer.ui.view.video

import cn.jzvd.JZDataSource
import com.yenaly.han1meviewer.ResolutionLinkMap
import com.yenaly.han1meviewer.logic.network.interceptor.mediaReferer
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class HanimeDataSource : JZDataSource {

    private val urlsList = mutableListOf<Map.Entry<Any?, Any?>>()

    @Suppress("UNCHECKED_CAST")
    constructor(title: String, resolutionLinkMap: ResolutionLinkMap) : this() {
        this.currentUrlIndex = 0
        urlsList.clear()
        this.urlsMap.also { map ->
            map.clear()
            resolutionLinkMap.mapValuesTo(map) { it.value.link }
            urlsList.addAll(map.entries as Set<Map.Entry<Any?, Any?>>)
        }
        this.title = title
        this.headerMap = hashMapOf<String, String>().apply {
            // 本地文件和 Getchu 预告视频不带 Hanime 站点的 Referer。
            val host = resolutionLinkMap.values.firstOrNull()?.link?.toHttpUrlOrNull()?.host
            if (host != null && host != "getchu.com" && !host.endsWith(".getchu.com")) {
                mediaReferer()?.let { put("Referer", it) }
            }
        }
        this.looping = false
        this.objects = null
    }

    override fun getKeyFromDataSource(index: Int): String? {
        return urlsList.getOrNull(index)?.key?.toString()
    }

    override fun getValueFromLinkedMap(index: Int): Any? {
        return urlsList.getOrNull(index)?.value
    }

    private constructor() : super("")


}