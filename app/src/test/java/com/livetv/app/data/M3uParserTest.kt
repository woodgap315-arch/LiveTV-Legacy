package com.livetv.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uParserTest {

    @Test
    fun parsesAttributesTitleAndGroups() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-name="CCTV1" tvg-logo="http://logo/1.png" group-title="央视频道", CCTV-1
            http://example.com/cctv1.m3u8
            #EXTVLCOPT:http-user-agent=x
            #EXTINF:-1 group-title="卫视频道",浙江卫视
            https://example.com/zj.m3u8?token=abc
        """.trimIndent()

        val channels = M3uParser.parse(m3u)
        assertEquals(2, channels.size)
        assertEquals("CCTV-1", channels[0].name)
        assertEquals("央视频道", channels[0].group)
        assertEquals("http://logo/1.png", channels[0].logo)
        assertEquals(listOf("http://example.com/cctv1.m3u8"), channels[0].urls)
        assertEquals("浙江卫视", channels[1].name)
        assertEquals("卫视频道", channels[1].group)
    }

    @Test
    fun mergesSameNameChannelsIntoMultipleSources() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="央视",CCTV-1
            http://a/1.m3u8
            #EXTINF:-1 group-title="央视",CCTV-1
            http://b/1.m3u8
            #EXTINF:-1 group-title="央视",CCTV-1
            http://a/1.m3u8
        """.trimIndent()

        val channels = M3uParser.parse(m3u)
        assertEquals(1, channels.size)
        assertEquals(listOf("http://a/1.m3u8", "http://b/1.m3u8"), channels[0].urls)
    }

    @Test
    fun fallsBackToTvgNameAndDefaultGroup() {
        val m3u = """
            #EXTINF:-1 tvg-name="CCTV5", 
            http://c/5.m3u8
        """.trimIndent()

        val channels = M3uParser.parse(m3u)
        assertEquals(1, channels.size)
        assertEquals("CCTV5", channels[0].name)
        assertEquals("其他", channels[0].group)
    }

    @Test
    fun ignoresLinesBeforeAnyExtinf() {
        val m3u = """
            #EXTM3U
            http://orphan/live.m3u8
            #EXTINF:-1,CCTV2
            http://c/2.m3u8
        """.trimIndent()

        val channels = M3uParser.parse(m3u)
        assertEquals(1, channels.size)
        assertEquals("CCTV2", channels[0].name)
        assertTrue(channels[0].id.startsWith("ch-"))
    }

    @Test
    fun parsesTvBoxTxtWithGenresAndMergesLines() {
        val txt = """
            央视,#genre#
            CCTV1,http://a/cctv1.m3u8
            CCTV1,http://b/cctv1.m3u8
            CCTV1,http://a/cctv1.m3u8
            河南,#genre#
            河南卫视,http://a/hnws.m3u8
        """.trimIndent()

        val channels = M3uParser.parse(txt)
        assertEquals(2, channels.size)
        assertEquals("CCTV1", channels[0].name)
        assertEquals("央视", channels[0].group)
        assertEquals(listOf("http://a/cctv1.m3u8", "http://b/cctv1.m3u8"), channels[0].urls)
        assertEquals("河南卫视", channels[1].name)
        assertEquals("河南", channels[1].group)
    }

    @Test
    fun tvBoxTxtStripsEmojiFromGenreAndSkipsNonHttpLines() {
        val txt = """
            🇨🇳IPV4线路,#genre#
            CCTV5,http://a/cctv5.m3u8
            组播台,rtp://239.1.1.1:1234
            CCTV5,udp://239.1.1.2:1234
            多线路,http://a/1.m3u8#http://b/1.m3u8#rtp://1.2.3.4:5
            """.trimIndent()

        val channels = M3uParser.parse(txt)
        assertEquals(2, channels.size)
        assertEquals("IPV4线路", channels[0].group)
        assertEquals(listOf("http://a/cctv5.m3u8"), channels[0].urls)
        assertEquals("多线路", channels[1].name)
        assertEquals(listOf("http://a/1.m3u8", "http://b/1.m3u8"), channels[1].urls)
    }

    @Test
    fun tvBoxTxtSkipsUpdateTimeGroupAndDefaultsToOtherGroup() {
        val withNotice = """
            更新时间,#genre#
            20261216,http://a/notice.mp4

            央视,#genre#
            CCTV1,http://a/cctv1.m3u8
        """.trimIndent()
        val channels = M3uParser.parse(withNotice)
        assertEquals(1, channels.size)
        assertEquals("CCTV1", channels[0].name)
        assertEquals("央视", channels[0].group)

        val noGenre = "未分组频道,http://a/x.m3u8"
        val plain = M3uParser.parse(noGenre)
        assertEquals(1, plain.size)
        assertEquals("未分组频道", plain[0].name)
        assertEquals("其他", plain[0].group)
    }
}