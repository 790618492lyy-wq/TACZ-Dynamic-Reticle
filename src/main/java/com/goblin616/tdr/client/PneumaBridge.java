package com.goblin616.tdr.client;


import java.lang.reflect.Method;

/**
 * Project Pneuma（TACZ: Project Pneuma）兼容桥接。
 *
 * 通过反射读取该 MOD 的枪管惯性物理状态：
 *   Scp5kWeaponMotion.isPhysicalAimActive()   —— 物理瞄准是否生效
 *   Scp5kWeaponMotion.getShotYawOffset()      —— 枪管相对视点的水平偏角（度）
 *   Scp5kWeaponMotion.getShotPitchOffset()    —— 垂直偏角（度）
 * 再按针孔相机模型投影成屏幕像素偏移（度→px 依赖当前 FOV 与窗口高度）。
 * 未安装 Project Pneuma 时 available()=false，所有偏移恒为 0（优雅降级，绝不崩溃）。
 */
public final class PneumaBridge {

    private static boolean probed = false;
    private static boolean present = false;
    private static Method mActive, mYaw, mPitch;

    private PneumaBridge() {}

    /** Project Pneuma 是否存在且暴露所需 API */
    public static boolean available() {
        probe();
        return present;
    }

    /** 物理瞄准是否激活（装了但该功能关闭时返回 false） */
    public static boolean active() {
        probe();
        if (!present) return false;
        try {
            return (boolean) mActive.invoke(null);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 枪管水平偏角（度）；不可用时 NaN */
    public static float yawOffsetDeg() {
        probe();
        if (!present) return Float.NaN;
        try {
            return (float) mYaw.invoke(null);
        } catch (Throwable t) {
            return Float.NaN;
        }
    }

    /** 枪管垂直偏角（度）；不可用时 NaN */
    public static float pitchOffsetDeg() {
        probe();
        if (!present) return Float.NaN;
        try {
            return (float) mPitch.invoke(null);
        } catch (Throwable t) {
            return Float.NaN;
        }
    }

    /**
     * 枪管指向相对屏幕中心的像素偏移，写入 out[0]=x、out[1]=y（GUI 缩放像素）。
     * 不可用/无偏角时置 0。focal = (height/2)/tan(fov/2)。
     */
    public static void projectToScreen(float[] out, int screenHeightGui, double fovDeg) {
        out[0] = 0f;
        out[1] = 0f;
        if (!active()) return;
        float yaw = yawOffsetDeg();
        float pitch = pitchOffsetDeg();
        if (Float.isNaN(yaw) || Float.isNaN(pitch)) return;
        double focal = (screenHeightGui / 2.0) / Math.tan(Math.toRadians(Math.max(10, fovDeg)) / 2.0);
        double dx = Math.tan(Math.toRadians(yaw)) * focal;
        double dy = Math.tan(Math.toRadians(pitch)) * focal;
        out[0] = (float) dx;
        out[1] = (float) -dy;   // 屏幕 y 轴向下；pitch 正=向上
    }

    private static synchronized void probe() {
        if (probed) return;
        probed = true;
        try {
            Class<?> c = Class.forName("com.locknar.scp5ktacz.client.Scp5kWeaponMotion");
            mActive = c.getMethod("isPhysicalAimActive");
            mYaw = c.getMethod("getShotYawOffset");
            mPitch = c.getMethod("getShotPitchOffset");
            present = true;
            com.goblin616.tdr.TaczDynamicReticle.LOGGER.info("[TDR] Project Pneuma detected: muzzle-follow available");
        } catch (Throwable t) {
            present = false;
        }
    }
}
