package com.livetv.app

/**
 * 影视播放调优参数（由自动化回测脚本按实测数据调整，勿手工随意改动无关项）。
 * 修改本文件后需重新构建安装 APK。
 */
object TuningConfig {
    /** ExoPlayer 最小缓冲 / 最大缓冲 / 起播缓冲 / 卡顿后再缓冲，单位毫秒 */
    const val VOD_BUF_MIN_MS = 6000
    const val VOD_BUF_MAX_MS = 25000
    const val VOD_BUF_PLAY_MS = 1000
    const val VOD_BUF_REBUFFER_MS = 2000
    /** 点播转圈超过该时间自动切换下一条线路 */
    const val VOD_WATCHDOG_MS = 6000
    /** 进入影片时并发测速选最快源的总等待上限 */
    const val FAST_SOURCE_DEADLINE_MS = 7000
    /** 进入影片时最多同时尝试的源数量（含当前源） */
    const val FAST_SOURCE_CANDIDATES = 3
    /** 点播线路失败时最多尝试的备用线路数 */
    const val LINE_RETRY_MAX = 6
}
