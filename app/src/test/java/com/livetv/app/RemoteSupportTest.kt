package com.livetv.app
import com.livetv.app.model.VodSite
import org.junit.Assert.*
import org.junit.Test

class RemoteSupportTest {
    private fun site(api: String) = VodSite(api,api,1,api)
    @Test fun picksFiveDistinctHosts() {
        val main = site("https://main.test/vod")
        val others = (1..8).map { site("https://s$it.test/vod") }
        val sites = listOf(main, site("https://main.test/b"),site("invalid"),others[0]) + others
        assertEquals(others.take(5), backupSites(main,sites))
    }
    @Test fun noDuplicatePrimary() {
        val main = site("https://main.test/vod")
        assertTrue(backupSites(main,listOf(main)).isEmpty())
    }
    @Test fun channelCommands() {
        listOf("打开中央一台","切换到CCTV5","湖南卫视","下一台","跳到第三集","快进30秒").forEach { assertTrue(isRemoteCommand(it)) }
    }
    @Test fun partialCommands() {
        listOf("第","切换到","搜索","快进3","中央").forEach { assertFalse(isRemoteCommand(it)) }
    }
}
