package com.livetv.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.Executors

/**
 * 影视海报异步加载器（旧版盒子用）：
 *  - 3 线程并发下载，内存 LruCache + 磁盘缓存（files/poster_cache）
 *  - 按目标尺寸做 inSampleSize 缩略，避免大图撑爆老盒子内存
 *  - 回调到主线程，并用 tag 校验防止列表复用串图
 */
class PosterLoader(context: Context, private val client: OkHttpClient) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newFixedThreadPool(3)
    private val pending = mutableMapOf<String, MutableList<java.lang.ref.WeakReference<ImageView>>>()
    private val images = client.newBuilder().callTimeout(7, java.util.concurrent.TimeUnit.SECONDS).build()
    fun close() {
        pending.clear()
        executor.shutdownNow()
        mem.evictAll()
    }
    private val diskDir = File(appContext.filesDir, "poster_cache")
    private val mem = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val placeholder: ColorDrawable = ColorDrawable(Color.parseColor("#1E1E26"))

    fun load(url: String, imageView: ImageView, maxWidth: Int, maxHeight: Int, base: String? = null) {
        val clean = posterUrl(url, base)
        val key = "$clean@$maxWidth:$maxHeight"
        imageView.tag = clean
        imageView.setImageDrawable(placeholder)
        if (clean.isEmpty()) return
        val memHit = mem.get(key)
        if (memHit != null) {
            imageView.setImageBitmap(memHit)
            return
        }
        val ref = java.lang.ref.WeakReference(imageView)
        pending[key]?.let { it.add(ref); return }
        pending[key] = mutableListOf(ref)
        executor.execute {
            var bmp: Bitmap? = null
            try {
                val diskFile = File(diskDir, diskName(clean))
                if (diskFile.isFile && diskFile.length() > 0) {
                    bmp = decodeScaled(diskFile.readBytes(), maxWidth, maxHeight)
                }
                if (bmp == null) {
                    val req = Request.Builder()
                        .url(clean)
                        .header("User-Agent", PlaylistRepository.UA)
                        .header("Accept", "image/*,*/*;q=0.8")
                        
                        .build()
                    images.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use
                        val body = resp.body() ?: return@use
                        val limit = 4L * 1024 * 1024
                        if (body.contentLength() > limit || body.source().request(limit + 1)) return@use
                        val bytes = body.bytes()
                        if (bytes.isEmpty() || bytes.size > 4 * 1024 * 1024) return@use
                        bmp = decodeScaled(bytes, maxWidth, maxHeight)
                        if (bmp != null) {
                            runCatching {
                                if (!diskDir.exists()) diskDir.mkdirs()
                                if (diskDir.list()?.size ?: 0 > 160) {
                                    diskDir.listFiles()?.sortedBy { it.lastModified() }?.take(40)
                                        ?.forEach { it.delete() }
                                }
                                diskFile.writeBytes(bytes)
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
            }
            val result = bmp
            mainHandler.post {
                val targets = pending.remove(key) ?: return@post
                if (result != null) {
                    mem.put(key, result)
                    targets.forEach { target ->
                        target.get()?.takeIf { it.tag == clean }?.setImageBitmap(result)
                    }
                }
            }
        }
    }

    private fun diskName(url: String): String = Integer.toHexString(url.hashCode()) + "_" + url.length + ".img"

    private fun decodeScaled(bytes: ByteArray, maxW: Int, maxH: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > maxW * 2 || bounds.outHeight / sample > maxH * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Throwable) {
            null
        }
    }
}