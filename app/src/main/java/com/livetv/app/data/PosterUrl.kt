package com.livetv.app.data

import okhttp3.HttpUrl

internal fun posterUrl(raw: String, base: String?): String {
    val value = raw.trim()
    if (value.isEmpty() || value.equals("null", true)) return ""
    val parent = base?.let { HttpUrl.parse(it) }
    val absolute = parent?.resolve(value) ?: HttpUrl.parse(if (value.startsWith("//")) "https:$value" else value)
    return absolute?.toString().orEmpty()
}
