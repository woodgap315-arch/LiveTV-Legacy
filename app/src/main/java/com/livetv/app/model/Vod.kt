package com.livetv.app.model

/**
 * 影视（点播）相关模型，对应 TVBox / 影视仓 配置里的 sites（影视源）。
 */
data class VodSite(
    val key: String,
    val name: String,
    /** 0 = XML 接口，1 = JSON 接口（type=3 的爬虫/JAR 源不支持，已在解析时过滤） */
    val type: Int,
    val api: String
)

data class VodClass(
    val typeId: String,
    val typeName: String
)

data class VodItem(
    val id: String,
    val name: String,
    val pic: String,
    val remarks: String,
    val typeName: String
)

data class VodEpisode(
    val name: String,
    val url: String
)

data class VodLine(
    val name: String,
    val episodes: List<VodEpisode>
)

data class VodDetail(
    val id: String,
    val name: String,
    val lines: List<VodLine>,
    val pic: String = "",
    val typeName: String = "",
    val remarks: String = "",
    val area: String = "",
    val year: String = "",
    val content: String = ""
)

/** 一次列表请求的结果：首页会同时带回分类列表 */
data class VodHome(
    val classes: List<VodClass>,
    val items: List<VodItem>,
    val page: Int,
    val pageCount: Int
)