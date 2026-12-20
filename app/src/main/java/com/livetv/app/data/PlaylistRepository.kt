package com.livetv.app.data

import android.content.Context
import android.net.Uri
import com.livetv.app.model.Channel
import com.livetv.app.model.VodClass
import com.livetv.app.model.VodHome
import com.livetv.app.model.VodItem
import com.livetv.app.model.VodSite
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.SecureRandom
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

data class LoadOutcome(
    val channels: List<Channel>,
    val sourceLabel: String,
    val fromCache: Boolean,
    val error: String? = null
)

/**
 * 旧版（Android 4.4）用的源仓库：
 *  - 网络请求用 OkHttp 3.12，并通过 [Tls12SocketFactory] 在 API 19 上强制启用 TLS 1.2
 *  - 同步阻塞方法，由调用方放到后台线程执行
 *  - 直播源与影视源分开管理：直播源给频道列表，影视源（TVBox / 影视仓 配置、苹果 CMS 接口）给“影视”板块
 *  - 加载策略：缓存秒开 + 多源并发 + 第一个成功后短暂收集其余已完成源，避免串行等待
 */
class PlaylistRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val legacyCacheFile = File(appContext.filesDir, "last_playlist.m3u")
    private val channelsCacheFile = File(appContext.filesDir, "channels_cache.json")
    private val vodSitesCacheFile = File(appContext.filesDir, "vod_sites_cache.json")
    private val vodHomeCacheFile = File(appContext.filesDir, "vod_home_cache.json")
    private val vodHomeMem = LinkedHashMap<String, VodHome>()
    private var vodHomeDiskLoaded = false

    /** 给 ExoPlayer 的 OkHttpDataSource 复用同一个 client（带 TLS 1.2 补丁） */
    val httpClient: OkHttpClient = buildClient(connectSec = 8, readSec = 15)

    /** 拉列表/接口用的快客户端：超时更短，避免一个死源拖慢整体加载 */
    val fastClient: OkHttpClient = buildClient(connectSec = 4, readSec = 8)

    /** 影视点播仓库（解析 TVBox / 影视仓 配置、请求影视接口） */
    val vod = VodRepository(fastClient)

    @Volatile
    private var vodSitesMem: List<VodSite>? = null
    @Volatile
    private var vodSitesMemSig: String = ""

    // ==================== 设置项 ====================

    var customLiveLines: List<String>
        get() = prefs.getString(KEY_CUSTOM_LIVE, "")!!.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        set(value) {
            prefs.edit().putString(KEY_CUSTOM_LIVE, value.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")).apply()
        }

    var customVodLines: List<String>
        get() = prefs.getString(KEY_CUSTOM_VOD, "")!!.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        set(value) {
            prefs.edit().putString(KEY_CUSTOM_VOD, value.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")).apply()
        }

    /** 实际使用的直播源：自定义优先，否则内置默认直播源 */
    fun liveSourceLines(): List<String> = customLiveLines.ifEmpty { DEFAULT_SOURCES.map { it.first } }

    /** 实际使用的影视源：自定义优先，否则内置 27 个影视源 */
    fun vodSourceLines(): List<String> = customVodLines.ifEmpty { BUILTIN_VOD_SOURCES }

    var lastVodSiteApi: String
        get() = prefs.getString(KEY_LAST_VOD_SITE, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_LAST_VOD_SITE, value).apply()
        }

    /** 把用户批量粘贴的地址按类型分到直播/影视两个列表 */
    fun setBatchSources(lines: List<String>) {
        val clean = lines.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val live = clean.filter { !VodUrlHelper.isVodSourceUrl(it) }
        val vod = clean.filter { VodUrlHelper.isVodSourceUrl(it) }
        customLiveLines = live
        customVodLines = vod
    }

    fun resetSources() {
        prefs.edit().remove(KEY_CUSTOM_LIVE).remove(KEY_CUSTOM_VOD).apply()
        vodSitesMem = null
        vodSitesMemSig = ""
        runCatching { vodSitesCacheFile.delete() }
    }

    /** 一键恢复内置的 10 个影视源（不动直播源设置） */
    fun restoreBuiltinVodSources() {
        prefs.edit().remove(KEY_CUSTOM_VOD).apply()
        vodSitesMem = null
        vodSitesMemSig = ""
        runCatching { vodSitesCacheFile.delete() }
    }

    var lastChannelName: String
        get() = prefs.getString(KEY_LAST_CHANNEL, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_LAST_CHANNEL, value).apply()
        }

    var resizeModeIndex: Int
        get() = prefs.getInt(KEY_RESIZE_MODE, 0)
        set(value) {
            prefs.edit().putInt(KEY_RESIZE_MODE, value).apply()
        }

    // ==================== 直播列表 ====================

    private fun liveSig(): String = liveSourceLines().joinToString("\n").hashCode().toString()

    /** 读取上次成功加载的直播频道缓存（与当前直播源匹配才返回），用于启动秒开 */
    fun loadCachedChannels(): LoadOutcome? {
        return runCatching {
            if (!channelsCacheFile.isFile) return null
            val root = JSONObject(channelsCacheFile.readText())
            if (root.optString("sig") != liveSig()) return null
            val arr = root.optJSONArray("channels") ?: return null
            val list = ArrayList<Channel>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val urlsArr = o.optJSONArray("urls") ?: continue
                val urls = ArrayList<String>()
                for (j in 0 until urlsArr.length()) {
                    val u = urlsArr.optString(j)
                    if (u.isNotEmpty()) urls.add(u)
                }
                if (urls.isEmpty()) continue
                val logo = o.optString("logo", "")
                list.add(
                    Channel(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        group = o.optString("group", "其他"),
                        logo = logo.ifEmpty { null },
                        urls = urls
                    )
                )
            }
            if (list.isEmpty()) null
            else LoadOutcome(list, root.optString("label", "上次缓存"), true, null)
        }.getOrNull()
    }

    private fun saveChannelsCache(channels: List<Channel>, label: String) {
        runCatching {
            val root = JSONObject()
            root.put("sig", liveSig())
            root.put("label", label)
            val arr = JSONArray()
            for (c in channels) {
                val o = JSONObject()
                o.put("id", c.id)
                o.put("name", c.name)
                o.put("group", c.group)
                if (c.logo != null) o.put("logo", c.logo)
                val ua = JSONArray()
                for (u in c.urls) ua.put(u)
                o.put("urls", ua)
                arr.put(o)
            }
            root.put("channels", arr)
            channelsCacheFile.writeText(root.toString())
        }
    }

    /** 并发拉取所有直播源：拿到第一个成功结果后，最多再多等 1.2 秒收集已完成的其它源并合并 */
    fun loadPlaylist(first: ((LoadOutcome) -> Unit)? = null): LoadOutcome {
        val lines = liveSourceLines()
        val results = fetchLiveParallel(lines, first)
        if (results.isNotEmpty()) {
            val merged = mergeChannels(results.map { it.second })
            val label = if (results.size == 1) results[0].first
            else "${results.size} 个源合并（${results.joinToString("、") { shortLabel(it.first) }}）"
            saveChannelsCache(merged, label)
            runCatching { legacyCacheFile.delete() }
            return LoadOutcome(merged, label, false, null)
        }

        // 网络源全部失败，尝试上次缓存
        val cached = runCatching {
            if (channelsCacheFile.isFile) {
                val root = JSONObject(channelsCacheFile.readText())
                val arr = root.optJSONArray("channels") ?: JSONArray()
                val list = ArrayList<Channel>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val ua = o.optJSONArray("urls") ?: continue
                    val urls = ArrayList<String>()
                    for (j in 0 until ua.length()) ua.optString(j).takeIf { it.isNotEmpty() }?.let { urls.add(it) }
                    if (urls.isNotEmpty()) {
                        list.add(
                            Channel(
                                o.optString("id"), o.optString("name"), o.optString("group", "其他"),
                                o.optString("logo", "").ifEmpty { null }, urls
                            )
                        )
                    }
                }
                list
            } else emptyList()
        }.getOrDefault(emptyList())
        if (cached.isNotEmpty()) {
            return LoadOutcome(cached, "上次缓存", true, "直播源暂时无法访问")
        }

        // 最后使用内置备用频道
        val bundled = runCatching {
            val text = appContext.assets.open("default_playlist.m3u")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            M3uParser.parse(text)
        }.getOrDefault(emptyList())
        return LoadOutcome(bundled, "内置备用频道", true, "直播源暂时无法访问")
    }

    private fun shortLabel(label: String): String {
        var s = label
        val l = s.indexOf('（')
        if (l > 0) s = s.substring(0, l)
        return s.trim()
    }

    private fun fetchLiveParallel(lines: List<String>, first: ((LoadOutcome) -> Unit)?): List<Pair<String, List<Channel>>> {
        if (lines.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(minOf(4, lines.size))
        val ecs = ExecutorCompletionService<IndexedResult>(pool)
        val futures = ArrayList<Future<IndexedResult>>()
        for ((index, url) in lines.withIndex()) {
            val label = labelFor(url)
            futures.add(ecs.submit(Callable {
                val text = fetch(fastClient, url)
                // 配置 JSON 不是直播列表，跳过
                val trimmed = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
                if (trimmed.startsWith("{") && trimmed.contains("\"sites\"")) {
                    throw IllegalStateException("这是影视配置，不是直播源")
                }
                val parsed = M3uParser.parse(text)
                if (parsed.isEmpty()) throw IllegalStateException("未解析到频道")
                IndexedResult(index, label, parsed)
            }))
        }

        val results = ArrayList<IndexedResult>()
        var finished = 0
        val startAt = System.currentTimeMillis()
        // 总等待上限 8.5 秒；首选源（第 1 个）成功后再等 0.9 秒收集其它已完成的源；
        // 首选源迟迟不回时最多等到 6 秒，然后采用已到的源（兼容延迟高的网络）
        var deadline = startAt + 8500
        var firstOk = false
        while (finished < lines.size) {
            val wait = deadline - System.currentTimeMillis()
            if (wait <= 0) break
            val f = ecs.poll(wait, TimeUnit.MILLISECONDS) ?: break
            finished++
            try {
                val r = f.get()
                results.add(r)
                if (results.size == 1 && lines.size > 1)
                    first?.invoke(LoadOutcome(r.channels, r.label, false, null))
                firstOk = true
                val now = System.currentTimeMillis()
                if (r.index == 0) {
                    deadline = minOf(deadline, now + 900)
                } else if (now >= startAt + 6000) {
                    deadline = minOf(deadline, now + 900)
                }
            } catch (_: Throwable) {
                // 某个源失败，继续等其它源
                if (firstOk) {
                    val now = System.currentTimeMillis()
                    if (now >= startAt + 6000) deadline = minOf(deadline, now + 600)
                }
            }
        }
        for (f in futures) f.cancel(true)
        pool.shutdownNow()
        // 按源列表顺序输出：默认源 1 的频道表作为主表，其它源只追加线路
        results.sortBy { it.index }
        return results.map { it.label to it.channels }
    }

    private class IndexedResult(
        val index: Int,
        val label: String,
        val channels: List<Channel>
    )

    private fun mergeChannels(list: List<List<Channel>>): List<Channel> {
        val map = LinkedHashMap<String, MutableChannel>()
        for (chs in list) {
            for (c in chs) {
                val m = map[c.name]
                if (m == null) {
                    map[c.name] = MutableChannel(c.id, c.name, c.group, c.logo, c.urls.toMutableList())
                } else {
                    for (u in c.urls) {
                        if (m.urls.size >= 24) break
                        if (u !in m.urls) m.urls.add(u)
                    }
                    if (m.logo == null && c.logo != null) m.logo = c.logo
                }
            }
        }
        return map.values.mapIndexed { index, c ->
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
        val id: String,
        val name: String,
        val group: String,
        var logo: String?,
        val urls: MutableList<String>
    )

    private fun labelFor(url: String): String {
        DEFAULT_SOURCES.firstOrNull { it.first == url }?.let { return it.second }
        return "自定义源（${VodUrlHelper.hostOf(url)}）"
    }

    /** 本地导入的直播列表文本（M3U / TXT） */
    fun parseText(text: String, label: String): LoadOutcome {
        val parsed = M3uParser.parse(text)
        return if (parsed.isNotEmpty()) {
            LoadOutcome(parsed, label, false, null)
        } else {
            LoadOutcome(emptyList(), label, false, "文件中没有解析到频道")
        }
    }

    fun readTextFromUri(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                decode(input.readBytes())
            }
        }.getOrNull()
    }

    // ==================== 影视源（TVBox / 影视仓） ====================

    private fun vodSig(): String = vodSourceLines().joinToString("\n").hashCode().toString()

    /**
     * 取影视源站点列表：内存缓存 → 磁盘缓存 → 并发拉取配置并解析。
     * 直接填写的苹果 CMS 接口地址不需要联网即可成为站点；.json 配置并发拉取并解析出 type=0/1 的站点。
     */
    @Synchronized fun loadVodSites(force: Boolean = false): List<VodSite> {
        val lines = vodSourceLines()
        val sig = vodSig()
        if (!force) {
            val mem = vodSitesMem
            if (mem != null && vodSitesMemSig == sig) return mem
            val disk = readVodSitesCache(sig)
            if (disk != null && disk.isNotEmpty()) {
                vodSitesMem = disk
                vodSitesMemSig = sig
                return disk
            }
        }
        val sites = fetchVodSitesParallel(lines)
        if (sites.isNotEmpty()) {
            vodSitesMem = sites
            vodSitesMemSig = sig
            saveVodSitesCache(sig, sites)
        }
        return sites
    }

    private fun fetchVodSitesParallel(lines: List<String>): List<VodSite> {
        if (lines.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(minOf(4, lines.size))
        val ecs = ExecutorCompletionService<List<VodSite>>(pool)
        val out = LinkedHashMap<String, VodSite>()
        try {
            for (url in lines) {
                ecs.submit(Callable {
                    try {
                        if (VodUrlHelper.isVodApiUrl(url)) {
                            // 直接填写的苹果 CMS 接口：直接成为影视源，不必先请求
                            listOf(vod.siteFromApiUrl(url, null))
                        } else {
                            val text = fetch(fastClient, url)
                            vod.parseSourceText(url, text)
                        }
                    } catch (_: Throwable) {
                        emptyList()
                    }
                })
            }
            // 只等 4.5 秒：直接接口和快的配置源瞬间返回，慢配置不再拖住整个影视面板
            val deadline = System.currentTimeMillis() + 4500
            for (i in lines.indices) {
                val remain = deadline - System.currentTimeMillis()
                if (remain <= 0) break
                val f = ecs.poll(remain, TimeUnit.MILLISECONDS) ?: break
                val list = runCatching { f.get() }.getOrDefault(emptyList())
                for (s in list) {
                    val normKey = s.api.trim().lowercase().substringBefore('?').trimEnd('/')
                    val exists = out.values.any { it.api.trim().lowercase().substringBefore('?').trimEnd('/') == normKey }
                    if (!exists && out.size < 80) out[s.api] = s
                }
            }
            return out.values.toList()
        } finally {
            pool.shutdownNow()
        }
    }

    // ==================== 影视首页缓存（进入影视秒开，后台再刷新） ====================

    private fun normApi(api: String): String =
        api.trim().lowercase().substringBefore('?').trimEnd('/')

    fun cachedVodHome(site: VodSite): VodHome? {
        val key = normApi(site.api)
        synchronized(vodHomeMem) {
            vodHomeMem[key]?.let { return it }
        }
        if (!vodHomeDiskLoaded) {
            vodHomeDiskLoaded = true
            runCatching {
                if (!vodHomeCacheFile.isFile) return@runCatching
                val root = JSONObject(vodHomeCacheFile.readText())
                val loaded = LinkedHashMap<String, VodHome>()
                val keys = root.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val o = root.optJSONObject(k) ?: continue
                    val classes = ArrayList<VodClass>()
                    o.optJSONArray("classes")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val c = arr.optJSONArray(i) ?: continue
                            val id = c.optString(0)
                            val name = c.optString(1)
                            if (id.isNotEmpty() && name.isNotEmpty()) classes.add(VodClass(id, name))
                        }
                    }
                    val items = ArrayList<VodItem>()
                    o.optJSONArray("items")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val c = arr.optJSONArray(i) ?: continue
                            val id = c.optString(0)
                            val name = c.optString(1)
                            if (id.isNotEmpty() && name.isNotEmpty()) {
                                items.add(VodItem(id, name, c.optString(2), c.optString(3), c.optString(4)))
                            }
                        }
                    }
                    if (items.isNotEmpty()) {
                        loaded[k] = VodHome(classes, items, o.optInt("page", 1), o.optInt("pageCount", 1).coerceAtLeast(1))
                    }
                }
                synchronized(vodHomeMem) {
                    for ((k, v) in loaded) if (!vodHomeMem.containsKey(k)) vodHomeMem[k] = v
                }
            }
        }
        synchronized(vodHomeMem) {
            return vodHomeMem[key]
        }
    }

    fun saveVodHomeCache(site: VodSite, home: VodHome) {
        val key = normApi(site.api)
        if (home.items.isEmpty()) return
        synchronized(vodHomeMem) {
            vodHomeMem.remove(key)
            vodHomeMem[key] = home
            while (vodHomeMem.size > 12) {
                val first = vodHomeMem.keys.firstOrNull() ?: break
                vodHomeMem.remove(first)
            }
            runCatching {
                val root = JSONObject()
                for ((k, h) in vodHomeMem) {
                    val o = JSONObject()
                    o.put("page", h.page)
                    o.put("pageCount", h.pageCount)
                    val carr = JSONArray()
                    for (c in h.classes) carr.put(JSONArray().put(c.typeId).put(c.typeName))
                    o.put("classes", carr)
                    val iarr = JSONArray()
                    for (it in h.items) {
                        iarr.put(JSONArray().put(it.id).put(it.name).put(it.pic).put(it.remarks).put(it.typeName))
                    }
                    o.put("items", iarr)
                    root.put(k, o)
                }
                vodHomeCacheFile.writeText(root.toString())
            }
        }
    }

    /** 缓存优先取首页；没有缓存才请求网络并写入缓存。阻塞方法，放到后台线程调用 */
    fun fetchAndCacheVodHome(site: VodSite): VodHome? {
        val cached = cachedVodHome(site)
        if (cached != null && cached.items.isNotEmpty()) return cached
        val home = runCatching { vod.fetchHome(site) }.getOrNull() ?: return null
        saveVodHomeCache(site, home)
        return home
    }

    /** 导入本地影视配置文件（TVBox / 影视仓 json）：解析出站点并并入缓存 */
    fun importVodConfigText(text: String): List<VodSite> {
        val trimmed = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (!trimmed.startsWith("{")) return emptyList()
        val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return emptyList()
        if (!obj.has("sites")) return emptyList()
        return vod.parseTvBoxConfig(obj)
    }

    /** 把解析出的影视站点写入缓存（用于本地文件导入后立即生效） */
    fun mergeVodSitesIntoCache(extra: List<VodSite>) {
        if (extra.isEmpty()) return
        val current = ArrayList<VodSite>()
        // 以现有缓存/网络站点为底，追加新的
        vodSitesMem?.let { current.addAll(it) }
        if (current.isEmpty()) {
            readVodSitesCache(vodSig())?.let { current.addAll(it) }
        }
        for (s in extra) {
            if (current.none { it.api == s.api } && current.size < 80) current.add(s)
        }
        vodSitesMem = current
        vodSitesMemSig = vodSig()
        saveVodSitesCache(vodSig(), current)
    }

    private fun saveVodSitesCache(sig: String, sites: List<VodSite>) {
        runCatching {
            val root = JSONObject()
            root.put("sig", sig)
            val arr = JSONArray()
            for (s in sites) {
                val o = JSONObject()
                o.put("key", s.key)
                o.put("name", s.name)
                o.put("type", s.type)
                o.put("api", s.api)
                arr.put(o)
            }
            root.put("sites", arr)
            vodSitesCacheFile.writeText(root.toString())
        }
    }

    private fun readVodSitesCache(sig: String): List<VodSite>? {
        return runCatching {
            if (!vodSitesCacheFile.isFile) return null
            val root = JSONObject(vodSitesCacheFile.readText())
            if (root.optString("sig") != sig) return null
            val arr = root.optJSONArray("sites") ?: return null
            val out = ArrayList<VodSite>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val api = o.optString("api")
                if (api.isEmpty()) continue
                out.add(
                    VodSite(
                        key = o.optString("key"),
                        name = o.optString("name"),
                        type = o.optInt("type", 1),
                        api = api
                    )
                )
            }
            out
        }.getOrNull()
    }

    // ==================== 网络 ====================

    private fun fetch(client: OkHttpClient, url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "*/*")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code()}")
            val body = response.body() ?: throw IllegalStateException("空响应")
            val bytes = body.bytes()
            if (bytes.size > 8 * 1024 * 1024) throw IllegalStateException("列表文件过大")
            return decode(bytes)
        }
    }

    private fun decode(bytes: ByteArray): String {
        var text = String(bytes, Charsets.UTF_8)
        if (text.contains('\uFFFD')) {
            text = runCatching { String(bytes, charset("GBK")) }.getOrDefault(text)
        }
        return text.removePrefix("\uFEFF")
    }

    private fun buildClient(connectSec: Long, readSec: Long): OkHttpClient {
        val builder = OkHttpClient.Builder()
            // 强制直连：不走系统/Wi-Fi 代理。盒子上的全局代理常常是以前别的网络留下的（比如 192.168.2.x），
            // 一旦代理失效，列表拉取和播放都会卡到超时；源地址本身都是公网直连，直连即可。
            .proxy(java.net.Proxy.NO_PROXY)
            .connectTimeout(connectSec, TimeUnit.SECONDS)
            .readTimeout(readSec, TimeUnit.SECONDS)
            .writeTimeout(readSec, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
        try {
            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            tmf.init(null as KeyStore?)
            val trustManager = tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            if (trustManager != null) {
                val sslContext = SSLContext.getInstance("TLS")
                sslContext.init(null, arrayOf(trustManager), SecureRandom())
                builder.sslSocketFactory(Tls12SocketFactory(sslContext.socketFactory), trustManager)
            }
        } catch (t: Throwable) {
            // 保持系统默认 TLS 配置
        }
        return builder.build()
    }

    /** Android 4.4 默认没开 TLS 1.2，这里在握手前把协议补全 */
    private class Tls12SocketFactory(private val delegate: SSLSocketFactory) : SSLSocketFactory() {

        private fun enable(socket: Socket): Socket {
            if (socket is SSLSocket) {
                try {
                    val supported = socket.supportedProtocols
                    val wanted = ArrayList<String>()
                    for (p in listOf("TLSv1.2", "TLSv1.1", "TLSv1")) {
                        if (supported.contains(p)) wanted.add(p)
                    }
                    if (wanted.isNotEmpty()) {
                        socket.enabledProtocols = wanted.toTypedArray()
                    }
                } catch (_: Throwable) {
                }
            }
            return socket
        }

        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites
        override fun createSocket(): Socket = enable(delegate.createSocket())
        override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket =
            enable(delegate.createSocket(s, host, port, autoClose))

        override fun createSocket(host: String, port: Int): Socket =
            enable(delegate.createSocket(host, port))

        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            enable(delegate.createSocket(host, port, localHost, localPort))

        override fun createSocket(host: InetAddress, port: Int): Socket =
            enable(delegate.createSocket(host, port))

        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            enable(delegate.createSocket(address, port, localAddress, localPort))
    }

    companion object {
        const val PREFS = "livetv_prefs"
        private const val KEY_CUSTOM_LIVE = "custom_live_sources"
        private const val KEY_CUSTOM_VOD = "custom_vod_sources"
        private const val KEY_LAST_CHANNEL = "last_channel"
        private const val KEY_RESIZE_MODE = "resize_mode"
        private const val KEY_LAST_VOD_SITE = "last_vod_site_api"
        const val UA =
            "Mozilla/5.0 (Linux; Android 4.4.2; TV Box) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/34.0 Mobile Safari/537.36"

        /** 默认直播源（2026-12-16 实测可用，影视仓 / TVBox 通用直播地址 TXT 或 M3U） */
        val DEFAULT_SOURCES: List<Pair<String, String>> = listOf(
            "https://fastly.jsdelivr.net/gh/Supprise0901/TVBox_live@main/live.txt" to "默认源 1（TVBox 综合源）",
            "https://gcore.jsdelivr.net/gh/Supprise0901/TVBox_live@main/live.txt" to "默认源 2（TVBox 综合源·镜像）",
            "https://live.zbds.top/tv/iptv4.txt" to "默认源 3（zbds 直播源·TXT）",
            "https://www.iyouhun.com/tv/zb" to "默认源 4（游魂直播源·TXT）",
            "https://peterhchina.github.io/iptv/IPTV-V4.m3u" to "默认源 5（zbds 镜像·M3U）",
            "https://live.zbds.top/tv/iptv4.m3u" to "默认源 6（zbds 直播源·M3U）"
        )

        /**
         * 内置 27 个影视源（2026-12-16 实测：接口可出分类/列表，配合影视仓配置作为备选）：
         *  - 前 17 个为苹果 CMS 接口直连（打开即有片，任一失效可一键“换源”或自动切换备用源）
         *  - 后 10 个为 TVBox / 影视仓 配置地址（内含多个影视接口，也便于以后自动更新）
         */
        val BUILTIN_VOD_SOURCES: List<String> = listOf(
            "https://api.apibdzy.com/api.php/provide/vod/",
            "https://api.juliang.live/api/provide/vod/",
            "https://360zy.com/api.php/provide/vod/",
            "https://api.guangsuapi.com/api.php/provide/vod/",
            "https://hhzyapi.com/api.php/provide/vod/",
            "https://ffzy.tv/api.php/provide/vod/",
            "https://jyzyapi.com/provide/vod",
            "https://www.huyaapi.com/api.php/provide/vod/",
            "https://taopianapi.com/cjapi/mc/vod/json.html",
            "https://api.zuidapi.com/api.php/provide/vod/",
            "https://api.wujinapi.com/api.php/provide/vod/",
            "http://154.219.117.232:9981/jacloudapi.php/provide/vod",
            "https://api.ffzyapi.com/api.php/provide/vod/",
            "https://api.wujinapi.me/api.php/provide/vod",
            "https://api.wujinapi.net/api.php/provide/vod/",
            "https://api.yyzy-tv.vip/inc/apijson.php",
            "https://xkykmovie.com/api/maccms",
            "https://fastly.jsdelivr.net/gh/qist/tvbox@master/jsm.json",
            "https://fastly.jsdelivr.net/gh/gaotianliuyun/gao@master/0825.json",
            "https://szyyds.cn/tv/x.json",
            "http://xhztv.top/4k.json",
            "https://dxawi.github.io/0/0.json",
            "https://fastly.jsdelivr.net/gh/gaotianliuyun/gao@master/0821.json",
            "https://raw.liucn.cc/box/m.json",
            "https://jihulab.com/mengzhu2/ysc/-/raw/main/YSC.json",
            "https://git.acwing.com/iduoduo/orange/-/raw/main/jsm.json",
            "https://clun.top/box.json"
        )
    }
}