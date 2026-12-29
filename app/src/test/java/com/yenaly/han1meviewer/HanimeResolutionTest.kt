package com.yenaly.han1meviewer

import org.junit.Assert.assertEquals
import org.junit.Test

class HanimeResolutionTest {

    @Test
    fun keeps4kAndSortsFromHighest() {
        val resolution = HanimeResolution()
        listOf("720", "480", "1080", "2160").forEach {
            resolution.parseResolution(it, "https://example.com/$it.mp4", "video/mp4")
        }
        assertEquals(listOf("4K", "1080P", "720P", "480P"), resolution.toResolutionLinkMap().keys.toList())
    }

    @Test
    fun missingSizeFallsBackToUnknown() {
        val resolution = HanimeResolution()
        resolution.parseResolution(null, "https://example.com/index.m3u8")
        assertEquals(listOf(HanimeResolution.RES_UNKNOWN), resolution.toResolutionLinkMap().keys.toList())
    }
}
