package com.goblin616.tdr.client;

import com.goblin616.tdr.config.DRConfig;
import com.tacz.guns.api.entity.IGunOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * 枪口跟随引擎（未安装 Project Pneuma 时的跟随路径）。
 *
 * 百分比语义（与 pneuma 强度 1.0 完全同义）：
 *   准星偏移 = 针孔投影(枪口指向 − 视线方向) × 当前状态跟随百分比
 *   100% = 准星精确落在枪口指向上（后坐/摆动/姿态动画全部如实反映）；
 *   0% = 不跟随；>100% = 过冲。
 * 枪口指向角由 MuzzlePose 每帧从真实渲染的枪模型 muzzle 节点捕获，
 * 天然包含 TACZ 的后坐、移动摆动、检视、换弹、走位倾斜等全部动画——
 * 本类不做任何"补偿/残差/基准角减法"，只决定"这一帧跟随百分之多少"。
 *
 * 状态归因（每帧择一）：换弹 > 开枪短窗(按武器后坐%) > 掏枪/收枪/检视(合并档)
 *   > 视角转动 > 移动 > 常驻。通用模式则所有状态统一用通用强度。
 */
public final class FollowTracker {

    public static final float[] OUT = new float[2];

    private static final double RECOIL_WINDOW_S = 0.45;   // 开火后归因到"后坐"档的短窗
    private static final double POSE_WINDOW_S = 0.7;      // 掏枪事件/检视键驱动的窗口兜底
    private static final double TURN_DEG_PER_S = 25.0;    // 相机转动判定（度/秒）
    private static final double MOVE_EPS = 0.012;         // 判定在移动的最小速度
    private static final double SMOOTH_K = 55.0;          // 位置平滑速率（/s）

    private static long shotNano = 0L;
    private static float prevLookYaw, prevLookPitch;
    private static boolean havePrev = false;
    private static long prevNano = System.nanoTime();
    private static float smX, smY;

    // TDR-DIAG：最近一帧的状态归因与观测量（渲染层每 200 帧打印）
    public static String dbgState = "-";
    public static float dbgYaw, dbgPitch, dbgMove, dbgAng, dbgGain;

    private FollowTracker() {}

    /** 开火瞬间：仅打时间戳用于状态归因（不再记录任何基准角） */
    public static void onShot() {
        shotNano = System.nanoTime();
    }

    public static float[] tick(int screenHGui, double fovDeg, Minecraft mc,
                               String gunType, boolean reloading) {
        return compute(screenHGui, fovDeg, mc, gunType, reloading, true);
    }

    public static float[] genericTick(int screenHGui, double fovDeg, Minecraft mc) {
        return compute(screenHGui, fovDeg, mc, null, false, false);
    }

    private static float[] compute(int screenHGui, double fovDeg, Minecraft mc,
                                   String gunType, boolean reloading, boolean advanced) {
        OUT[0] = 0f; OUT[1] = 0f;
        long now = System.nanoTime();
        double dt = (now - prevNano) / 1_000_000_000.0;
        prevNano = now;
        if (dt <= 1e-4 || dt > 0.5) dt = 1.0 / 60.0;
        if (!MuzzlePose.fresh() || mc.player == null) { smX = 0f; smY = 0f; havePrev = false; return OUT; }

        Player p = mc.player;
        double moveSpeed = Math.hypot(p.getX() - p.xo, p.getZ() - p.zo) / dt;
        try {
            double dm = p.getDeltaMovement().horizontalDistance();
            if (dm > moveSpeed) moveSpeed = dm;
        } catch (Throwable ignored) { }

        // 相机本身的转动速度（视角跟随判定用；枪口角速度会含模型滞后误判）
        double lookYawDelta = Mth.wrapDegrees(p.getYRot() - prevLookYaw);
        double lookPitchDelta = p.getXRot() - prevLookPitch;
        prevLookYaw = p.getYRot(); prevLookPitch = p.getXRot();
        double angSpeed = havePrev ? (Math.abs(lookYawDelta) + Math.abs(lookPitchDelta)) / dt : 0.0;
        havePrev = true;

        // ---------- 状态归因（决定"这一帧用哪个百分比"） ----------
        double drawAge = (now - MuzzlePose.lastDrawNano) / 1_000_000_000.0;
        double shotAge = shotNano == 0L ? 999 : (now - shotNano) / 1_000_000_000.0;
        boolean drawCoolActive = false;
        try {
            drawCoolActive = IGunOperator.fromLivingEntity(p).getSynDrawCoolDown() > 0.02f;
        } catch (Throwable ignored) { }

        String state;
        float gain;   // 百分比 / 100
        if (!advanced) {
            state = "generic"; gain = pct(DRConfig.FOLLOW_GENERIC_GAIN);
        } else if (reloading) {
            state = "reload"; gain = pct(DRConfig.GAIN_RELOAD);
        } else if (shotAge < RECOIL_WINDOW_S) {
            state = "recoil"; gain = (float) recoilGainFor(gunType) / 100f;
        } else if (drawAge < POSE_WINDOW_S || drawCoolActive) {
            state = "draw/inspect"; gain = pct(DRConfig.GAIN_POSE);   // 掏枪/收枪与检视共用一档
        } else if (angSpeed > TURN_DEG_PER_S) {
            state = "look"; gain = pct(DRConfig.GAIN_LOOK);
        } else if (moveSpeed > MOVE_EPS) {
            state = "move"; gain = pct(DRConfig.GAIN_MOVE);
        } else {
            state = "idle"; gain = pct(DRConfig.GAIN_IDLE);
        }

        // ---------- 枪口指向 → 屏幕偏移（与 pneuma 路径同公式，乘当前百分比） ----------
        float yaw = MuzzlePose.yawDeg();
        float pitch = MuzzlePose.pitchDeg();
        double focal = (screenHGui / 2.0) / Math.tan(Math.toRadians(Math.max(10, fovDeg)) / 2.0);
        double tx = Math.tan(Math.toRadians(Mth.clamp(yaw, -70f, 70f))) * focal * gain;
        double ty = -Math.tan(Math.toRadians(Mth.clamp(pitch, -70f, 70f))) * focal * gain;
        double cap = screenHGui * 2.0;
        tx = Mth.clamp((float) tx, (float) -cap, (float) cap);
        ty = Mth.clamp((float) ty, (float) -cap, (float) cap);

        double k = 1.0 - Math.exp(-SMOOTH_K * Math.min(dt, 0.1));
        smX += ((float) tx - smX) * k;
        smY += ((float) ty - smY) * k;
        OUT[0] = smX; OUT[1] = smY;

        dbgState = state; dbgYaw = yaw; dbgPitch = pitch;
        dbgMove = (float) moveSpeed; dbgAng = (float) angSpeed; dbgGain = gain;
        return OUT;
    }

    /** 配置值是百分比（100 = 完全跟随），权重 = 百分比 / 100 */
    private static float pct(ForgeConfigSpec.DoubleValue v) {
        return v.get().floatValue() / 100f;
    }

    private static double recoilGainFor(String type) {
        if (type == null) return DRConfig.GAIN_RECOIL_RIFLE.get();
        return switch (type) {
            case "pistol" -> DRConfig.GAIN_RECOIL_PISTOL.get();
            case "smg" -> DRConfig.GAIN_RECOIL_SMG.get();
            case "shotgun" -> DRConfig.GAIN_RECOIL_SHOTGUN.get();
            case "sniper" -> DRConfig.GAIN_RECOIL_SNIPER.get();
            case "mg" -> DRConfig.GAIN_RECOIL_MG.get();
            case "rpg" -> DRConfig.GAIN_RECOIL_HEAVY.get();
            default -> DRConfig.GAIN_RECOIL_RIFLE.get();
        };
    }
}
