package com.goblin616.tdr.config;

/**
 * 命中反馈的绘制模式。两种实现共存，由配置切换，互不覆盖。
 *
 * VECTOR —— 本 MOD 原有实现：程序化矢量几何（X 四杠 / 爆头双杠 / 击杀红杠），
 *           全部参数走 [hitmarker] 分节。
 * BF6    —— 新增实现：Battlefield 6 贴图风格，四角镜像拼合，弹入过冲 + 击杀放大，
 *           参数走 [hitmarker_bf6] 分节，并额外带命中音效。
 */
public enum HitmarkerMode {
    VECTOR,
    BF6
}
