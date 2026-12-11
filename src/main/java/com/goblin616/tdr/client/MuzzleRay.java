package com.goblin616.tdr.client;

import net.minecraft.client.Minecraft;
import org.joml.Vector3f;

import java.lang.reflect.Method;

/**
 * 枪口惯性跟随：读取 Project Pneuma 的弹道角度偏移（相对视线的度数）。
 *
 * 反编译确认的数据空间：
 *   aimDirection() 是相机/view 空间枪口向量（forward=−Z），pneuma 内部用
 *   atan2(x,−z) 直接得“相对视线 yaw 偏移(度)”、atan2(y,√(x²+z²)) 得“pitch 偏移(度)”，
 *   全程不叠加玩家绝对 yaw。→ 这就是我们准星该偏移的量，无需再做任何相机旋转变换。
 *   上一版把 view 空间向量又乘了一次相机旋转 → 随朝向放大飞出屏幕，是错的。
 *
 * 因此本类只反射调用 getShotYawOffset()/getShotPitchOffset()（返回度，可能 NaN=不可用），
 * 用与视线垂直的针孔投影换算成像素：offset_px = tan(angleRad) * focalPx，
 * focalPx 与 FOV 匹配（与 pneuma 自己画准星用的投影一致）。
 */
public final class MuzzleRay {

    private static boolean probed = false;
    private static Method mActive, mYaw, mPitch;

    private MuzzleRay() {}

    public static boolean available() {
        probe();
        return mYaw != null;
    }

    /** 物理枪管惯性当前是否生效（mode!=OFF 且第一人称）。false → 不跟随 */
    public static boolean active() {
        probe();
        if (mActive == null) return false;
        try { return Boolean.TRUE.equals(mActive.invoke(null)); } catch (Throwable t) { return false; }
    }

    /** 返回 {yawDeg, pitchDeg}；不可用/非活动返回 null */
    public static float[] shotOffsetDeg() {
        probe();
        if (mYaw == null || mPitch == null) return null;
        try {
            float yaw = (float) mYaw.invoke(null);
            float pitch = (float) mPitch.invoke(null);
            if (Float.isNaN(yaw) && Float.isNaN(pitch)) return null; // 未新鲜
            if (Float.isNaN(yaw)) yaw = 0f;
            if (Float.isNaN(pitch)) pitch = 0f;
            if (yaw == 0f && pitch == 0f) return null;
            return new float[]{yaw, pitch};
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 度偏移 → 相对屏幕中心的像素偏移，写 out[0]=x、out[1]=y。
     * @param screenHeightGui GUI 缩放下的屏幕高（像素）
     * @param fovDeg 垂直视场角（度）
     * @param invertPitch 若项目实际渲染 pitch 正负与投影相反，置 true 修正
     */
    public static void project(float[] out, float yawDeg, float pitchDeg,
                               int screenHeightGui, double fovDeg, boolean invertPitch) {
        double focal = (screenHeightGui / 2.0) / Math.tan(Math.toRadians(Math.max(10, fovDeg)) / 2.0);
        double px = Math.tan(Math.toRadians(yawDeg)) * focal;
        double py = Math.tan(Math.toRadians(pitchDeg)) * focal;
        if (invertPitch) py = -py;
        float max = screenHeightGui * 0.9f;
        out[0] = (float) clamp(px, -max, max);
        out[1] = (float) clamp(py, -max, max);
    }

    /** 兼容旧签名：世界方向已不需要，返回 null */
    public static Vector3f worldForward() {
        return null;
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static synchronized void probe() {
        if (probed) return;
        probed = true;
        try {
            Class<?> wm = Class.forName("com.locknar.scp5ktacz.client.Scp5kWeaponMotion");
            mYaw = wm.getMethod("getShotYawOffset");
            mPitch = wm.getMethod("getShotPitchOffset");
            try { mActive = wm.getMethod("isPhysicalAimActive"); } catch (Throwable ignored) { }
            com.goblin616.tdr.TaczDynamicReticle.LOGGER.info(
                    "[TDR] Project Pneuma shot-offset API detected");
        } catch (Throwable t) {
            mYaw = null;
            com.goblin616.tdr.TaczDynamicReticle.LOGGER.info(
                    "[TDR] Project Pneuma shot-offset API not found: {}", t.toString());
        }
    }
}
