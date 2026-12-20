# -*- coding: utf-8 -*-
"""
LiveTV-Legacy 影视点播 5 小时自动回测 / 调优脚本。
- 通过 adb 操作 Vodafone TV 上的 com.livetv.app
- 每一轮：重置应用 -> 进入影视面板 -> 依次点 10 个不同影片海报
  * 预览页：记录自动选最快源结果/耗时（fastSource winner ms）
  * 播放第 1 集：观察 120 秒，记录首帧、卡顿/换线/失败
  * 返回列表后点“换源”：测量原地切源耗时
- 轮间切换 TuningConfig 参数组合并重新构建安装，按实测评分选出最优组合
- 截止前重新构建最终 2.0.0 版、安装、归档并写报告
"""
import argparse
import datetime as dt
import html
import json
import os
import re
import shutil
import subprocess
import sys
import time
import zipfile

# 所有本机路径均可用环境变量覆盖，默认值只依赖本脚本所在仓库（不写死在个人电脑上）
PROJ = os.environ.get("LIVETV_PROJ") or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
MAIN_DIR = os.environ.get("LIVETV_OUT") or os.environ.get("LIVETV_PROJ") or os.path.abspath(os.path.join(PROJ, ".."))
OUT_DIR = os.path.join(MAIN_DIR, "tuning_run")
ADB = os.environ.get("ADB") or shutil.which("adb") or "adb"
SERIAL = os.environ.get("ANDROID_SERIAL", "192.168.1.4:5555")
GRADLE = os.environ.get("GRADLE_BIN") or "gradlew"
JAVA_HOME = os.environ.get("JAVA_HOME", "")
ANDROID_HOME = os.environ.get("ANDROID_HOME", "")
TUNING_KT = os.path.join(PROJ, r"app\src\main\java\com\livetv\app\TuningConfig.kt")
GRADLE_FILE = os.path.join(PROJ, r"app\build.gradle.kts")
APK = os.path.join(PROJ, r"app\build\outputs\apk\debug\app-debug.apk")
JSONL = os.path.join(OUT_DIR, "tuning_results.jsonl")
LOG_FILE = os.path.join(OUT_DIR, "tuner.log")
STATUS_FILE = os.path.join(OUT_DIR, "status.json")
DONE_FILE = os.path.join(OUT_DIR, "DONE.json")
BACKUP_APK = os.path.join(OUT_DIR, "last_good.apk")

# 影视海报 5 列 2 行（1920x1080 实测坐标，取海报中部避免点到标题）
POSTER_X = [243, 601, 959, 1317, 1676]
POSTER_Y = [360, 710]
WATCH_SECONDS = 120

VARIANTS = {
    "baseline": dict(buf_min=8000, buf_max=30000, buf_play=1500, buf_rebuf=2500,
                     watchdog=8000, deadline=9000, candidates=4, retries=8),
    "fast": dict(buf_min=6000, buf_max=25000, buf_play=1000, buf_rebuf=2000,
                 watchdog=6000, deadline=7000, candidates=3, retries=6),
    "balanced": dict(buf_min=9000, buf_max=35000, buf_play=1500, buf_rebuf=2500,
                     watchdog=8000, deadline=8000, candidates=5, retries=10),
    "stable": dict(buf_min=10000, buf_max=40000, buf_play=1500, buf_rebuf=3000,
                   watchdog=9000, deadline=8000, candidates=4, retries=8),
    "steady": dict(buf_min=12000, buf_max=45000, buf_play=2000, buf_rebuf=4000,
                   watchdog=10000, deadline=8000, candidates=4, retries=10),
    "bigbuf": dict(buf_min=15000, buf_max=60000, buf_play=2500, buf_rebuf=5000,
                   watchdog=12000, deadline=7000, candidates=3, retries=8),
}


def log(msg):
    line = f"[{dt.datetime.now().strftime('%Y-%m-%d %H:%M:%S')}] {msg}"
    print(line, flush=True)
    try:
        with open(LOG_FILE, "a", encoding="utf-8") as f:
            f.write(line + "\n")
    except Exception:
        pass


def adb(args, timeout=25):
    try:
        p = subprocess.run([ADB, "-s", SERIAL] + args, capture_output=True, timeout=timeout)
        return (p.stdout or b"").decode("utf-8", errors="replace") + (p.stderr or b"").decode("utf-8", errors="replace")
    except subprocess.TimeoutExpired:
        return ""
    except Exception as e:
        return f"ERR:{e}"


def shell(cmd, timeout=25):
    return adb(["shell", cmd], timeout=timeout)


NODE_RX = re.compile(r'<node\b[^>]*>')
ATTR_RX = re.compile(r'(\w[\w-]*)="([^"]*)"')


def dump_ui(retries=2):
    for _ in range(retries):
        out = shell("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml", timeout=18)
        if "<hierarchy" not in out:
            time.sleep(0.7)
            continue
        nodes = []
        for tag in NODE_RX.findall(out):
            attrs = dict(ATTR_RX.findall(tag))
            b = attrs.get("bounds", "")
            m = re.match(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", b)
            if not m:
                continue
            x1, y1, x2, y2 = map(int, m.groups())
            nodes.append({
                "text": html.unescape(attrs.get("text", "")),
                "cls": attrs.get("class", ""),
                "clickable": attrs.get("clickable", "false") == "true",
                "x1": x1, "y1": y1, "x2": x2, "y2": y2,
                "cx": (x1 + x2) // 2, "cy": (y1 + y2) // 2,
            })
        if nodes:
            return nodes
        time.sleep(0.7)
    return []


def find_node(nodes, pattern, min_y=-1, max_y=99999):
    rx = re.compile(pattern)
    for n in nodes:
        if n["x2"] <= n["x1"] or n["y2"] <= n["y1"]:
            continue
        if not (min_y <= n["cy"] <= max_y):
            continue
        if rx.search(n["text"].strip()):
            return n
    return None


def tap_node(n):
    shell(f"input tap {n['cx']} {n['cy']}")


def tap_xy(x, y):
    shell(f"input tap {x} {y}")


def clear_events():
    shell("run-as com.livetv.app rm -f files/tuning_events.log")


def get_logs():
    out = shell("run-as com.livetv.app cat files/tuning_events.log 2>/dev/null")
    return [l.strip() for l in out.splitlines() if l.startswith("t=")]


def _t_of(line):
    try:
        return int(line.split(" ", 1)[0][2:])
    except Exception:
        return 0


def parse_log_events(lines):
    ev = {"first_frame_ms": None, "watchdog_switches": 0, "line_switches": 0,
          "player_errors": 0, "fast_winner": None, "fast_ms": None, "fast_tried": None,
          "fast_tries": [], "show_title": None, "error_dialog": None,
          "exhausted": False, "buffering_ratio": 0.0, "play_events": 0}
    state_events = []
    for l in lines:
        ts = _t_of(l)
        m = re.search(r"firstFrameMs=(\d+)", l)
        if m and ev["first_frame_ms"] is None:
            ev["first_frame_ms"] = int(m.group(1))
        if "watchdog switch" in l:
            ev["watchdog_switches"] += 1
        if "retryMovieLine switch" in l:
            ev["line_switches"] += 1
        if "retryMovieLine exhausted" in l:
            ev["exhausted"] = True
        if "onPlayerError" in l:
            ev["player_errors"] += 1
        m = re.search(r"errorDialog msg=(.*?) vod=", l)
        if m:
            ev["error_dialog"] = m.group(1).strip()
        m = re.search(r"fastSource winner=(.*?) ms=(\d+) tried=(\d+)", l)
        if m:
            ev["fast_winner"] = m.group(1).strip()
            ev["fast_ms"] = int(m.group(2))
            ev["fast_tried"] = int(m.group(3))
        m = re.search(r"fastSource try (.+?) ok=(true|false) ms=(\d+)", l)
        if m:
            ev["fast_tries"].append({"site": m.group(1).strip(), "ok": m.group(2) == "true", "ms": int(m.group(3))})
        m = re.search(r"showPreviewPanel (.+?) lines=(\d+)", l)
        if m:
            ev["show_title"] = m.group(1).strip()
        if "playVodEpisode " in l:
            ev["play_events"] += 1
            state_events = []  # 只统计最近一次起播之后的状态
        m = re.search(r"state=(\d+) buffering=", l)
        if m:
            state_events.append((ts, int(m.group(1))))
    if state_events:
        last_line_t = max((_t_of(l) for l in lines), default=state_events[-1][0])
        span = max(1, last_line_t - state_events[0][0])
        buf = 0
        for i in range(len(state_events)):
            s_t, s = state_events[i]
            nxt = state_events[i + 1][0] if i + 1 < len(state_events) else last_line_t
            if s == 2:
                buf += max(0, nxt - s_t)
        ev["buffering_ratio"] = round(min(1.0, buf / span), 3)
    return ev


def ep_reset():
    shell("am force-stop com.livetv.app")
    shell("run-as com.livetv.app rm -f shared_prefs/movie_resume.xml shared_prefs/browse_resume.xml files/tuning_events.log")
    shell("logcat -c")
    shell("am start -n com.livetv.app/.MainActivity")
    time.sleep(4.5)


def find_panel_subtitle(nodes):
    for n in nodes:
        t = n["text"].strip()
        if ("第 " in t and "/" in t and " 页" in t) or "正在切换" in t or "正在加载" in t:
            return t
    return ""


def open_vod_panel(max_try=8):
    for _ in range(max_try):
        nodes = dump_ui(1)
        texts = [n["text"].strip() for n in nodes]
        sub = find_panel_subtitle(nodes)
        if sub and ("换源" in texts or "搜索" in texts):
            return True, nodes, sub
        if sub and ("换源" in "".join(texts)):
            return True, nodes, sub
        # 错误弹窗里的“影视”按钮在屏幕下半部
        dlg = find_node(nodes, r"^影视$", min_y=500)
        if dlg:
            tap_node(dlg)
            time.sleep(1.5)
            continue
        # 预览页/选集面板：按返回键退回影视列表
        if any("选集" in t for t in texts) or any(t.startswith("播放第") for t in texts):
            shell("input keyevent 4")
            time.sleep(1.2)
            continue
        # 直播/播放控制栏未显示：点屏幕中间唤出控制栏，随后立刻点右上“影视”按钮（不等 dump，避免控制栏自动隐藏）
        # 控制栏“影视”按钮坐标约 (1678, 71)
        tap_xy(960, 540)
        time.sleep(0.7)
        tap_xy(1678, 71)
        time.sleep(2.2)
    nodes = dump_ui(1)
    return False, nodes, find_panel_subtitle(nodes)


def wait_list_ready(timeout=14):
    end = time.time() + timeout
    sub = ""
    nodes = []
    while time.time() < end:
        nodes = dump_ui(1)
        sub = find_panel_subtitle(nodes)
        if sub and re.search(r"第 \d+/\d+ 页", sub) and "正在" not in sub:
            # 确认有海报列表
            if any(n["cls"].endswith("ImageView") for n in nodes):
                return True, sub, nodes
        time.sleep(0.7)
    return False, sub, nodes


def test_movie(slot, watch_seconds):
    """点第 slot 个海报 -> 等预览 -> 播放 2 分钟；结束时尽量回到影视面板。返回 dict。"""
    res = {
        "slot": slot, "preview_ok": False, "preview_wall_ms": None,
        "title": "", "meta_src": "", "winner": None, "winner_ms": None, "fast_tried": None,
        "fast_tries": [], "first_frame_ms": None, "success": False,
        "watched_s": 0, "error": "", "stalls": 0, "buffering_ratio": 0.0,
        "ts": dt.datetime.now().isoformat(timespec="seconds"),
    }
    ok, nodes, sub = open_vod_panel()
    if not ok:
        res["error"] = "无法进入影视面板"
        return res
    if not (re.search(r"第 \d+/\d+ 页", sub or "") and "正在" not in sub):
        ok_list, sub, nodes = wait_list_ready(25)
        if not ok_list:
            res["error"] = f"列表未就绪: {sub}"
            return res
    res["list_source"] = sub.split("·")[0].strip() if "·" in sub else sub
    clear_events()
    x = POSTER_X[slot % 5]
    y = POSTER_Y[slot // 5]
    t0 = time.monotonic()
    tap_xy(x, y)
    preview_end = time.time() + 30
    preview_node_play = None
    opened = False
    retapped = False
    while time.time() < preview_end:
        ev = parse_log_events(get_logs())
        if ev["show_title"] is not None:
            res["preview_ok"] = True
            res["preview_wall_ms"] = int((time.monotonic() - t0) * 1000)
            res["winner"] = ev["fast_winner"]
            res["winner_ms"] = ev["fast_ms"]
            res["fast_tried"] = ev["fast_tried"]
            res["title"] = ev["show_title"]
            opened = True
            break
        if not retapped and time.monotonic() - t0 > 9 and ev["show_title"] is None and "openVodDetail" not in "\n".join(get_logs()):
            retapped = True
            tap_xy(x, y)
        time.sleep(0.4)
    if not opened:
        res["error"] = "预览页未打开"
        open_vod_panel()
        return res
    # 等预览面板渲染；优先用 dump 拿按钮与元信息，dump 失败则用实测固定坐标（底部“播放第1集”按钮中心约 805,999）
    time.sleep(1.8)
    nodes = dump_ui(1)
    texts = [n["text"].strip() for n in nodes]
    for t in texts:
        if "源：" in t:
            res["meta_src"] = t
            break
    preview_node_play = find_node(nodes, r"^播放")
    if preview_node_play is not None:
        play_x, play_y = preview_node_play["cx"], preview_node_play["cy"]
        res["play_tap"] = "node"
    else:
        play_x, play_y = 805, 999
        res["play_tap"] = "coord"

    # ---- 播放观察（读取应用私有事件日志，不在播放期间做 uiautomator dump，避免干扰播放） ----
    clear_events()
    t_play = time.monotonic()
    tap_xy(play_x, play_y)
    # 确认确实触发了播放
    time.sleep(1.5)
    if "playVodEpisode " not in "\n".join(get_logs()):
        tap_xy(play_x, play_y)
        time.sleep(0.8)
    res["watched_s"] = 0
    next_sample = t_play + 1.0
    while time.monotonic() - t_play < watch_seconds:
        if time.monotonic() >= next_sample:
            ev = parse_log_events(get_logs())
            if ev["error_dialog"]:
                res["error"] = ev["error_dialog"]
                break
            next_sample = time.monotonic() + 2.0
        time.sleep(0.3)
    watched = int(time.monotonic() - t_play)
    res["watched_s"] = min(watched, watch_seconds)
    ev = parse_log_events(get_logs())
    res["first_frame_ms"] = ev["first_frame_ms"]
    res["stalls"] = ev["watchdog_switches"] + ev["player_errors"]
    res["line_switches"] = ev["line_switches"]
    res["buffering_ratio"] = ev["buffering_ratio"]
    if ev["error_dialog"]:
        res["error"] = ev["error_dialog"]
    res["success"] = (res["first_frame_ms"] is not None) and not res["error"]
    # 回到影视面板（若还在播放，先唤出控制栏点“影视”；若弹窗则点弹窗“影视”）
    open_vod_panel()
    return res


def test_swap():
    """在影视面板点一次“换源”按钮，测原地切源耗时。"""
    res = {"swap_ok": False, "swap_ms": None, "from_source": "", "to_source": "", "ts": dt.datetime.now().isoformat(timespec="seconds")}
    ok, nodes, sub = open_vod_panel()
    if not ok:
        res["error"] = "面板不可用"
        return res
    btn = find_node(nodes, r"^换源 \d+/\d+$")
    if not btn:
        btn = find_node(nodes, r"^换源$")
    if not btn:
        res["error"] = "未找到换源按钮"
        return res
    res["from_source"] = sub.split("·")[0].strip() if "·" in sub else sub
    clear_events()
    t0 = time.monotonic()
    tap_node(btn)
    end = time.time() + 45
    while time.time() < end:
        time.sleep(0.4)
        lines = get_logs()
        done = [l for l in lines if "vodSwapDone " in l]
        fail = [l for l in lines if "vodSwapFail " in l]
        if done:
            res["swap_ok"] = True
            res["swap_ms"] = int((time.monotonic() - t0) * 1000)
            m = re.search(r"site=(.*?) api=\S+ items=", done[-1])
            res["to_source"] = m.group(1).strip() if m else ""
            break
        if fail:
            res["swap_ms"] = int((time.monotonic() - t0) * 1000)
            res["error"] = "换源加载失败"
            break
    if not res["swap_ok"] and "error" not in res:
        res["swap_ms"] = int((time.monotonic() - t0) * 1000)
        res["error"] = "45秒内未完成换源"
    return res


def write_config(cfg, version_code=17, version_name="2.0.0"):
    kt = f'''package com.livetv.app

/**
 * 影视播放调优参数（由自动化回测脚本按实测数据调整，勿手工随意改动无关项）。
 * 修改本文件后需重新构建安装 APK。
 */
object TuningConfig {{
    /** ExoPlayer 最小缓冲 / 最大缓冲 / 起播缓冲 / 卡顿后再缓冲，单位毫秒 */
    const val VOD_BUF_MIN_MS = {cfg["buf_min"]}
    const val VOD_BUF_MAX_MS = {cfg["buf_max"]}
    const val VOD_BUF_PLAY_MS = {cfg["buf_play"]}
    const val VOD_BUF_REBUFFER_MS = {cfg["buf_rebuf"]}
    /** 点播转圈超过该时间自动切换下一条线路 */
    const val VOD_WATCHDOG_MS = {cfg["watchdog"]}
    /** 进入影片时并发测速选最快源的总等待上限 */
    const val FAST_SOURCE_DEADLINE_MS = {cfg["deadline"]}
    /** 进入影片时最多同时尝试的源数量（含当前源） */
    const val FAST_SOURCE_CANDIDATES = {cfg["candidates"]}
    /** 点播线路失败时最多尝试的备用线路数 */
    const val LINE_RETRY_MAX = {cfg["retries"]}
}}
'''
    with open(TUNING_KT, "w", encoding="utf-8") as f:
        f.write(kt)
    g = open(GRADLE_FILE, "r", encoding="utf-8").read()
    g = re.sub(r"versionCode\s*=\s*\d+", f"versionCode = {version_code}", g)
    g = re.sub(r'versionName\s*=\s*"[^"]+"', f'versionName = "{version_name}"', g)
    with open(GRADLE_FILE, "w", encoding="utf-8") as f:
        f.write(g)


def build_apk():
    env = os.environ.copy()
    env["JAVA_HOME"] = JAVA_HOME
    env["ANDROID_HOME"] = ANDROID_HOME
    try:
        p = subprocess.run([GRADLE, "-p", PROJ, "assembleDebug", "--console=plain"],
                           capture_output=True, timeout=180, env=env)
        out = (p.stdout or b"").decode("utf-8", errors="replace") + (p.stderr or b"").decode("utf-8", errors="replace")
        ok = p.returncode == 0 and os.path.exists(APK) and "BUILD SUCCESSFUL" in out
        if not ok:
            log("BUILD FAILED: " + out[-800:])
        return ok
    except Exception as e:
        log(f"BUILD ERR: {e}")
        return False


def install_apk():
    for attempt in range(3):
        out = adb(["connect", SERIAL], timeout=10)
        out = adb(["install", "-r", APK], timeout=90)
        if "Success" in out:
            return True
        log(f"INSTALL FAIL attempt {attempt+1}: {out[:300]}")
        time.sleep(3)
    return False


def apply_variant(name, cfg):
    log(f"apply variant {name}: {cfg}")
    backup_ok = False
    if os.path.exists(APK):
        shutil.copyfile(APK, BACKUP_APK)
        backup_ok = True
    write_config(cfg, 17, "2.0.0")
    if not build_apk():
        return False
    if not install_apk():
        if backup_ok:
            shutil.copyfile(BACKUP_APK, APK)
            adb(["install", "-r", APK], timeout=90)
        return False
    ver = shell("dumpsys package com.livetv.app | grep versionName")
    log("installed: " + ver.strip())
    return "2.0.0" in ver


def append_jsonl(obj):
    with open(JSONL, "a", encoding="utf-8") as f:
        f.write(json.dumps(obj, ensure_ascii=False) + "\n")


def run_round(variant, round_idx, deadline_ts):
    cfg = VARIANTS[variant]
    if not apply_variant(variant, cfg):
        return []
    ep_reset()
    results = []
    for slot in range(10):
        if time.time() > deadline_ts - 150:
            log("near deadline, stop round early")
            break
        log(f"[{variant} r{round_idx}] slot {slot} start")
        movie = test_movie(slot, WATCH_SECONDS)
        movie.update({"variant": variant, "round": round_idx, "kind": "movie"})
        append_jsonl(movie)
        results.append(movie)
        log(f"[{variant} r{round_idx}] slot {slot} -> {movie.get('title')} preview={movie.get('preview_wall_ms')}ms "
            f"winner={movie.get('winner')} winnerMs={movie.get('winner_ms')} ff={movie.get('first_frame_ms')} "
            f"success={movie.get('success')} watched={movie.get('watched_s')}s err={movie.get('error')} "
            f"stall={movie.get('stalls')} buf={movie.get('buffering_ratio')}")
        sw = test_swap()
        sw.update({"variant": variant, "round": round_idx, "kind": "swap", "title": movie.get("title")})
        append_jsonl(sw)
        log(f"[{variant} r{round_idx}] slot {slot} swap -> ok={sw.get('swap_ok')} ms={sw.get('swap_ms')} "
            f"{sw.get('from_source')} -> {sw.get('to_source')} err={sw.get('error', '')}")
        time.sleep(1)
        write_status(variant, round_idx, slot, "running", deadline_ts)
    return results


def score_records(records):
    movies = [r for r in records if r.get("kind") == "movie"]
    swaps = [r for r in records if r.get("kind") == "swap"]
    if not movies:
        return -1.0, {}
    ok = [m for m in movies if m.get("success")]
    rate = len(ok) / len(movies)
    ff = [m["first_frame_ms"] for m in movies if m.get("first_frame_ms")]
    avg_ff = sum(ff) / len(ff) if ff else 20000
    pv = [m["preview_wall_ms"] for m in movies if m.get("preview_wall_ms")]
    avg_pv = sum(pv) / len(pv) if pv else 15000
    bm = [m["buffering_ratio"] for m in movies if m.get("buffering_ratio") is not None]
    avg_buf = sum(bm) / len(bm) if bm else 1.0
    sw_ok = [s["swap_ms"] for s in swaps if s.get("swap_ok") and s.get("swap_ms")]
    avg_sw = sum(sw_ok) / len(sw_ok) if sw_ok else 15000
    success_score = rate * 600.0
    ff_score = max(0.0, 1.0 - min(avg_ff, 20000) / 20000.0) * 150.0
    pv_score = max(0.0, 1.0 - min(avg_pv, 15000) / 15000.0) * 100.0
    sw_score = max(0.0, 1.0 - min(avg_sw, 15000) / 15000.0) * 50.0
    buf_penalty = avg_buf * 100.0
    score = success_score + ff_score + pv_score + sw_score - buf_penalty
    stats = {
        "score": round(score, 1), "count": len(movies), "success_rate": round(rate, 3),
        "avg_first_frame_ms": round(avg_ff), "avg_preview_ms": round(avg_pv),
        "avg_buffering_ratio": round(avg_buf, 3),
        "avg_swap_ms": round(avg_sw) if sw_ok else None,
        "swap_success_rate": round(len([s for s in swaps if s.get("swap_ok")]) / len(swaps), 3) if swaps else None,
    }
    return score, stats


def load_all_records():
    recs = []
    if os.path.exists(JSONL):
        with open(JSONL, "r", encoding="utf-8") as f:
            for line in f:
                try:
                    recs.append(json.loads(line))
                except Exception:
                    pass
    return recs


def summarize_configs(records):
    out = {}
    for v in VARIANTS:
        rs = [r for r in records if r.get("variant") == v]
        if rs:
            _, stats = score_records(rs)
            out[v] = stats
    return out


def write_status(variant, rnd, slot, state, deadline_ts):
    try:
        with open(STATUS_FILE, "w", encoding="utf-8") as f:
            json.dump({
                "state": state, "variant": variant, "round": rnd, "slot": slot,
                "updated": dt.datetime.now().isoformat(timespec="seconds"),
                "deadline": dt.datetime.fromtimestamp(deadline_ts).isoformat(timespec="seconds"),
            }, f, ensure_ascii=False, indent=2)
    except Exception:
        pass


def finalize(best_variant, records, deadline_ts):
    log(f"FINALIZE best={best_variant}")
    cfg = VARIANTS[best_variant]
    write_config(cfg, 18, "2.0.0")
    if not build_apk():
        log("FINAL BUILD FAILED, falling back to backup apk")
        if os.path.exists(BACKUP_APK):
            shutil.copyfile(BACKUP_APK, APK)
    install_apk()
    time.sleep(1)
    ver = shell("dumpsys package com.livetv.app | grep versionName").strip()
    ep_reset()
    pid = shell("pidof com.livetv.app").strip()
    log(f"final installed {ver}, pid={pid}")
    # 归档
    out_apk = os.path.join(MAIN_DIR, "电视直播_安卓4.4旧版_v2.0.0.apk")
    shutil.copyfile(APK, out_apk)
    out_zip = os.path.join(MAIN_DIR, "LiveTV-Legacy-源码_v2.0.0.zip")
    if os.path.exists(out_zip):
        os.remove(out_zip)
    with zipfile.ZipFile(out_zip, "w", zipfile.ZIP_DEFLATED) as z:
        for root, dirs, files in os.walk(PROJ):
            if any(part in (".gradle", "build", ".idea") for part in root.split(os.sep)):
                continue
            for fn in files:
                p = os.path.join(root, fn)
                rel = os.path.relpath(p, PROJ)
                if rel.endswith((".apk", ".iml")) or rel.startswith("tools" + os.sep):
                    continue
                z.write(p, rel)
    # 报告
    summary = summarize_configs(records)
    ranked = sorted(summary.items(), key=lambda kv: kv[1]["score"], reverse=True)
    report = []
    report.append("# LiveTV 2.0.0 五小时自动回测与调优报告\n")
    report.append(f"- 完成时间：{dt.datetime.now().strftime('%Y-%m-%d %H:%M:%S')}\n")
    report.append(f"- 最终采用参数组：**{best_variant}** -> {cfg}\n")
    report.append("- 测试方法：每轮重置应用，影视面板依次打开 10 个不同影片预览（自动选最快源）并播放 2 分钟，结束后点“换源”测原地切源耗时。\n")
    report.append("\n## 参数组评分对比\n")
    report.append("| 参数组 | 综合分 | 样本数 | 播放成功率 | 平均首帧(ms) | 平均预览耗时(ms) | 平均缓冲占比 | 平均换源耗时(ms) | 换源成功率 |\n")
    report.append("|---|---|---|---|---|---|---|---|---|\n")
    for name, st in ranked:
        report.append(f"| {name} | {st['score']} | {st['count']} | {st['success_rate']} | {st['avg_first_frame_ms']} | "
                      f"{st['avg_preview_ms']} | {st['avg_buffering_ratio']} | {st['avg_swap_ms']} | {st['swap_success_rate']} |\n")
    movies = [r for r in records if r.get("kind") == "movie"]
    swaps = [r for r in records if r.get("kind") == "swap"]
    report.append("\n## 总体结果\n")
    report.append(f"- 测试影片次数：{len(movies)}；播放成功：{len([m for m in movies if m.get('success')])}；"
                  f"换源测试次数：{len(swaps)}；换源成功：{len([s for s in swaps if s.get('swap_ok')])}\n")
    report.append("\n## 最终版本\n")
    report.append("- 版本号：v2.0.0（versionCode 18），安装包：电视直播_安卓4.4旧版_v2.0.0.apk；源码包：LiveTV-Legacy-源码_v2.0.0.zip\n")
    report.append("- 参数固化在 app/src/main/java/com/livetv/app/TuningConfig.kt，后续可继续按实测调整。\n")
    report.append("\n## 版本规划\n")
    report.append("- v2.0.0：完成 5 小时自动回测与参数调优，固化最优缓冲/超时/多源测速参数。\n")
    report.append("- v2.1.0（规划）：点播线路健康度记忆（按源记录失败次数，自动降权差源）；同一影片多源多线路备选。\n")
    report.append("- v2.2.0（规划）：海报预加载缓存、搜索键盘与语音指令增强、播放器硬解兼容性开关。\n")
    rep_path = os.path.join(MAIN_DIR, "LiveTV_2.0.0_调优报告.md")
    with open(rep_path, "w", encoding="utf-8") as f:
        f.write("".join(report))
    # 更新 README 版本
    readme = os.path.join(PROJ, "README.md")
    if os.path.exists(readme):
        try:
            content = open(readme, "r", encoding="utf-8").read()
            content = content.replace("1.9.0", "2.0.0")
            if "TuningConfig" not in content:
                content += "\n\n## v2.0.0\n- 新增 TuningConfig 调优参数并完成 5 小时自动回测，固化最优缓冲/超时/测速参数。\n"
            open(readme, "w", encoding="utf-8").write(content)
        except Exception:
            pass
    with open(DONE_FILE, "w", encoding="utf-8") as f:
        json.dump({
            "done_at": dt.datetime.now().isoformat(timespec="seconds"),
            "best_variant": best_variant, "best_config": cfg,
            "summary": summary, "apk": out_apk, "zip": out_zip, "report": rep_path,
            "installed": ver,
        }, f, ensure_ascii=False, indent=2, default=str)
    log("DONE. report=" + rep_path)


def main():
    os.makedirs(OUT_DIR, exist_ok=True)
    ap = argparse.ArgumentParser()
    ap.add_argument("--deadline", default="", help="YYYY-MM-DD HH:MM:SS")
    ap.add_argument("--smoke", action="store_true")
    ap.add_argument("--variant", default="baseline")
    args = ap.parse_args()
    if os.path.exists(DONE_FILE):
        os.remove(DONE_FILE)
    if args.smoke:
        log("SMOKE start variant=" + args.variant)
        if not apply_variant(args.variant, VARIANTS[args.variant]):
            log("SMOKE apply failed"); sys.exit(1)
        ep_reset()
        ok, nodes, sub = open_vod_panel()
        log(f"panel ok={ok} sub={sub}")
        m = test_movie(0, 20)
        log("SMOKE movie: " + json.dumps(m, ensure_ascii=False))
        s = test_swap()
        log("SMOKE swap: " + json.dumps(s, ensure_ascii=False))
        return
    if args.deadline:
        deadline = dt.datetime.strptime(args.deadline.replace("T", " "), "%Y-%m-%d %H:%M:%S").timestamp()
    else:
        deadline = time.time() + 5 * 3600
    log(f"START 5h tuning, deadline={dt.datetime.fromtimestamp(deadline)}")
    # 清空旧的本次结果文件
    if os.path.exists(JSONL):
        os.remove(JSONL)
    plan = ["baseline", "fast", "balanced", "stable", "steady"]
    round_idx = 0
    # Phase 1: 每个参数组各测一轮
    for v in plan:
        if time.time() > deadline - 15 * 60:
            break
        round_idx += 1
        run_round(v, round_idx, deadline)
    # Phase 2: 前两名各复测一轮
    records = load_all_records()
    summary = summarize_configs(records)
    ranked = sorted(summary.items(), key=lambda kv: kv[1]["score"], reverse=True)
    top_names = [k for k, _ in ranked[:2]]
    log("Phase1 ranking: " + json.dumps(summary, ensure_ascii=False))
    for v in top_names:
        if time.time() > deadline - 15 * 60:
            break
        round_idx += 1
        run_round(v, round_idx, deadline)
        records = load_all_records()
        summary = summarize_configs(records)
        ranked = sorted(summary.items(), key=lambda kv: kv[1]["score"], reverse=True)
        top_names = [k for k, _ in ranked[:2]]
    # Phase 3: 用最优组持续复测直到截止前 15 分钟
    while time.time() < deadline - 15 * 60:
        records = load_all_records()
        summary = summarize_configs(records)
        ranked = sorted(summary.items(), key=lambda kv: kv[1]["score"], reverse=True)
        if not ranked:
            break
        best = ranked[0][0]
        round_idx += 1
        run_round(best, round_idx, deadline)
    records = load_all_records()
    summary = summarize_configs(records)
    best = sorted(summary.items(), key=lambda kv: kv[1]["score"], reverse=True)[0][0] if summary else "baseline"
    finalize(best, records, deadline)


if __name__ == "__main__":
    main()