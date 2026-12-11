package com.goblin616.tdr.client;

/** 渲染器状态 → 跟随引擎的只读桥（检视进行中）。 */
public final class ReticleHooks {
    private static volatile boolean inspectActive = false;
    public static void setInspecting(boolean v) { inspectActive = v; }
    public static boolean inspecting() { return inspectActive; }
    private ReticleHooks() {}
}
