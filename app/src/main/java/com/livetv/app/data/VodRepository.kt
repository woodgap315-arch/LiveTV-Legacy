package com.livetv.app.data

import com.livetv.app.model.VodClass
import com.livetv.app.model.VodDetail
import com.livetv.app.model.VodEpisode
import com.livetv.app.model.VodHome
import com.livetv.app.model.VodItem
import com.livetv.app.model.VodLine
import com.livetv.app.model.VodSite
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 影视点播仓库：解析 TVBox / 影视仓 配置里的影视源（sites），并调用苹果 CMS 风格接口
 * 取分类、列表、详情、播放线路。
 *
 * 支持：
 *  - TVBox / 影视仓 配置 JSON（sites 里 type=0 的 XML 接口、type=1 的 JSON 接口）
 *  - 直接填写苹果 CMS 接口地址（如 https://xxx/api.php/provide/vod/）
 *  - type=3 的爬虫源（JAR / JS）需要 TVBox 的爬虫运行环境，本应用不加载，已在解析时过滤
 */
class VodRepository(
    private val http: OkHttpClient
) {

    // ==================== 配置解析 ====================

    fun parseSourceText(url: String, text: String): List<VodSite> {
        val t = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (t.startsWith("{")) {
            val obj = runCatching { JSONObject(t) }.getOrNull()
            if (obj != null && obj.has("sites")) {
                return parseTvBoxConfig(obj)
            }
        }
        if (VodUrlHelper.isVodApiUrl(url)) {
            return listOf(siteFromApiUrl(url, null))
        }
        return emptyList()
    }

    fun parseTvBoxConfig(obj: JSONObject): List<VodSite> {
        val arr = obj.optJSONArray("sites") ?: return emptyList()
        val out = LinkedHashMap<String, VodSite>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val type = s.optInt("type", 3)
            // 只收 JSON / XML 接口；type=3 爬虫、type=4 等需要额外运行环境，跳过
            if (type != 0 && type != 1) continue
            val api = s.str("api")
            if (!api.startsWith("http://", ignoreCase = true) && !api.startsWith("https://", ignoreCase = true)) continue
            val key = s.str("key").ifEmpty { type.toString() + "-" + api.hashCode() }
            val name = VodUrlHelper.cleanName(s.str("name")).ifEmpty { VodUrlHelper.hostOf(api) }
            val site = VodSite(key = key, name = name, type = type, api = api)
            if (!out.containsKey(api) && out.values.none { it.name == site.name && it.api == site.api }) {
                out[api] = site
            }
        }
        return out.values.toList()
    }

    fun siteFromApiUrl(url: String, name: String?): VodSite {
        val u = url.trim()
        return VodSite(
            key = "api-" + u.hashCode(),
            name = (name ?: "").ifEmpty { VodUrlHelper.hostOf(u) + "·API" },
            type = 1,
            api = u
        )
    }

    // ==================== 网络请求 ====================

    private fun get(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", PlaylistRepository.UA)
            .header("Accept", "*/*")
            .build()
        http.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code()}")
            val body = resp.body() ?: throw IllegalStateException("空响应")
            val bytes = body.bytes()
            if (bytes.size > 6 * 1024 * 1024) throw IllegalStateException("响应过大")
            var text = String(bytes, Charsets.UTF_8)
            if (text.contains('\uFFFD')) {
                text = runCatching { String(bytes, charset("GBK")) }.getOrDefault(text)
            }
            return text.removePrefix("\uFEFF")
        }
    }

    private fun apiBase(api: String): String {
        var base = api.trim()
        val q = base.indexOf('?')
        if (q >= 0) {
            val path = base.substring(0, q)
            val kept = base.substring(q + 1).split('&').filter { p ->
                p.isNotEmpty() && !p.startsWith("ac=", true) && !p.startsWith("pg=", true)
            }
            base = if (kept.isEmpty()) path else path + "?" + kept.joinToString("&")
        }
        return base
    }

    private fun apiUrl(api: String, params: String): String {
        val base = apiBase(api)
        val sep = if (base.contains("?")) "&" else "?"
        return base + sep + params
    }

    // ==================== 对外接口 ====================

    /** 首页：一次请求同时拿分类和第一页（最新）列表 */
    fun fetchHome(site: VodSite): VodHome {
        val text = get(apiUrl(site.api, "ac=list&pg=1"))
        return parseList(site.type, text, withClasses = true)
    }

    fun fetchList(site: VodSite, typeId: String, page: Int): VodHome {
        var params = "ac=list&pg=$page"
        if (typeId.isNotEmpty()) params += "&t=$typeId"
        val text = get(apiUrl(site.api, params))
        return parseList(site.type, text, withClasses = false)
    }

    fun posters(site: VodSite, ids: List<String>): Map<String, String> {
        val text = get(apiUrl(site.api, "ac=videolist&ids=" + ids.joinToString(",") { urlEnc(it) }))
        return parseList(site.type, text, false).items.filter { it.pic.isNotBlank() }.associate { it.id to it.pic }
    }

    fun fetchDetail(site: VodSite, vodId: String): VodDetail? {
        val text = get(apiUrl(site.api, "ac=videolist&ids=" + urlEnc(vodId)))
        return parseDetail(site.type, text)
    }

    /** 搜索影片：苹果 CMS 通用 ac=videolist&wd=关键词&pg=页码 */
    fun fetchSearch(site: VodSite, keyword: String, page: Int): VodHome {
        val text = get(apiUrl(site.api, "ac=videolist&wd=" + urlEnc(keyword) + "&pg=$page"))
        return parseList(site.type, text, withClasses = false)
    }

    private fun urlEnc(s: String): String = try {
        URLEncoder.encode(s, "UTF-8")
    } catch (t: Throwable) {
        s
    }

    // ==================== 列表解析 ====================

    private fun parseList(type: Int, text: String, withClasses: Boolean): VodHome {
        val t = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (t.startsWith("<")) return parseXmlList(t)
        val obj = runCatching { JSONObject(t) }.getOrNull()
            ?: throw IllegalStateException("接口返回格式不正确")
        val classes = ArrayList<VodClass>()
        if (withClasses) {
            val carr = obj.optJSONArray("class")
            if (carr != null) {
                for (i in 0 until carr.length()) {
                    val c = carr.optJSONObject(i) ?: continue
                    val id = c.str("type_id")
                    val name = VodUrlHelper.cleanName(c.str("type_name"))
                    if (id.isNotEmpty() && name.isNotEmpty()) classes.add(VodClass(id, name))
                }
            }
        }
        val items = ArrayList<VodItem>()
        val arr = obj.optJSONArray("list")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val v = arr.optJSONObject(i) ?: continue
                val it = toItem(v) ?: continue
                items.add(it)
            }
        }
        val page = obj.str("page").toIntOrNull() ?: 1
        val pageCount = obj.str("pagecount").toIntOrNull() ?: 1
        return VodHome(classes, items, page, pageCount)
    }

    private fun toItem(v: JSONObject): VodItem? {
        val id = v.str("vod_id")
        val name = VodUrlHelper.cleanName(v.str("vod_name"))
        if (id.isEmpty() || name.isEmpty()) return null
        return VodItem(
            id = id,
            name = name,
            pic = v.str("vod_pic").ifBlank { v.str("pic") }.ifBlank { v.str("cover") },
            remarks = v.str("vod_remarks"),
            typeName = v.str("type_name")
        )
    }

    // ==================== 详情解析 ====================

    private fun parseDetail(type: Int, text: String): VodDetail? {
        val t = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (t.startsWith("<")) return parseXmlDetail(t)
        val obj = runCatching { JSONObject(t) }.getOrNull() ?: return null
        val arr = obj.optJSONArray("list") ?: return null
        if (arr.length() == 0) return null
        val v = arr.optJSONObject(0) ?: return null
        val id = v.str("vod_id")
        val name = VodUrlHelper.cleanName(v.str("vod_name"))
        val froms = v.str("vod_play_from").split("$$$")
        val urls = v.str("vod_play_url").split("$$$")
        val lines = ArrayList<VodLine>()
        for (idx in urls.indices) {
            val eps = parseEpisodeBlock(urls[idx])
            if (eps.isEmpty()) continue
            val lineName = VodUrlHelper.cleanName(froms.getOrNull(idx) ?: "").ifEmpty { "线路${idx + 1}" }
            lines.add(VodLine(lineName, eps))
        }
        if (lines.isEmpty()) return null
        return VodDetail(
            id = id,
            name = name.ifEmpty { "未命名影片" },
            lines = preferDirectLines(lines),
            pic = v.str("vod_pic"),
            typeName = v.str("vod_type_name").ifEmpty { v.str("type_name") },
            remarks = v.str("vod_remarks"),
            area = v.str("vod_area"),
            year = v.str("vod_year"),
            content = cleanContent(v.str("vod_content").ifEmpty { v.str("vod_blurb") })
        )
    }

    private fun cleanContent(raw: String): String {
        if (raw.isEmpty()) return ""
        var s = raw.replace(Regex("""<[^>]+>"""), " ")
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "\"")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&#39;", "'")
        return s.replace(Regex("""\s+"""), " ").trim().take(800)
    }

    private fun parseEpisodeBlock(block: String): List<VodEpisode> {
        val eps = ArrayList<VodEpisode>()
        val parts = block.split("#")
        var auto = 0
        for (raw in parts) {
            val ep = raw.trim()
            if (ep.isEmpty()) continue
            auto++
            val dollar = ep.indexOf('$')
            val epName: String
            val epUrl: String
            if (dollar >= 0) {
                epName = ep.substring(0, dollar).trim()
                epUrl = ep.substring(dollar + 1).trim()
            } else {
                epName = "第${auto}集"
                epUrl = ep
            }
            if (!VodUrlHelper.isDirectMedia(epUrl)) continue
            eps.add(VodEpisode(epName.ifEmpty { "第${auto}集" }, epUrl))
        }
        return eps
    }

    /** 能直接播放（直链 m3u8/mp4）的线路排前面；全是需解析网页的线路时也保留，避免无片可看 */
    private fun preferDirectLines(lines: List<VodLine>): List<VodLine> {
        // parseEpisodeBlock 已只保留直链剧集，但线路本身可能被过滤空了不会进来
        return lines.sortedByDescending { line ->
            if (line.episodes.all { VodUrlHelper.isDirectMedia(it.url) }) 1 else 0
        }
    }

    // ==================== XML（type=0）解析 ====================

    private val tyRegex = Regex("""<ty[^>]*\bid="([^"]+)"[^>]*>([^<]*)</ty>""")
    private val videoRegex = Regex("""<video>(.*?)</video>""", RegexOption.DOT_MATCHES_ALL)
    private val ddRegex = Regex("""<dd[^>]*\bflag="([^"]*)"[^>]*>(.*?)</dd>""", RegexOption.DOT_MATCHES_ALL)

    private fun xmlField(block: String, tag: String): String {
        val m = Regex("""<$tag>(.*?)</$tag>""", RegexOption.DOT_MATCHES_ALL).find(block) ?: return ""
        return stripCdata(m.groupValues[1]).trim()
    }

    private fun stripCdata(s: String): String {
        return s.replace("<![CDATA[", "").replace("]]>", "").trim()
    }

    private fun parseXmlList(text: String): VodHome {
        val classes = ArrayList<VodClass>()
        for (m in tyRegex.findAll(text)) {
            val id = m.groupValues[1].trim()
            val name = VodUrlHelper.cleanName(stripCdata(m.groupValues[2]))
            if (id.isNotEmpty() && name.isNotEmpty()) classes.add(VodClass(id, name))
        }
        val items = ArrayList<VodItem>()
        for (m in videoRegex.findAll(text)) {
            val block = m.groupValues[1]
            val id = xmlField(block, "id")
            val name = VodUrlHelper.cleanName(xmlField(block, "name"))
            if (id.isEmpty() || name.isEmpty()) continue
            items.add(
                VodItem(
                    id = id,
                    name = name,
                    pic = xmlField(block, "pic"),
                    remarks = xmlField(block, "note"),
                    typeName = xmlField(block, "type")
                )
            )
        }
        val page = Regex("""<page>(\d+)</page>""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val pageCount = Regex("""<pagecount>(\d+)</pagecount>""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        return VodHome(classes, items, page, pageCount)
    }

    private fun parseXmlDetail(text: String): VodDetail? {
        val block = videoRegex.find(text)?.groupValues?.get(1) ?: return null
        val id = xmlField(block, "id")
        val name = VodUrlHelper.cleanName(xmlField(block, "name"))
        val lines = ArrayList<VodLine>()
        for (m in ddRegex.findAll(block)) {
            val lineName = VodUrlHelper.cleanName(stripCdata(m.groupValues[1]))
            val eps = parseEpisodeBlock(stripCdata(m.groupValues[2]))
            if (eps.isEmpty()) continue
            lines.add(VodLine(lineName.ifEmpty { "线路${lines.size + 1}" }, eps))
        }
        if (lines.isEmpty()) return null
        return VodDetail(
            id = id,
            name = name.ifEmpty { "未命名影片" },
            lines = preferDirectLines(lines),
            pic = xmlField(block, "pic"),
            typeName = xmlField(block, "type"),
            remarks = xmlField(block, "note"),
            area = xmlField(block, "area"),
            year = xmlField(block, "year"),
            content = cleanContent(xmlField(block, "des").ifEmpty { xmlField(block, "content") })
        )
    }

    // ==================== JSON 小工具 ====================

    private fun JSONObject.str(key: String): String {
        val v = opt(key) ?: return ""
        if (v === JSONObject.NULL) return ""
        return v.toString().trim()
    }
}