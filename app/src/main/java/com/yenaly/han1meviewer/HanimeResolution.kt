package com.yenaly.han1meviewer

import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaTypeOrNull

/**
 * resolution to link map
 */
typealias ResolutionLinkMap = LinkedHashMap<String, HanimeLink>

/**
 * 如果你在其他地方看到了 Quality，那就是 Resolution，我混用了。
 *
 * @project Han1meViewer
 * @author Yenaly Liew
 * @time 2022/10/11 011 21:19
 */
class HanimeResolution {

    /** 以视频高度为键，站点新增 2160 等档位时也能保留。 */
    private val resolutions = mutableMapOf<Int, Pair<String, HanimeLink>>()
    private var unknownResolution: Pair<String, HanimeLink>? = null

    companion object {

        const val RES_4K = "4K"
        const val RES_8K = "8K"
        const val RES_1080P = "1080P"
        const val RES_720P = "720P"
        const val RES_480P = "480P"
        const val RES_240P = "240P"
        const val RES_UNKNOWN = "Unknown"

        val QUALITY_OPTIONS = listOf(RES_480P, RES_720P, RES_1080P, RES_4K)
    }

    /**
     * 解析分辨率，從高到低排列。
     *
     * @param resString 分辨率
     * @param resLink 分辨率對應網址
     * @param type 例如 video/mp4
     */
    fun parseResolution(resString: String?, resLink: String, type: String? = null) {
        val mediaType = type?.toMediaTypeOrNull()?.takeIf {
            it.type.equals("video", ignoreCase = true)
        }
        val link = HanimeLink(resLink, mediaType?.subtype)
        val height = parseHeight(resString)
        if (height == null) {
            unknownResolution = RES_UNKNOWN to link
        } else {
            resolutions[height] = qualityLabel(height) to link
        }
    }

    fun toResolutionLinkMap(): ResolutionLinkMap {
        return linkedMapOf<String, HanimeLink>().apply {
            resolutions.entries.sortedByDescending { it.key }.forEach { (_, resolution) ->
                put(resolution.first, resolution.second)
            }
            unknownResolution?.let { (quality, link) -> put(quality, link) }
        }
    }

    private fun parseHeight(resString: String?): Int? {
        val normalized = resString
            ?.trim()
            ?.uppercase()
            ?.removeSuffix("P")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        return when (normalized) {
            "4K", "UHD" -> 2160
            "8K" -> 4320
            else -> normalized.takeWhile { it.isDigit() }
                .toIntOrNull()
                ?.takeIf { it > 0 }
        }
    }

    private fun qualityLabel(height: Int): String = when (height) {
        2160 -> RES_4K
        4320 -> RES_8K
        else -> "${height}P"
    }
}

@Serializable
data class HanimeLink(
    val link: String,
    val subtype: String?,
) {
    val suffix: String
        get() = when (subtype?.lowercase()) {
            "mp4" -> "mp4"
            "mpeg" -> "mpeg"
            "x-msvideo" -> "avi"
            "3gpp" -> "3gp"
            "3gpp2" -> "3g2"
            "ogg" -> "ogv"
            "mp2t" -> "ts"
            "webm" -> "webm"
            else -> HFileManager.DEF_VIDEO_TYPE
        }
}