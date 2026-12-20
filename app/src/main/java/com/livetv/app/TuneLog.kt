package com.livetv.app

import android.content.Context
import android.os.SystemClock
import java.io.File

/**
 * 轻量事件日志：写入应用私有目录 files/tuning_events.log，供自动化回测脚本读取。
 * 单行体积很小，避免 logcat 被 uiautomator 等系统日志刷屏冲掉。
 */
object TuneLog {
    @Volatile
    private var file: File? = null

    fun init(context: Context) {
        try {
            file = File(context.filesDir, "tuning_events.log")
        } catch (_: Throwable) {
            file = null
        }
    }

    @Synchronized
    fun log(msg: String) {
        val f = file ?: return
        try {
            f.appendText("t=${SystemClock.elapsedRealtime()} $msg\n")
        } catch (_: Throwable) {
        }
    }
}