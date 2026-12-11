package com.goblin616.tdr.client;

import com.goblin616.tdr.TaczDynamicReticle;
import com.goblin616.tdr.config.DRConfig;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import com.tacz.guns.api.event.common.EntityKillByGunEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.Random;

/**
 * 命中反馈状态：命中单槽（可被新命中顶掉） + 击杀多槽队列（不可被顶，满员淘汰最旧）。
 *
 * 数据源：
 *   EntityHurtByGunEvent.Post / EntityKillByGunEvent  → TACZ 枪械（含爆头信息）
 *   LivingHurtEvent / LivingDeathEvent（服务端侧）    → 近战/空手等通用伤害兜底，
 *       与枪械事件用「目标id + 150ms 时间窗」去重，避免双计数。
 * 每个实例在「出生瞬间」获得一次性随机位置偏移与随机旋转角（动画全程固定）。
 */
@Mod.EventBusSubscriber(modid = TaczDynamicReticle.MODID, value = Dist.CLIENT)
public final class HitMarkerState {

    /** 单个反馈实例；ox/oy 为物理像素偏移，rot 为旋转角（弧度） */
    /** anchorX/Y：出生时刻准星中心相对屏幕中心的偏移（GUI 像素）；anchorGap：出生时准星半径 */
    /** rapid：连发判定——上一发标记仍在 rapid_window_ms 内又命中（BF6 模式用它走"砸回"分支） */
    public record Hm(long t0Ms, boolean head, boolean kill, double ox, double oy, float rot,
                     float anchorX, float anchorY, float anchorGap, boolean rapid) {}

    public static final Object LOCK = new Object();
    /** 命中槽：最多 1 个，新命中直接顶掉旧的 */
    private static Hm hitSlot = null;
    /** 击杀槽：可配置容量，满则淘汰最旧 */
    private static final ArrayDeque<Hm> kills = new ArrayDeque<>();

    private static final Random RAND = new Random();
    /** 渲染层每帧更新：当前准星中心相对屏幕中心偏移 + 当前外线半径 */
    public static volatile float curAnchorX = 0f;
    public static volatile float curAnchorY = 0f;
    public static volatile float curGap = 0f;
    /** 最近一次枪械命中（实体id/时刻），用于通用伤害兜底去重 */
    private static int lastGunTargetId = -1;
    private static long lastGunMs = 0L;
    /** 最近一次击杀（实体id/时刻）：TACZ 单发致死会连发两次伤害/击杀事件，同目标短窗内合并 */
    private static int lastKillTargetId = -1;
    private static long lastKillMs = 0L;
    /** 同一目标的击杀事件合并窗（毫秒） */
    private static final long KILL_DEDUP_MS = 400L;

    /** 渲染快照复用缓冲 */
    private static final ArrayDeque<Hm> SNAP = new ArrayDeque<>();

    private HitMarkerState() {}

    private static String localName() {
        Player lp = Minecraft.getInstance().player;
        return lp == null ? null : lp.getGameProfile().getName();
    }

    // ================= 枪械事件（含爆头） =================

    @SubscribeEvent
    public static void onHurt(EntityHurtByGunEvent.Post event) {
        if (event.getLogicalSide() != LogicalSide.CLIENT) return;
        Player player = Minecraft.getInstance().player;
        if (player == null || event.getAttacker() != player) return;
        if (!DRConfig.HITMARKER_ENABLED.get()) return;
        long now = System.currentTimeMillis();
        lastGunTargetId = event.getHurtEntity() == null ? -1 : event.getHurtEntity().getId();
        lastGunMs = now;
        synchronized (LOCK) {
            hitSlot = spawn(now, event.isHeadShot(), false);
        }
        TdrSounds.queueHit(event.isHeadShot());
        suppressTacz();
    }

    @SubscribeEvent
    public static void onKill(EntityKillByGunEvent event) {
        if (event.getLogicalSide() != LogicalSide.CLIENT) return;
        Player player = Minecraft.getInstance().player;
        if (player == null || event.getAttacker() != player) return;
        if (!DRConfig.HITMARKER_ENABLED.get()) return;
        long now = System.currentTimeMillis();
        int vid = event.getKilledEntity() == null ? -1 : event.getKilledEntity().getId();
        lastGunTargetId = vid;
        lastGunMs = now;
        if (vid >= 0 && vid == lastKillTargetId && now - lastKillMs < KILL_DEDUP_MS) {
            // 同一目标在合并窗内的第二次击杀事件（单发致死重复伤害）：
            // 不新增标记，只把已有标记升级为爆头形态，避免叠出"多杠"
            lastKillMs = now;
            if (event.isHeadShot()) upgradeLastKillToHead();
            suppressTacz();
            return;
        }
        lastKillTargetId = vid;
        lastKillMs = now;
        pushKill(event.isHeadShot());
        TdrSounds.queueKill(event.isHeadShot());
    }

    // ================= 通用伤害兜底（近战/空手） =================

    private static boolean isLocalAttacker(Player attacker) {
        // 服务端事件的 attacker 是 ServerPlayer（单人客户端与服务端为不同实例），按名字匹配本地玩家
        String name = localName();
        return name != null && attacker.getGameProfile().getName().equals(name);
    }

    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        if (!DRConfig.HITMARKER_ENABLED.get()) return;
        if (event.getEntity().level().isClientSide) return;
        if (!(event.getSource().getEntity() instanceof Player p) || !isLocalAttacker(p)) return;
        long now = System.currentTimeMillis();
        int id = event.getEntity().getId();
        if (id == lastGunTargetId && now - lastGunMs < 150) return;
        synchronized (LOCK) {
            hitSlot = spawn(now, false, false);
        }
    }

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (!DRConfig.HITMARKER_ENABLED.get()) return;
        if (event.getEntity().level().isClientSide) return;
        if (!(event.getSource().getEntity() instanceof Player p) || !isLocalAttacker(p)) return;
        long now = System.currentTimeMillis();
        int id = event.getEntity().getId();
        if (id == lastGunTargetId && now - lastGunMs < KILL_DEDUP_MS) return;
        if (id == lastKillTargetId && now - lastKillMs < KILL_DEDUP_MS) return;
        lastKillTargetId = id;
        lastKillMs = now;
        pushKill(false);
    }

    // ================= 队列管理 =================

    private static void pushKill(boolean head) {
        long now = System.currentTimeMillis();
        int cap = Math.max(1, DRConfig.KILL_MAX_ACTIVE.get());
        synchronized (LOCK) {
            hitSlot = null; // 击杀接管本次反馈（转红），已在播的其他击杀槽不受影响
            kills.addLast(spawn(now, head, true));
            while (kills.size() > cap) {
                kills.pollFirst(); // 第 cap+1 个击杀立即淘汰最旧
            }
        }
        suppressTacz();
    }

    /** 同目标重复击杀事件：把队列中最后一个击杀标记原地升级为爆头形态（保留出生时刻/抖动） */
    private static void upgradeLastKillToHead() {
        synchronized (LOCK) {
            Hm last = kills.peekLast();
            if (last != null && !last.head()) {
                kills.removeLast();
                kills.addLast(new Hm(last.t0Ms(), true, true, last.ox(), last.oy(), last.rot(),
                        last.anchorX(), last.anchorY(), last.anchorGap(), last.rapid()));
            }
        }
    }

    /** 出生实例：立即掷随机位置偏移与旋转角（一次性，动画全程固定） */
    private static Hm spawn(long t0, boolean head, boolean kill) {
        double ox = 0, oy = 0;
        float rot = 0f;
        if (DRConfig.HIT_JITTER_POS.get()) {
            double ang = RAND.nextDouble() * Math.PI * 2;
            double rr = Math.sqrt(RAND.nextDouble()) * DRConfig.HIT_JITTER_POS_R.get();
            ox = Math.cos(ang) * rr;
            oy = Math.sin(ang) * rr;
        }
        if (DRConfig.HIT_JITTER_ROT.get()) {
            rot = (float) ((RAND.nextDouble() * 2 - 1) * Math.toRadians(DRConfig.HIT_JITTER_ROT_DEG.get()));
        }
        // 连发：上一发命中标记还在连发窗内（addon 的 hmnotfirstone = 上一发余命 > 0.9s）
        boolean rapid = false;
        if (hitSlot != null) {
            double win = DRConfig.BF6_RAPID_WINDOW_MS.get();
            rapid = (t0 - hitSlot.t0Ms()) < win;
        }
        return new Hm(t0, head, kill, ox, oy, rot, curAnchorX, curAnchorY, curGap, rapid);
    }

    /**
     * 单个标记的存活时长（毫秒）：BF6 模式走 [hitmarker_bf6] 的独立时长，
     * 矢量模式沿用 [hitmarker] 的四档时长。
     */
    private static int lifeMs(Hm hm) {
        boolean bf6;
        try {
            bf6 = DRConfig.HIT_MODE.get() == com.goblin616.tdr.config.HitmarkerMode.BF6;
        } catch (Throwable t) {
            bf6 = false;
        }
        if (bf6) {
            // 动画速度倍率会把整条时间轴等比压缩，存活时长同步缩短（渲染层用 age·speed 算进度）
            double ms = hm.kill() ? DRConfig.BF6_KILL_MS.get() : DRConfig.BF6_HIT_MS.get();
            double speed = Math.max(0.05, DRConfig.BF6_ANIM_SPEED.get());
            return Math.max(1, (int) Math.round(ms / speed));
        }
        return hm.kill()
                ? (hm.head() ? DRConfig.HEADSHOT_KILL_DURATION_MS.get() : DRConfig.KILL_DURATION_MS.get())
                : (hm.head() ? DRConfig.HEADSHOT_DURATION_MS.get() : DRConfig.HIT_DURATION_MS.get());
    }

    /** 收集存活实例到 SNAP 并返回（调用方须持有 LOCK）；顺带回收过期实例 */
    public static ArrayDeque<Hm> collectAliveLocked(long now) {
        SNAP.clear();
        if (hitSlot != null) {
            if (now - hitSlot.t0Ms() < lifeMs(hitSlot)) SNAP.add(hitSlot);
            else hitSlot = null;
        }
        kills.removeIf(k -> now - k.t0Ms() >= lifeMs(k));
        SNAP.addAll(kills);
        return SNAP;
    }

    // ================= TACZ 内建反馈抑制 =================

    /** 供渲染帧内调用（命中反馈开启期间每帧压制） */
    public static void suppressPublic() {
        suppressTacz();
    }

    private static Field fHit, fKill, fHead, fKaTs, fKaAmt;
    private static boolean reflectTried = false;

    /**
     * 真禁用 TACZ 内建命中反馈：清 RenderCrosshairEvent 的命中/击杀/爆头时间戳
     * （renderHitMarker 只在"距今 ≤300ms"时绘制，清成历史值即不绘），
     * 同时清 KillAmountOverlay 的击杀计数时间戳与计数。
     * 每帧在 TACZ 自己的 RenderGuiOverlayEvent 处理器之前执行
     * （TACZ 处理器声明 receiveCanceled=true，取消事件拦不住它，只能清时间戳）。
     */
    private static void suppressTacz() {
        if (!DRConfig.SUPPRESS_TACZ_HITMARKER.get()) return;
        if (!reflectTried) {
            reflectTried = true;
            try {
                Class<?> rc = Class.forName("com.tacz.guns.client.event.RenderCrosshairEvent");
                fHit = rc.getDeclaredField("hitTimestamp");
                fKill = rc.getDeclaredField("killTimestamp");
                fHead = rc.getDeclaredField("headShotTimestamp");
                fHit.setAccessible(true);
                fKill.setAccessible(true);
                fHead.setAccessible(true);
            } catch (Throwable t) {
                TaczDynamicReticle.LOGGER.info("[TDR] TACZ hitmarker suppression unavailable: {}", t.toString());
                fHit = null;
            }
            try {
                Class<?> ka = Class.forName("com.tacz.guns.client.gui.overlay.KillAmountOverlay");
                fKaTs = ka.getDeclaredField("killTimestamp");
                fKaAmt = ka.getDeclaredField("killAmount");
                fKaTs.setAccessible(true);
                fKaAmt.setAccessible(true);
            } catch (Throwable t) {
                fKaTs = null;
            }
            if (fHit != null) TaczDynamicReticle.LOGGER.info("[TDR] TACZ built-in hitmarker suppression active");
        }
        if (fHit == null) return;
        try {
            long past = System.currentTimeMillis() - 10_000L;   // 远早于 300ms 展示窗，且不溢出
            fHit.setLong(null, past);
            fKill.setLong(null, past);
            fHead.setLong(null, past);
            if (fKaTs != null) {
                fKaTs.setLong(null, past);
                fKaAmt.setInt(null, 0);
            }
        } catch (Throwable ignored) {
        }
    }
}
