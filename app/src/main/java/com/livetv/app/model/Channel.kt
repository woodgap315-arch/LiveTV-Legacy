package com.livetv.app.model

/**
 * 一个频道。同名频道的多条线路会合并到 urls 中，播放时可以“换源”。
 */
data class Channel(
    val id: String,
    val name: String,
    val group: String,
    val logo: String?,
    val urls: List<String>
)