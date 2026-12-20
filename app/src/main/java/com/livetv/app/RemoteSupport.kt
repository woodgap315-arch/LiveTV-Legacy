package com.livetv.app

import com.livetv.app.model.VodSite
import java.net.URI

private fun host(site: VodSite) = runCatching { URI(site.api).host?.lowercase() }.getOrNull()

internal fun backupSites(primary: VodSite, sites: List<VodSite>): List<VodSite> {
    val seen = hashSetOf(host(primary))
    return sites.filter { site ->
        val name = host(site)
        name != null && (site.api.startsWith("https://") || site.api.startsWith("http://")) && seen.add(name)
    }.take(5)
}

private val remotePattern = Regex("""(?:暂停|暂停播放|继续|继续播放|上一台|下一台|上一集|下一集|换台|换源|换线路|打开影视|打开电影|频道列表|(?:跳到|跳转到|播放|切换到)?第[0-9一二两三四五六七八九十]+集|(?:快进|快退|后退)[0-9一二两三四五六七八九十]+(?:秒钟|秒|分钟)|(?:切换到|跳到|播放|打开|换到)?(?:(?:中央|央视|CCTV)[0-9一二两三四五六七八九十]+台?|.{2,6}卫视))[。！]?""", RegexOption.IGNORE_CASE)
internal fun isRemoteCommand(text: String) = remotePattern.matches(text)
