#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
TACZ Dynamic Reticle — 命中反馈素材生成器（原创素材，可复现）

这个脚本是 MOD 里 textures/gui/bf6/*.png 与 sounds/bf6/*.ogg 的唯一来源。
所有图形都由几何距离场程序化绘制，所有音效都由正弦分音 + 滤波噪声合成，
不包含任何外部素材文件。改风格请改下面的参数表，然后重跑：

    python tools/generate_assets.py

依赖：numpy / Pillow / ffmpeg（音效转 Ogg Vorbis，Minecraft 只认 ogg）

设计说明
--------
每张命中贴图都是 128x128 画布，内容是一段 45° 斜杠（或双斜杠），
渲染层靠 4 象限 UV 镜像把斜杠拼成一个 X。
画布里有大量留白，渲染层按各贴图的**内容包围盒**裁 UV（见 Bf6HitMarkers.PIECE_*），
所以本脚本画完后会把内容 bbox 精确归一化到 TARGET_BBOX 指定的尺寸与位置，
保证换素材不会改变 X 的比例。
"""

import os
import subprocess
import sys
import wave

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(os.path.dirname(HERE), "src", "main", "resources",
                   "assets", "tacz_dynamic_reticle")
TEX_DIR = os.path.join(RES, "textures", "gui", "bf6")
SND_DIR = os.path.join(RES, "sounds", "bf6")

CANVAS = 128
SUPERSAMPLE = 8

WHITE = (255, 255, 255)
RED = (255, 94, 78)


# --------------------------------------------------------------------------
# 贴图
# --------------------------------------------------------------------------

def _seg_dist(u, v, u0, v0, u1, v1):
    """点 (u,v) 到线段 (u0,v0)-(u1,v1) 的距离（向量化）。"""
    du, dv = u1 - u0, v1 - v0
    denom = du * du + dv * dv
    if denom == 0.0:
        return np.hypot(u - u0, v - v0)
    t = np.clip(((u - u0) * du + (v - v0) * dv) / denom, 0.0, 1.0)
    return np.hypot(u - (u0 + t * du), v - (v0 + t * dv))


def render_shape(strokes, half_thick, soft, color):
    """在 CANVAS 的 45° 旋转坐标系里画若干条平行斜杠。

    strokes: [(perp_offset, length), ...] — perp_offset 为垂直方向的平移量，
             length 为斜杠沿 45° 方向的长度。
    返回 RGBA 的 float 数组（0..255）。
    """
    n = CANVAS * SUPERSAMPLE
    # 像素中心，换算到 128 画布坐标
    xs = (np.arange(n) + 0.5) / SUPERSAMPLE
    X, Y = np.meshgrid(xs, xs)

    r2 = np.sqrt(2.0)
    # 旋转坐标：u 垂直于斜杠（x-y 方向），v 沿斜杠（x+y 方向）
    u = (X - Y) / r2
    v = (X + Y) / r2 - (CANVAS / r2)

    dist = None
    for perp, length in strokes:
        d = _seg_dist(u, v, perp, -length / 2.0, perp, length / 2.0)
        dist = d if dist is None else np.minimum(dist, d)

    # 抗锯齿边缘：d <= half_thick 为实心，向外 soft 像素线性淡出
    alpha = np.clip((half_thick - dist) / soft + 0.5, 0.0, 1.0)

    rgba = np.zeros((n, n, 4), dtype=np.float64)
    rgba[..., 0] = color[0]
    rgba[..., 1] = color[1]
    rgba[..., 2] = color[2]
    rgba[..., 3] = alpha * 255.0
    return rgba


def fit_to_bbox(rgba, target_bbox):
    """把内容 bbox 精确缩放/平移到 target_bbox，再落到 128x128 画布。"""
    alpha = rgba[..., 3]
    ys, xs = np.where(alpha >= 8)
    if len(xs) == 0:
        raise RuntimeError("形状为空，检查参数")
    x0, x1 = xs.min(), xs.max() + 1
    y0, y1 = ys.min(), ys.max() + 1

    img = Image.fromarray(np.clip(rgba[y0:y1, x0:x1], 0, 255).astype(np.uint8), "RGBA")

    tx, ty, tw, th = target_bbox
    img = img.resize((tw, th), Image.LANCZOS)

    canvas = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    canvas.paste(img, (tx, ty))

    out = np.array(canvas, dtype=np.float64)
    # 重采样会带出极淡的边缘，压掉，保证 bbox 与 target 一致
    out[out[..., 3] < 3, 3] = 0.0
    return out


def save_png(rgba, name, premultiplied=False):
    out = rgba.copy()
    if premultiplied:
        # 滤色(screen)混合需要预乘 alpha 的 RGB：
        # src = tex.rgb * vertexColor，顶点写 (a,a,a,a)，等价于把 tex.a 乘进 RGB
        a = out[..., 3:4] / 255.0
        out[..., 0:3] *= a
    out = np.clip(np.rint(out), 0, 255).astype(np.uint8)
    path = os.path.join(TEX_DIR, name)
    Image.fromarray(out, "RGBA").save(path, optimize=True)
    bbox = Image.open(path).split()[3].getbbox()
    print("  %-22s bbox=%s" % (name, bbox))


def build_textures():
    os.makedirs(TEX_DIR, exist_ok=True)
    print("贴图 ->", TEX_DIR)

    # 参数按 128 画布的手感调，最终尺寸由 fit_to_bbox 归一化
    BASIC = dict(strokes=[(0.0, 78.5)], half_thick=6.72, soft=2.4, color=WHITE)
    HEAD = dict(strokes=[(-8.49, 78.5), (8.49, 78.5)], half_thick=6.72,
                soft=2.4, color=WHITE)
    KILL = dict(strokes=[(0.0, 98.3)], half_thick=8.13, soft=4.5, color=RED)
    KILL_HEAD = dict(strokes=[(-4.24, 101.1), (4.24, 101.1)], half_thick=8.13,
                     soft=4.5, color=RED)

    # 目标内容包围盒（与 Bf6HitMarkers.PIECE_* 的裁剪区间对齐，含 1~2px 软边）
    spec = [
        ("hm_basic.png", BASIC, (44, 44, 65, 65), False),
        ("hm_head.png", HEAD, (38, 38, 77, 77), False),
        ("hm_kill.png", KILL, (12, 12, 81, 81), False),
        ("hm_killhead.png", KILL_HEAD, (8, 8, 89, 89), False),
        # prop 目前渲染层未引用，保留一张同风格的，避免资源表缺项
        ("hm_prop.png", BASIC, (32, 28, 54, 54), False),
    ]
    rendered = {}
    for name, params, bbox, pma in spec:
        rgba = fit_to_bbox(render_shape(**params), bbox)
        rendered[name] = rgba
        save_png(rgba, name, premultiplied=pma)

    # 击杀贴图的预乘副本（滤色混合用，必须与直通版同 bbox）
    save_png(rendered["hm_kill.png"], "hm_kill_pma.png", premultiplied=True)
    save_png(rendered["hm_killhead.png"], "hm_killhead_pma.png", premultiplied=True)


# --------------------------------------------------------------------------
# 音效
# --------------------------------------------------------------------------

SR = 44100


def _env(t, attack, decay):
    a = np.clip(t / max(attack, 1e-5), 0.0, 1.0)
    return a * np.exp(-t / decay)


def _voice(dur, partials, noise_amt, noise_hp, rng):
    """多个正弦分音 + 高通噪声，各带自己的 attack/decay。"""
    t = np.arange(int(dur * SR)) / SR
    sig = np.zeros_like(t)

    for freq, amp, attack, decay in partials:
        sig += amp * np.sin(2 * np.pi * freq * t + rng.uniform(0, 2 * np.pi)) * \
               _env(t, attack, decay)

    if noise_amt > 0:
        nz = rng.standard_normal(len(t))
        # 一阶高通，把噪声推到高频，得到金属"叮"的质感
        hp = np.zeros_like(nz)
        prev_x = prev_y = 0.0
        for i in range(len(nz)):
            y = 0.92 * (prev_y + nz[i] - prev_x)
            hp[i] = y
            prev_x, prev_y = nz[i], y
        sig += noise_amt * hp * _env(t, 0.0005, noise_hp)

    return sig


def _centroid(sig):
    spec = np.abs(np.fft.rfft(sig * np.hanning(len(sig))))
    freqs = np.fft.rfftfreq(len(sig), 1.0 / SR)
    s = spec.sum()
    return float((spec * freqs).sum() / s) if s > 0 else 0.0


def _match_centroid(sig, base_noise, dur, target_hz, rng):
    """在基础音上叠加高通噪声，二分搜索混合比逼近目标频谱质心。"""
    t = np.arange(len(sig)) / SR
    lo, hi = 0.0, 1.0
    best = sig
    for _ in range(24):
        w = 0.5 * (lo + hi)
        mix = sig + w * base_noise
        if _centroid(mix) < target_hz:
            lo = w
        else:
            hi = w
        best = mix
    return best


def build_sounds():
    os.makedirs(SND_DIR, exist_ok=True)
    print("音效 ->", SND_DIR)
    rng = np.random.default_rng(20261212)

    # (文件名, 时长, 分音表, 噪声基底幅度, 目标频谱质心)
    specs = [
        # 普通命中：极短的金属轻击
        ("hit1", 0.055, [
            (3860, 0.50, 0.0006, 0.006),
            (5240, 0.30, 0.0006, 0.0045),
            (6980, 0.16, 0.0006, 0.003),
        ], 0.55, 5040),
        # 普通命中（第二变体）：略低、尾巴稍长
        ("hit2", 0.100, [
            (2980, 0.46, 0.0008, 0.011),
            (4470, 0.32, 0.0008, 0.008),
            (6120, 0.18, 0.0008, 0.005),
        ], 0.50, 5225),
        # 爆头：更亮更脆，带一点双段感
        ("head", 0.114, [
            (4620, 0.44, 0.0005, 0.012),
            (6150, 0.30, 0.0005, 0.009),
            (8240, 0.20, 0.0005, 0.006),
        ], 0.60, 4894),
        # 击杀：低沉的金属共鸣 + 长尾
        ("kill", 0.712, [
            (3120, 0.34, 0.0010, 0.085),
            (4820, 0.28, 0.0010, 0.065),
            (6420, 0.26, 0.0010, 0.050),
            (8890, 0.16, 0.0010, 0.032),
        ], 0.70, 8538),
        # 爆头击杀：更低更厚，尾音更长
        ("killhead", 1.039, [
            (2380, 0.30, 0.0012, 0.150),
            (3980, 0.26, 0.0012, 0.110),
            (5760, 0.24, 0.0012, 0.080),
            (8240, 0.18, 0.0012, 0.050),
        ], 0.75, 7778),
    ]

    for name, dur, partials, noise_lvl, target_centroid in specs:
        n = int(dur * SR)
        t = np.arange(n) / SR
        # 高通噪声基底用于匹配亮度
        raw = rng.standard_normal(n)
        hp = np.zeros_like(raw)
        prev_x = prev_y = 0.0
        for i in range(n):
            y = 0.92 * (prev_y + raw[i] - prev_x)
            hp[i] = y
            prev_x, prev_y = raw[i], y
        noise_bed = hp * np.exp(-t / (dur * 0.22))

        sig = _voice(dur, partials, 0.0, 0.0, rng)
        sig = _match_centroid(sig, noise_bed * noise_lvl, dur, target_centroid, rng)

        # 收尾淡出，避免爆音
        fade = int(0.004 * SR)
        if len(sig) > fade:
            sig[-fade:] *= np.linspace(1.0, 0.0, fade)

        peak = np.max(np.abs(sig))
        if peak > 0:
            sig = sig / peak * 0.89

        wav_path = os.path.join(SND_DIR, name + ".wav")
        with wave.open(wav_path, "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(SR)
            w.writeframes((sig * 32767).astype("<i2").tobytes())

        ogg_path = os.path.join(SND_DIR, name + ".ogg")
        subprocess.run([
            "ffmpeg", "-y", "-loglevel", "error", "-i", wav_path,
            "-ac", "1", "-ar", str(SR), "-c:a", "libvorbis", "-q:a", "5", ogg_path,
        ], check=True)
        os.remove(wav_path)
        print("  %-10s %.3fs  centroid=%5.0fHz  %d bytes"
              % (name + ".ogg", dur, _centroid(sig), os.path.getsize(ogg_path)))


def main():
    build_textures()
    build_sounds()
    print("完成。")


if __name__ == "__main__":
    sys.exit(main())
