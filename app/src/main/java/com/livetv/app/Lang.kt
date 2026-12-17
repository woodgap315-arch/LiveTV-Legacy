package com.livetv.app

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import java.util.WeakHashMap

/**
 * 轻量双语支持：界面文字默认随系统语言（英文系统显示英文），
 * 也可在「来源 / Sources」里手动切换 中文 / English。
 *
 * 实现方式：不逐个改 View 构造，而是在根视图布局完成后遍历所有 TextView / EditText，
 * 把匹配到的中文 UI 文案替换为英文（字典 + 正则规则），并保留原文便于切回中文。
 */
object Lang {

    @Volatile
    var english: Boolean = false

    private const val PREFS = "livetv_prefs"
    private const val KEY_LANG = "ui_lang"

    private val origText = WeakHashMap<TextView, CharSequence>()
    private val shownText = WeakHashMap<TextView, CharSequence>()
    private val origHint = WeakHashMap<EditText, CharSequence>()
    private val shownHint = WeakHashMap<EditText, CharSequence>()

    private val attachedRoots = WeakHashMap<View, Boolean>()

    fun init(ctx: Context) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_LANG, null)
        english = when (saved) {
            "en" -> true
            "zh" -> false
            else -> java.util.Locale.getDefault().language == "en"
        }
    }

    /** 切换界面语言并持久化；返回切换后是否为英文 */
    fun toggle(ctx: Context): Boolean {
        english = !english
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_LANG, if (english) "en" else "zh").apply()
        return english
    }

    fun isEnglish(): Boolean = english

    /** 挂到根视图（Activity 根布局或 Dialog 的 decorView）：每次布局后自动翻译 */
    fun attach(root: View) {
        if (attachedRoots.containsKey(root)) return
        attachedRoots[root] = true
        root.viewTreeObserver.addOnGlobalLayoutListener {
            refresh(root)
        }
        refresh(root)
    }

    /** 立即按当前语言刷新整棵视图树 */
    fun refresh(root: View) {
        if (english) translateTree(root) else restoreTree(root)
    }

    /** 供 toast 等非 View 场景直接翻译一条文本 */
    fun t(s: String): String {
        if (!english) return s
        return translate(s)
    }

    // ==================== 视图树遍历 ====================

    private fun translateTree(v: View) {
        if (v is TextView) {
            val cur = v.text
            if (v !is EditText && !cur.isNullOrEmpty()) {
                val last = shownText[v]
                if (last == null || cur.toString() != last.toString()) {
                    val orig = cur.toString()
                    origText[v] = orig
                    val en = translate(orig)
                    if (en != orig) {
                        shownText[v] = en
                        v.text = en
                    } else {
                        shownText[v] = orig
                    }
                }
            }
            if (v is EditText) {
                val hint = v.hint
                if (!hint.isNullOrEmpty()) {
                    val lastH = shownHint[v]
                    if (lastH == null || hint.toString() != lastH.toString()) {
                        val orig = hint.toString()
                        origHint[v] = orig
                        val en = translate(orig)
                        if (en != orig) {
                            shownHint[v] = en
                            v.hint = en
                        } else {
                            shownHint[v] = orig
                        }
                    }
                }
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) translateTree(v.getChildAt(i))
        }
    }

    private fun restoreTree(v: View) {
        if (v is TextView) {
            val o = origText[v]
            if (o != null && !o.isNullOrEmpty()) {
                if (v.text.toString() != o.toString()) v.text = o
            }
            shownText.remove(v)
            if (v is EditText) {
                val h = origHint[v]
                if (h != null && !h.isNullOrEmpty()) {
                    if (v.hint.toString() != h.toString()) v.hint = h
                }
                shownHint.remove(v)
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) restoreTree(v.getChildAt(i))
        }
    }

    // ==================== 翻译核心 ====================

    private fun hasCjk(s: String): Boolean {
        for (ch in s) if (ch.code in 0x4E00..0x9FFF) return true
        return false
    }

    fun translate(src: String): String {
        if (src.isEmpty() || !hasCjk(src)) return src
        EXACT[src]?.let { return it }
        var s = src
        for ((re, repl) in RULES) {
            if (re.containsMatchIn(s)) {
                s = re.replace(s, repl)
                EXACT[s]?.let { return it }
            }
        }
        if (s.contains(" · ")) {
            val parts = s.split(" · ")
            val mapped = parts.map { p ->
                val trimmed = p.trim()
                val lead = if (p.startsWith(" ")) " " else ""
                val tail = if (p.endsWith(" ")) " " else ""
                val en = EXACT[trimmed] ?: trimmed
                lead + en + tail
            }
            s = mapped.joinToString(" · ")
        }
        for ((re, repl) in INLINE) {
            if (re.containsMatchIn(s)) s = re.replace(s, repl)
        }
        return s
    }

    // 精确匹配（静态文案、按钮、提示、分类名）
    private val EXACT: Map<String, String> = mapOf(
        // 通用按钮 / 标签
        "影视" to "VOD", "直播" to "Live", "平台" to "Platforms", "语音" to "Voice",
        "播放" to "Play", "暂停" to "Pause", "暂停播放" to "Pause", "重试" to "Retry",
        "换源" to "Source", "换台" to "Channel", "换线路" to "Line", "切换线路" to "Switch line",
        "来源" to "Sources", "刷新" to "Refresh", "关闭" to "Close", "取消" to "Cancel",
        "搜索" to "Search", "搜" to "Search", "查找" to "Find", "执行" to "Run",
        "确定" to "OK", "继续" to "Continue", "继续播放" to "Resume", "恢复播放" to "Resume",
        "上一台" to "Prev", "下一台" to "Next", "上一页" to "Prev page", "下一页" to "Next page",
        "上页" to "Prev", "下页" to "Next", "上一版" to "Prev", "下一版" to "Next",
        "上一个频道" to "Previous channel", "下一个频道" to "Next channel",
        "上一频道" to "Previous channel", "下一频道" to "Next channel",
        "切换到上一台" to "Previous channel", "切换到下一台" to "Next channel",
        "上一集" to "Prev ep", "下一集" to "Next ep", "选集" to "Episodes",
        "频道列表" to "Channels", "列表" to "List", "返回列表" to "Back to list",
        "清除搜索" to "Clear search", "恢复默认源" to "Restore defaults",
        "从文件导入" to "Import file", "加载地址" to "Load URLs",
        "画面：适应" to "Aspect: Fit", "适应" to "Fit", "铺满" to "Fill", "裁剪" to "Zoom",
        "关闭网页" to "Close page", "快进" to "Forward", "中央" to "CCTV",
        "最快源" to "Fastest", "最新" to "Latest", "全部" to "All",
        "央视" to "CCTV", "卫视" to "Satellite", "电影" to "Movies", "点播" to "VOD",
        "电影片" to "Movies", "连续剧" to "TV Series", "综艺片" to "Variety", "动漫片" to "Anime",
        "动作片" to "Action", "喜剧片" to "Comedy", "爱情片" to "Romance", "科幻片" to "Sci-Fi",
        "恐怖片" to "Horror", "剧情片" to "Drama", "战争片" to "War", "国产剧" to "CN Drama",
        "纪录片" to "Documentary", "动画片" to "Animation", "悬疑片" to "Mystery", "犯罪片" to "Crime",
        "aa" to "aa",
        // 平台
        "哔哩哔哩" to "Bilibili", "哔哩哔哩（官方网页版）" to "Bilibili (official web)",
        "优酷" to "Youku", "优酷（官方网页版）" to "Youku (official web)",
        "b站" to "bilibili", "比利" to "bilibili", "哔哩" to "bilibili",
        "系统识别" to "System voice", "语音输入" to "Voice input", "请说出指令…" to "Say a command…",
        "请输入命令" to "Enter a command", "请输入片名" to "Enter a title",
        "输入片名，例如：庆余年" to "Enter a title, e.g. Qing Yu Nian",
        "已停止聆听" to "Stopped listening", "没有检测到说话声" to "No speech detected",
        "录音出错" to "Recording error", "没有麦克风权限" to "No microphone permission",
        "没有识别到内容" to "Nothing recognized", "识别被中断" to "Recognition interrupted",
        "识别服务忙，稍后再试" to "Recognition busy. Try again later.",
        "语音服务出错" to "Voice service error", "语音服务网络异常" to "Voice service network error",
        "没有听清，请再试一次" to "Didn't catch that. Try again.",
        "没有听清频道名，请再说一次" to "Didn't catch the channel name. Try again.",
        "没有听清片名，请再说一次，例如“搜索 庆余年”" to "Didn't catch the title. Try \"search Qing Yu Nian\".",
        "请先播放剧集" to "Play an episode first",
        "请先打开影视面板" to "Open the VOD panel first",
        "请先打开影视面板并加载影片" to "Open the VOD panel and load movies first",
        "当前剧集不可用，请先播放该片" to "Episode unavailable. Play a movie first.",
        "请检查时间或确认节目支持快进快退" to "Check the time or whether seeking is supported",
        "本机没有系统语音识别服务，请在下方输入框手动输入命令" to "No system speech service. Type a command below.",
        "麦克风权限被拒绝，可用下方输入框手动输入命令" to "Mic permission denied. Type a command below.",
        "按遥控器语音键输入，完成后按确定。也可选系统识别。" to "Use the remote voice key, then press OK. Or tap System voice.",
        "点“开始说话”后对着遥控器/麦克风说出指令" to "Tap Start, then speak into the remote / mic",
        "请用遥控器在输入框中语音输入，再点执行" to "Use remote voice in the box, then tap Run",
        "遥控器语音输入或打字，完成后点执行" to "Remote voice input or type, then tap Run",
        "正在听…（再按停止）" to "Listening… (tap to stop)",
        "通用指令：暂停、继续播放、快进30秒、下一集、中央一台、搜索片名" to "General: pause, resume, forward 30s, next episode, CCTV 1, search title",
        "影视：说“搜索 庆余年”“下一页”“上一页”“播放第一个”“打开第二个”" to "VOD: say \"search Qing Yu Nian\", \"next page\", \"prev page\", \"play the first\", \"open the second\"",
        "直播：说“CCTV1”“湖南卫视”“下一台”“上一台”“频道列表”“影视”" to "Live: say \"CCTV1\", \"Hunan TV\", \"next channel\", \"prev channel\", \"channels\", \"VOD\"",
        "平台：说“打开哔哩哔哩”“打开优酷”" to "Platforms: say \"open bilibili\", \"open youku\"",
        "目前支持：哔哩哔哩、优酷" to "Supported: Bilibili, Youku",
        "目前支持：哔哩哔哩、优酷（说“打开哔哩哔哩”试试）" to "Supported: Bilibili, Youku (try \"open bilibili\")",
        // 播放状态 / 错误
        "播放失败" to "Playback failed", "正在播放" to "Now playing", "未选择频道" to "No channel selected",
        "频道尚未加载" to "Channels not loaded yet", "没有可用的频道" to "No channels available",
        "没有其他可用线路" to "No other lines available",
        "该线路没有可播放的剧集" to "No playable episodes on this line",
        "已播放完最后一集" to "Finished the last episode",
        "视频加载超时，请重试或换线路" to "Video load timeout. Retry or switch line.",
        "线路加载超时，请换源或换台重试" to "Line load timeout. Switch source or channel.",
        "当前设备无法解码该视频流（老盒子建议换 H.264 线路）" to "Cannot decode this stream (try an H.264 line on old boxes)",
        "连接超时，直播源暂时无法访问" to "Connection timed out. Live source unavailable.",
        "网络连接失败，请检查网络或直播源地址" to "Network error. Check network or live source URL.",
        "直播源返回错误状态码，可能已失效" to "Live source returned an error status (may be expired)",
        "直播源格式不受支持或地址已失效" to "Unsupported live source format or expired URL",
        "直播源不存在（404）" to "Live source not found (404)",
        "请检查网络，或在“直播源设置”里填入自己的 M3U / TXT 直播列表地址。" to "Check network, or add your own M3U / TXT URL in Sources.",
        "正在并发加载直播源…" to "Loading live sources…",
        "正在读取本地文件…" to "Reading local file…",
        "正在加载影视源…" to "Loading VOD sources…",
        "无法读取该文件" to "Cannot read this file",
        "系统中没有可用的文件选择器" to "No file picker available",
        "文件中没有解析到频道" to "No channels parsed from file",
        "选择 M3U / TXT / TVBox 配置(json) 文件" to "Choose an M3U / TXT / TVBox (json) file",
        "系统网页组件不可用，请使用影视或直播" to "WebView unavailable. Use VOD or Live.",
        "已刷新频道列表" to "Channel list refreshed",
        "已恢复默认直播源与影视源" to "Default live and VOD sources restored",
        "上次影片暂时无法恢复" to "Could not restore the last movie",
        "加载失败，请换源或刷新" to "Load failed. Switch source or refresh.",
        "加载影片列表失败" to "Failed to load movie list",
        "搜索失败，可换源再试" to "Search failed. Try another source.",
        "这一页没有内容" to "No content on this page",
        "暂无简介，可直接播放或进入选集查看线路。" to "No synopsis. Play directly or open Episodes.",
        "没有可用的影视源，请检查来源" to "No VOD sources. Check Sources.",
        "外部存储不可用" to "Storage unavailable",
        // 面板标题 / 说明 / 设置
        "影视详情" to "VOD details", "内置平台入口（网页版，会员请登录官方账号）" to "Built-in platforms (web; sign in with your own account)",
        "直播源 / 影视源设置" to "Live / VOD source settings", "直播源设置" to "Live source settings",
        "请输入源地址（每行一个）" to "Enter source URLs (one per line)",
        "可一次粘贴多个地址（每行一个）：M3U/TXT 直播源、TVBox/影视仓 配置（.json，含电影源）、苹果 CMS 影视接口。加载后自动记住；留空并“恢复默认源”使用内置源。" to "Paste one URL per line: M3U/TXT live source, TVBox/影视仓 config (.json, with VOD sources), or Apple CMS VOD API. Remembered after loading; leave empty and tap Restore defaults to use built-ins.",
        "每行一个地址，例如：\nhttps://xxx/live.txt\nhttps://xxx/tvbox.json\nhttps://xxx/api.php/provide/vod/" to "One URL per line, e.g.\nhttps://xxx/live.txt\nhttps://xxx/tvbox.json\nhttps://xxx/api.php/provide/vod/",
        "界面语言：中文（点击切换 English）" to "Language: English (tap for 中文)",
        "界面语言：English（点击切换中文）" to "Language: English (tap for 中文)",
        "方向键选海报 · 确定看详情 · 上一页/下一页翻页 · 返回键关闭" to "D-pad: pick poster · OK: details · Prev/Next page · Back: close",
        // 影视源 / 缓存标签
        "备用" to "Backup", "本地文件" to "Local file", "上次缓存" to "Last cache",
        "内置备用频道" to "Built-in backup channels", "其他" to "Other",
        "默认源 1（TVBox 综合源）" to "Default 1 (TVBox Live)",
        "默认源 2（TVBox 综合源·镜像）" to "Default 2 (TVBox Live · mirror)",
        "默认源 3（zbds 直播源·TXT）" to "Default 3 (zbds · TXT)",
        "默认源 4（游魂直播源·TXT）" to "Default 4 (iyouhun · TXT)",
        "默认源 5（zbds 镜像·M3U）" to "Default 5 (peterhchina · M3U)",
        "默认源 6（zbds 直播源·M3U）" to "Default 6 (zbds · M3U)",
        "自定义源" to "Custom",
        "直播源暂时无法访问" to "Live source unavailable",
        "这是影视配置，不是直播源" to "This is a VOD config, not a live source",
        "未解析到频道" to "No channels parsed",
        "空响应" to "Empty response", "响应过大" to "Response too large",
        "列表文件过大" to "List file too large", "接口返回格式不正确" to "Invalid API format",
        "未命名影片" to "Untitled", "备用频道" to "Backup channels",
        "已完结" to "Completed", "全集" to "Complete", "正片" to "Main",
        // 常见分类（直播分组）
        "央视频道" to "CCTV", "卫视频道" to "Satellite", "地方频道" to "Local",
        "影音剧场" to "Movies & Drama", "IPV4线路" to "IPv4 Lines", "组播线路" to "Multicast",
        "河南地方" to "Henan Local", "港澳台" to "HK/Macau/Taiwan",
        // 语音方向名
        "请" to "Please", "请帮我" to "Please", "帮我" to "Help me", "我想看" to "I want to watch",
        "播放第一个" to "Play the first", "播放第一集" to "Play episode 1",
        "播放第1集" to "Play Ep 1", "打开点播" to "Open VOD", "打开电影" to "Open movies",
        "打开影视" to "Open VOD", "看电影" to "Watch movies", "换到" to "switch to",
        "第一个" to "first", "十" to "ten", "下" to "next", "分钟" to "min"
    )

    // 带动态内容的整句（正则替换）
    private val RULES: List<Pair<Regex, String>> = listOf(
        Regex("^换源 (\\d+)/(\\d+)$") to "Source $1/$2",
        Regex("^换源（(\\d+)/(\\d+)）$") to "Source ($1/$2)",
        Regex("^画面：(.+)$") to "Aspect: $1",
        Regex("^画面比例：(.+)$") to "Aspect: $1",
        Regex("^第 (\\d+)/(\\d+) 页$") to "Page $1/$2",
        Regex("^第 (\\d+)/(\\d+) 集$") to "Ep $1/$2",
        Regex("^第(\\d+)集$") to "Ep $1",
        Regex("^线路(\\d+)$") to "Line $1",
        Regex("^线路(\\d+)（") to "Line $1 (",
        Regex("^更新至第(\\d+)集$") to "Up to Ep $1",
        Regex("^更至第(\\d+)集$") to "Up to Ep $1",
        Regex("^更新至第(\\d+)期$") to "Up to Ep $1",
        Regex("^已更新第(\\d+)集$") to "Up to Ep $1",
        Regex("^更新到第?(\\d+)集$") to "Up to Ep $1",
        Regex("^更新至(\\d+)集$") to "Up to Ep $1",
        Regex("^全(\\d+)集$") to "$1 eps",
        Regex("^更新至(.+)$") to "Up to $1",
        Regex("^源：(.+)$") to "Source: $1",
        Regex("^正在切换到《(.+)》…$") to "Switching to \"$1\"…",
        Regex("^正在为《(.+)》挑选最快的源…$") to "Finding fastest source for \"$1\"…",
        Regex("^正在加载《(.+)》…$") to "Loading \"$1\"…",
        Regex("^《(.+)》暂时没有可播放的源$") to "No playable source for \"$1\"",
        Regex("^《(.+)》加载失败，可再换一个源$") to "Failed to load \"$1\". Try another source.",
        Regex("^已切换到线路 (\\d+)/(\\d+)$") to "Switched to line $1/$2",
        Regex("^切换至 (.+)$") to "Switching to $1",
        Regex("^已切换到 (.+)$") to "Switched to $1",
        Regex("^已自动切换至 (.+)$") to "Auto-switched to $1",
        Regex("^已恢复《(.+)》第(\\d+)集$") to "Resumed \"$1\" Ep $2",
        Regex("^(.+)（(\\d+)集）$") to "$1 ($2 eps)",
        Regex("^选集（(\\d+)集）$") to "Episodes ($1)",
        Regex("^影视 · 第(\\d+)/(\\d+)集 · (.+)$") to "VOD · Ep $1/$2 · $3",
        Regex("^影视 · (.+)$") to "VOD · $1",
        Regex("^已切换到「(.+)」方向$") to "Switched to $1 mode",
        Regex("^当前页没有第 (\\d+) 个影片$") to "No movie #$1 on this page",
        Regex("^没有找到频道：(.+)$") to "Channel not found: $1",
        Regex("^没有搜索到“(.+)”$") to "No results for \"$1\"",
        Regex("^搜索“(.+)”$") to "Search \"$1\"",
        Regex("^等待加载完成后搜索“(.+)”…$") to "Waiting to load, then searching \"$1\"…",
        Regex("^正在搜索“(.+)”…$") to "Searching \"$1\"…",
        Regex("^识别结果：(.+)$") to "Result: $1",
        Regex("^识别中：(.+)$") to "Recognizing: $1",
        Regex("^识别失败：(.+)，可用下方手动输入$") to "Recognition failed: $1. Type below.",
        Regex("^识别失败（(.+)）$") to "Recognition failed ($1)",
        Regex("^语音识别启动失败：(.+)，可用下方输入框$") to "Speech recognition failed: $1. Use the box below.",
        Regex("^网络源暂不可用，已使用(.+)$") to "Online sources unavailable, using $1",
        Regex("^已加载 (\\d+) 个频道（(.+)）$") to "Loaded $1 channels ($2)",
        Regex("^已导入 (\\d+) 个频道$") to "Imported $1 channels",
        Regex("^已导入 (\\d+) 个影视源，点“影视”查看$") to "Imported $1 VOD sources. Tap VOD.",
        Regex("^已导入内置 (\\d+) 个影视源，点“影视”即可查看$") to "Imported $1 built-in VOD sources. Tap VOD.",
        Regex("^一键导入(\\d+)个影视源$") to "Import $1 VOD sources",
        Regex("^已切换源，正在加载 (\\d+) 个地址$") to "Sources changed, loading $1 URLs",
        Regex("^频道加载失败：(.+)$") to "Channel load failed: $1",
        Regex("^刷新失败：(.+)$") to "Refresh failed: $1",
        Regex("^播放失败（错误码 (\\d+)）$") to "Playback failed (code $1)",
        Regex("^搜索影片（当前源：(.+)）$") to "Search movies (source: $1)",
        Regex("^切换影视源（共 (\\d+) 个，选中后原地刷新）$") to "Switch VOD source ($1 total, refreshes in place)",
        Regex("^正在并发加载直播源…$") to "Loading live sources…",
        Regex("^播放第(\\d+)集$") to "Play Ep $1",
        Regex("^当前：直播源 (\\d+) 个（(.*)） · 影视源 (\\d+) 个$") to "Live sources: $1 ($2) · VOD sources: $3",
        Regex("^共 (\\d+) 个频道 · (.+)$") to "$1 channels · $2",
        Regex("^当前：直播源 (\\d+) 个$") to "Live sources: $1",
        Regex("^(.+) · 正在加载第 (\\d+) 页…$") to "$1 · Loading page $2…",
        Regex("^(.+) · 第 (\\d+)/(\\d+) 页$") to "$1 · Page $2/$3",
        Regex("^(\\d+) 个源合并（(.+)）$") to "$1 sources merged ($2)",
        Regex("^自定义源（(.+)）$") to "Custom ($1)",
        Regex("^(\\d+)源 ?$") to "$1 sources "
    )

    // 复合句子里的嵌入式替换（如频道头、线路信息）
    private val INLINE: List<Pair<Regex, String>> = listOf(
        Regex("默认源 (\\d)（[^）]*）") to "Default $1",
        Regex("线路 (\\d+)/(\\d+)") to "Line $1/$2",
        Regex("第 (\\d+)/(\\d+) 页") to "Page $1/$2",
        Regex("第 (\\d+)/(\\d+) 集") to "Ep $1/$2",
        Regex("更新至第(\\d+)集") to "Up to Ep $1",
        Regex("(\\d+) 个源合并") to "$1 sources merged",
        Regex("影视源 (\\d+) 个") to "$1 VOD sources",
        Regex("直播源 (\\d+) 个") to "$1 live sources",
        Regex("线路 (\\d+)") to "Line $1",
        Regex("源：") to "Source: ",
        Regex("第(\\d+)集") to "Ep $1"
    )
}