package com.goblin616.tdr.client;

import com.tacz.guns.api.client.event.BeforeRenderHandEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Vector3f;
import org.joml.Matrix4f;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;

/**
 * 无 Project Pneuma 时的枪口朝向捕获。
 *
 * 原理：TACZ 在 ItemInHandRenderer 的 mixin 里 fire BeforeRenderHandEvent(PoseStack)，
 * 此刻栈矩阵 = 渲染器交给物品自定义渲染器的最终 view/hand 基座（含相机姿态）。
 * 以 LOW 优先级（TACZ 自身的相机对齐处理之后）读取该栈，再沿第一人称枪模型的
 * muzzleFlashPosPath 节点链（含后坐/移动摆动/换弹/检视/ADS 姿态等动画）逐段
 * translateAndRotateAndScale，取 -Z 轴 → 得到“渲染视角下的枪口指向”（view 空间）。
 *
 * 全程只用 TACZ 公开事件 + 公开模型 API + 少量容错反射；任何一步失败都只是
 * 该帧不可用（准星回中心），绝不崩溃。未装 TACZ 时事件不存在，跟随静默关闭。
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(
        modid = com.goblin616.tdr.TaczDynamicReticle.MODID)
public final class MuzzlePose {

    private static volatile boolean ready = false;
    private static volatile float yawDeg = 0f;    // view 空间：右为正
    private static volatile float pitchDeg = 0f;  // 上为正
    private static volatile long lastNano = 0L;

    // ---- 反射缓存（一次性解析，失败置 null 走降级）----
    private static Field fLastModel;              // GunItemRendererWrapper.lastModel
    private static Method mYaw, mPitch;           // 兜底：直接取渲染器 yaw/pitch

    private MuzzlePose() {}

    public static boolean ready() { return ready; }
    public static boolean fresh() { return ready && (System.nanoTime() - lastNano) < 1_000_000_000L; }
    public static float yawDeg() { return yawDeg; }
    public static float pitchDeg() { return pitchDeg; }

    @net.minecraftforge.eventbus.api.SubscribeEvent(
            priority = net.minecraftforge.eventbus.api.EventPriority.LOW)
    public static void onBeforeHand(BeforeRenderHandEvent event) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return;

            long now = System.nanoTime();
            ItemStack gun = currentGun(mc);
            if (gun == null) return;

            Object model = resolveModel(gun);
            if (model == null) return;

            PoseStack ps = new PoseStack();
            ps.last().pose().set(event.getPoseStack().last().pose());
            ps.pushPose();
            Object path = model.getClass().getMethod("getMuzzleFlashPosPath").invoke(model);
            if (!(path instanceof List<?> parts) || parts.isEmpty()) { ps.popPose(); return; }
            for (Object part : parts) {
                if (part == null) continue;
                Method trm = part.getClass().getMethod("translateAndRotateAndScale", PoseStack.class);
                trm.invoke(part, ps);
            }
            Matrix4f m = ps.last().pose();
            ps.popPose();

            Vector3f f = new Vector3f(0f, 0f, -1f);
            m.transformDirection(f, f);
            if (!Float.isFinite(f.x()) || !Float.isFinite(f.y()) || !Float.isFinite(f.z())) return;
            if (f.z() > 0f) f.negate(); // 指向后方的异常帧保护
            yawDeg = (float) Math.toDegrees(Math.atan2(f.x(), -f.z()));
            pitchDeg = (float) Math.toDegrees(Math.atan2(f.y(), -f.z()));
            lastNano = now;
            ready = true;
        } catch (Throwable ignored) { }
    }

    /** 掏枪/收枪/检视姿态动画窗口起点；由真事件驱动（GunDrawEvent、捕获恢复边沿、检视键） */
    public static volatile long lastDrawNano = -9_999_000_000L;
    private static long lastMarkNano = 0L;

    /** 标记进入姿态动画窗口（250ms 去抖） */
    public static void markDraw() {
        long now = System.nanoTime();
        if (now - lastMarkNano > 250_000_000L) {
            lastMarkNano = now;
            lastDrawNano = now;
        }
    }

    /** 主手当前是否为可解析的 TACZ 枪械；是则返回该 stack */
    private static ItemStack currentGun(Minecraft mc) {
        try {
            ItemStack main = mc.player.getMainHandItem();
            if (main.isEmpty()) return null;
            Class<?> ig = Class.forName("com.tacz.guns.api.item.IGun");
            Object g = ig.getMethod("getIGunOrNull", ItemStack.class).invoke(null, main);
            return g != null ? main : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 模型解析：优先 wrapper.lastModel（renderFirstPerson 每帧写入） */
    private static Object resolveModel(ItemStack gun) {
        try {
            if (fLastModel == null && !modelProbeDone) probeModel();
            if (fLastModel != null) {
                Object m = fLastModel.get(null);
                if (m != null) return m;
            }
        } catch (Throwable ignored) { }
        // 兜底路径：KeepingItemRenderer → currentRenderer → getModel(mainhand)
        try {
            if (mGetRenderer == null && !keeperProbeDone) probeKeeper();
            if (mGetRenderer != null) {
                Object renderer = mGetRenderer.invoke(null);
                if (renderer != null) {
                    Object wrapper = fWrapper.get(renderer);
                    if (wrapper != null) {
                        Object current = fCurrentRenderer.get(wrapper);
                        if (current != null) {
                            Object m = mGetModel.invoke(current, gun);
                            if (m != null) return m;
                        }
                    }
                }
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static boolean modelProbeDone = false;
    private static synchronized void probeModel() {
        if (modelProbeDone) return;
        modelProbeDone = true;
        try {
            Class<?> wrapper = Class.forName("com.tacz.guns.client.renderer.item.GunItemRendererWrapper");
            fLastModel = wrapper.getDeclaredField("lastModel");
            fLastModel.setAccessible(true);
        } catch (Throwable t) { fLastModel = null; }
    }

    private static boolean keeperProbeDone = false;
    private static Method mGetRenderer;
    private static Field fWrapper, fCurrentRenderer;
    private static Method mGetModel;
    private static synchronized void probeKeeper() {
        if (keeperProbeDone) return;
        keeperProbeDone = true;
        try {
            Class<?> keeper = Class.forName("com.tacz.guns.api.client.other.KeepingItemRenderer");
            mGetRenderer = keeper.getMethod("getRenderer");
            Object inst = mGetRenderer.invoke(null);
            if (inst == null) return;
            fWrapper = inst.getClass().getDeclaredField("wrapper");
            fWrapper.setAccessible(true);
            Class<?> itemWrapper = Class.forName(
                    "com.tacz.guns.client.renderer.item.ItemWrapper");
            fCurrentRenderer = itemWrapper.getDeclaredField("currentRenderer");
            fCurrentRenderer.setAccessible(true);
            mGetModel = Class.forName("com.tacz.guns.client.renderer.item.GunItemRendererWrapper")
                    .getMethod("getModel", ItemStack.class);
        } catch (Throwable t) {
            mGetRenderer = null;
        }
    }
}
