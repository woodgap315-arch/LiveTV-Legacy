package com.livetv.app.data

/**
 * 影视源地址的识别工具（纯字符串逻辑，方便单元测试）。
 */
object VodUrlHelper {

    /** 是否可能是影视源地址：TVBox/影视仓 配置（.json）或 苹果 CMS 风格的影视 API */
    fun isVodSourceUrl(url: String): Boolean {
        val u = url.trim().lowercase()
        if (u.isEmpty()) return false
        if (isVodApiUrl(u)) return true
        val path = u.substringBefore('?').substringBefore('#')
        if (path.endsWith(".json")) return true
        return false
    }

    /** 苹果 CMS / maccms 风格接口：https://xxx/api.php/provide/vod 或 /api/maccms */
    fun isVodApiUrl(url: String): Boolean {
        val u = url.trim().lowercase()
        if (u.contains("provide/vod")) return true
        val path = u.substringBefore('?').substringBefore('#')
        if (path.endsWith("/api/maccms") || path.contains("/maccms/")) return true
        // /api.php/provide/vod 的变体，如 /xinlangapi.php/provide/vod
        if (path.contains("api.php") && !path.endsWith(".txt") && !path.endsWith(".m3u") && !path.endsWith(".m3u8")) {
            return true
        }
        return false
    }

    /** 是否能被 ExoPlayer 直接播放的媒体直链（m3u8 / mp4 / flv / ts / mkv 等） */
    fun isDirectMedia(url: String): Boolean {
        val u = url.trim().lowercase()
        if (!(u.startsWith("http://") || u.startsWith("https://"))) return false
        val path = u.substringBefore('?').substringBefore('#')
        val exts = listOf(".m3u8", ".mp4", ".mkv", ".flv", ".ts", ".webm", ".m4v", ".mov", ".avi")
        for (e in exts) {
            if (path.endsWith(e)) return true
        }
        // 少数直链把后缀放在查询参数里，例如 ?url=xxx.m3u8
        if (u.contains(".m3u8")) return true
        return false
    }

    /** 去掉频道/源名里的 emoji 装饰字符（老系统显示成方框）和边框符号 */
    private val decorRegex = Regex("""[\uD83C-\uDBFF\uDC00-\uDFFF\u2600-\u27BF\uFE0F\u200D\u20E3]""")

    fun cleanName(raw: String): String {
        var s = decorRegex.replace(raw, "")
        s = s.trim { c -> c.isWhitespace() || c == '┃' || c == '|' || c == '｜' || c == '•' || c == '-' || c == '_' || c == '·' }
        // 去掉分隔符后两侧残留的空格
        s = s.replace(Regex("""\s*[┃|｜]\s*"""), " ").trim()
        return s.ifEmpty { raw.trim() }
    }

    /** 从地址里取域名当名字 */
    fun hostOf(url: String): String {
        return try {
            val h = java.net.URI(url.trim()).host ?: url
            h.removePrefix("www.")
        } catch (t: Throwable) {
            url
        }
    }
}