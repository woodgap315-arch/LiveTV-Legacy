package com.livetv.app.data

import android.net.Uri
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.upstream.DataSource
import com.google.android.exoplayer2.upstream.DataSpec
import com.google.android.exoplayer2.upstream.TransferListener
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.IOException
import java.io.InputStream

/**
 * ExoPlayer 2.19 自带的 extension-okhttp 要求 API 21，
 * 这里直接用 OkHttp 3.12 写一个 DataSource，兼容 Android 4.4，同时复用带 TLS 1.2 的 client。
 */
class OkHttpDataSourceFactory(
    private val client: OkHttpClient,
    private val userAgent: String
) : DataSource.Factory {
    override fun createDataSource(): DataSource = OkHttpDataSource(client, userAgent)
}

private class OkHttpDataSource(
    private val client: OkHttpClient,
    private val userAgent: String
) : DataSource {

    private var response: Response? = null
    private var body: ResponseBody? = null
    private var input: InputStream? = null
    private var uri: Uri? = null
    private var headers: Map<String, List<String>> = emptyMap()

    override fun open(dataSpec: DataSpec): Long {
        closeQuietly()
        uri = dataSpec.uri
        val builder = Request.Builder()
            .url(dataSpec.uri.toString())
            .header("User-Agent", userAgent)
            .header("Accept", "*/*")

        for ((key, value) in dataSpec.httpRequestHeaders) {
            builder.header(key, value)
        }
        val length = dataSpec.length
        val unset = C.LENGTH_UNSET.toLong()
        if (dataSpec.position != 0L || length != unset) {
            val start = if (dataSpec.position > 0) dataSpec.position.toString() else "0"
            val end = if (length == unset) "" else (dataSpec.position + length - 1).toString()
            builder.header("Range", "bytes=$start-$end")
        }

        val resp = client.newCall(builder.build()).execute()
        response = resp
        if (!resp.isSuccessful) {
            throw IOException("HTTP ${resp.code()}")
        }
        body = resp.body()
        headers = resp.headers().toMultimap()
        input = body?.byteStream()

        // 服务器忽略 Range（返回 200）时，手动跳过开头的字节
        var skip = dataSpec.position
        if (skip > 0 && resp.code() == 200) {
            val stream = input
            if (stream != null) {
                while (skip > 0) {
                    val skipped = stream.skip(skip)
                    if (skipped <= 0) {
                        if (stream.read() == -1) break
                        skip -= 1
                    } else {
                        skip -= skipped
                    }
                }
            }
        }
        val contentLength = body?.contentLength() ?: -1L
        return if (length != unset) length else contentLength
    }

    override fun read(buffer: ByteArray, offset: Int, readLength: Int): Int {
        if (readLength == 0) return 0
        val stream = input ?: return C.RESULT_END_OF_INPUT
        return stream.read(buffer, offset, readLength)
    }

    override fun getUri(): Uri? = uri

    override fun addTransferListener(transferListener: TransferListener) {
        // 不需要传输统计回调
    }

    override fun getResponseHeaders(): Map<String, List<String>> = headers

    override fun close() {
        closeQuietly()
    }

    private fun closeQuietly() {
        try {
            input?.close()
        } catch (_: Throwable) {
        }
        try {
            body?.close()
        } catch (_: Throwable) {
        }
        try {
            response?.close()
        } catch (_: Throwable) {
        }
        input = null
        body = null
        response = null
    }
}