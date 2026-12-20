package com.livetv.app.data

import com.livetv.app.model.Channel

/**
 * 直播列表解析器，同时支持影视仓 / TVBox 通用的两种格式：
 *
 * 1) M3U / M3U8：
 *    #EXTINF:-1 tvg-name="..." tvg-logo="..." group-title="...",频道名
 *    http://...
 *
 * 2) TXT（影视仓“直播地址”最常见的格式）：
 *    央视频道,#genre#
 *    CCTV1,http://...
 *    CCTV1,http://...（同名频道的多条线路自动合并）
 *
 * 自动识别：内容里有 #EXTINF 按 M3U 解析，否则按 TXT 解析。
 * 只接受 http / https 线路（老盒子播不了 rtp / udp 组播）。
 */
object M3uParser {

    private val attrRegex = Regex("""([A-Za-z0-9_-]+)="([^"]*)"""")
    private val genreRegex = Regex("""(?i)#genre#""")
    /** 国旗 emoji、变体选择符等装饰字符（API 19 上会显示成方框，分组名里直接去掉） */
    private val decorRegex = Regex("""[\uD83C-\uDBFF\uDC00-\uDFFF\u2600-\u27BF\uFE0F\u200D\u20E3]""")
    private val blockedGroups = setOf("更新时间")

    fun parse(content: String): List<Channel> {
        return if (content.contains("#EXTINF", ignoreCase = true)) parseM3u(content)
        else parseTxt(content)
    }

    private fun parseM3u(content: String): List<Channel> {
        val lines = content.replace("\r", "").split("\n")
        val order = LinkedHashMap<String, MutableChannel>()

        var pendingName: String? = null
        var pendingTvgName: String? = null
        var pendingGroup: String = "其他"
        var pendingLogo: String? = null

        for (raw in lines) {
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isEmpty()) continue

            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val attrs = HashMap<String, String>()
                    for (m in attrRegex.findAll(line)) {
                        attrs[m.groupValues[1].lowercase()] = m.groupValues[2].trim()
                    }
                    pendingTvgName = attrs["tvg-name"]?.takeIf { it.isNotEmpty() }
                    val comma = line.lastIndexOf(',')
                    val title = if (comma >= 0) line.substring(comma + 1).trim() else ""
                    pendingName = title.takeIf { it.isNotEmpty() }
                        ?: pendingTvgName
                        ?: "未命名频道"
                    pendingGroup = attrs["group-title"]?.takeIf { it.isNotEmpty() } ?: "其他"
                    pendingLogo = attrs["tvg-logo"]?.takeIf { it.isNotEmpty() }
                }

                line.startsWith("#") -> {
                    // 其他扩展标签，忽略
                }

                line.contains("://") -> {
                    val name = pendingName
                    if (name != null) {
                        val url = line
                        val existing = order[name]
                        if (existing == null) {
                            order[name] = MutableChannel(
                                name = name,
                                group = pendingGroup,
                                logo = pendingLogo,
                                urls = mutableListOf(url)
                            )
                        } else {
                            if (url !in existing.urls) existing.urls.add(url)
                            if (existing.logo == null && pendingLogo != null) {
                                existing.logo = pendingLogo
                            }
                        }
                    }
                    pendingName = null
                    pendingTvgName = null
                    pendingGroup = "其他"
                    pendingLogo = null
                }
            }
        }

        return toChannels(order)
    }

    private fun parseTxt(content: String): List<Channel> {
        val lines = content.replace("\r", "").split("\n")
        val order = LinkedHashMap<String, MutableChannel>()
        var group = "其他"

        for (raw in lines) {
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isEmpty() || line.startsWith("#")) continue

            // 分组行：央视频道,#genre#
            if (line.contains("#genre#", ignoreCase = true)) {
                val name = genreRegex.replace(line, "").trim().trimEnd(',').trim()
                val cleaned = decorRegex.replace(name, "").trim()
                group = cleaned.ifEmpty { "其他" }
                continue
            }

            // 频道行：频道名,url
            var comma = line.indexOf(',')
            if (comma <= 0) comma = line.indexOf('，')
            if (comma <= 0) continue
            val name = line.substring(0, comma).trim()
            if (name.isEmpty() || blockedGroups.contains(group)) continue
            val urlPart = line.substring(comma + 1).trim()
            if (!urlPart.contains("://")) continue

            val urls = urlPart.split('#')
                .map { it.trim() }
                .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
            if (urls.isEmpty()) continue

            val existing = order[name]
            if (existing == null) {
                order[name] = MutableChannel(name, group, null, urls.toMutableList())
            } else {
                for (u in urls) if (u !in existing.urls) existing.urls.add(u)
            }
        }

        return toChannels(order)
    }

    private fun toChannels(order: Map<String, MutableChannel>): List<Channel> {
        return order.values.mapIndexed { index, c ->
            Channel(
                id = "ch-$index-${c.name.hashCode()}",
                name = c.name,
                group = c.group,
                logo = c.logo,
                urls = c.urls.toList()
            )
        }
    }

    private class MutableChannel(
        val name: String,
        val group: String,
        var logo: String?,
        val urls: MutableList<String>
    )
}