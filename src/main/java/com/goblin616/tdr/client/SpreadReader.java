package com.goblin616.tdr.client;

import com.goblin616.tdr.TaczDynamicReticle;
import com.goblin616.tdr.config.DRConfig;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.event.common.GunShootEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.modifier.CacheValue;
import com.tacz.guns.client.resource.index.ClientGunIndex;
import com.tacz.guns.resource.modifier.AttachmentCacheProperty;
import com.tacz.guns.resource.modifier.custom.InaccuracyModifier;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.resource.pojo.data.gun.InaccuracyType;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;

import java.util.Map;
import java.util.Optional;

/**
 * 读取"当前装备实际产生的散射数据"：
 *  1) GunData.getInaccuracy(type) —— TACZ 依据玩家状态（站/移/潜/趴/瞄）给出的基础散布；
 *  2) 配件修正 —— AttachmentCacheProperty 中 InaccuracyModifier 缓存（加装配件后的真实值）；
 *  3) 开火脉冲 —— 订阅 GunShootEvent，每发注入向外速度、弹簧回弹（开合节奏天然匹配射速）。
 * 本类不判断玩家是否在移动——状态→散布的映射完全交给 TACZ。
 */
public class SpreadReader {

    /**
     * 解析出的当前武器准星数据。
     * standBase = 该枪 STAND 态散射基线；aimTime = 该枪举枪瞄准耗时（秒），用于匹配动画速度
     */
    public record ReticleSource(ResourceLocation gunId, String type, float inaccuracy, float aimProgress,
                                float standBase, float aimTime, boolean reloading) {}

    /** 上一帧主手武器的 TACZ 类型，用于类型切换时重置平滑状态 */
    public static String lastWeaponType = null;

    /** 客户端本地换枪事件；渲染层还会用槽位和枪械 ID 在事件前兜底。 */
    private static boolean drewGun;

    public static boolean consumeGunDraw() {
        boolean result = drewGun;
        drewGun = false;
        return result;
    }

    /** 本帧是否开火（客户端本地射击事件），渲染层读取后清零 */
    private static volatile boolean firedFlag = false;

    public static boolean consumeFired() {
        boolean v = firedFlag;
        firedFlag = false;
        return v;
    }

    // ---- 开火脉冲（每发向外速度 + 弹簧回弹，射速越快开合越密） ----
    private static float pulsePos = 0f;   // 当前脉冲位移（px）
    private static float pulseVel = 0f;   // 脉冲速度（px/s）
    private static long lastPulseNano = 0L;

    @SubscribeEvent
    public static void onGunFire(com.tacz.guns.api.event.common.GunFireEvent event) {
        if (event.getLogicalSide() != net.minecraftforge.fml.LogicalSide.CLIENT) return;
        net.minecraft.client.player.LocalPlayer lp = Minecraft.getInstance().player;
        if (lp == null || event.getShooter() != lp) return;
        // 仅打时间戳：开火短窗内的枪口偏移归因到"后坐"档百分比
        FollowTracker.onShot();
    }

    /** 掏枪/收枪事件（真事件，非每帧）：驱动姿态跟随窗口起点 */
    @SubscribeEvent
    public static void onGunDraw(com.tacz.guns.api.event.common.GunDrawEvent event) {
        if (event.getLogicalSide() != LogicalSide.CLIENT) return;
        net.minecraft.client.player.LocalPlayer lp = Minecraft.getInstance().player;
        if (lp == null || event.getEntity() != lp) return;
        drewGun = true;
        MuzzlePose.markDraw();
    }

    @SubscribeEvent
    public static void onGunShoot(GunShootEvent event) {
        if (event.getLogicalSide() != LogicalSide.CLIENT) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || event.getShooter() != player) return;
        if (!DRConfig.ENABLED.get()) return;

        firedFlag = true;
        advancePulse(nowDt());          // 先推进到开火时刻
        pulsePos = Math.min(pulsePos + DRConfig.PULSE_KICK.get().floatValue(),
                DRConfig.PULSE_MAX.get().floatValue());   // 位置型：每发瞬间弹开，弹簧负责回弹与弹跳
        lastPulseNano = System.nanoTime();
    }

    /** 每帧推进弹簧，返回当前脉冲位移（加到 gap 上） */
    public static float updateAndGetPulse(float dt) {
        advancePulse(dt);
        return pulsePos;
    }

    /** 二阶欠/临界阻尼弹簧：acc = -k·x - c·v，向 0 回弹 */
    private static void advancePulse(float dt) {
        if (dt <= 0f) return;
        float k = DRConfig.PULSE_SPRING.get().floatValue();
        float c = DRConfig.PULSE_DAMP.get().floatValue();
        float max = DRConfig.PULSE_MAX.get().floatValue();
        final float step = 1f / 240f;
        float t = 0f;
        while (t < dt) {
            float h = Math.min(step, dt - t);
            float acc = -k * pulsePos - c * pulseVel;
            pulseVel += acc * h;
            pulsePos += pulseVel * h;
            t += h;
        }
        pulsePos = Math.min(pulsePos, max);
        if (pulsePos < 0f) { pulsePos = 0f; pulseVel = 0f; }
        if (pulsePos == 0f && Math.abs(pulseVel) < 1f) pulseVel = 0f;
    }

    private static float nowDt() {
        if (lastPulseNano == 0L) return 0f;
        return Math.min((System.nanoTime() - lastPulseNano) / 1_000_000_000f, 0.1f);
    }

    public static void resetPulse() {
        pulsePos = 0f;
        pulseVel = 0f;
        lastPulseNano = 0L;
    }

    /** 解析当前主手武器（含 lrtactical 等基于 TACZ 的装备）；非枪械返回 null */
    public static ReticleSource resolve(Player player) {
        if (player == null) return null;
        ItemStack stack = player.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) return null;

        ResourceLocation gunId = gun.getGunId(stack);
        if (gunId == null) return null;

        Optional<ClientGunIndex> indexOpt;
        try {
            indexOpt = TimelessAPI.getClientGunIndex(gunId);
        } catch (Exception e) {
            return null;
        }
        if (indexOpt.isEmpty()) return null;

        ClientGunIndex index = indexOpt.get();
        GunData data = index.getGunData();
        if (data == null) return null;

        // TACZ 自带的状态→散布映射（站/移动/潜行/趴下/瞄准）
        InaccuracyType type = InaccuracyType.getInaccuracyType(player);
        float inaccuracy = data.getInaccuracy(type, 0f);
        float standBase = data.getInaccuracy(InaccuracyType.STAND, 0f);

        // 配件修正后的真实散布（消音器/握把等都会改变它）
        try {
            IGunOperator operator = IGunOperator.fromLivingEntity(player);
            AttachmentCacheProperty cacheProp = operator == null ? null : operator.getCacheProperty();
            if (cacheProp != null) {
                Object cache = cacheProp.getCache(InaccuracyModifier.ID);
                if (cache instanceof CacheValue<?> cv && cv.getValue() instanceof Map<?, ?> map) {
                    Object v = map.get(type);
                    if (v instanceof Float f) inaccuracy = f;
                    Object base = map.get(InaccuracyType.STAND);
                    if (base instanceof Float bf) standBase = bf;
                }
            }
        } catch (Throwable ignored) {
            // 配件缓存未就绪时回退到基础值，绝不因此崩溃
        }

        float progress = 0f;
        boolean reloading = false;
        try {
            IGunOperator operator = IGunOperator.fromLivingEntity(player);
            if (operator != null) {
                progress = operator.getSynAimingProgress();
                var rs = operator.getSynReloadState();
                reloading = rs != null && rs.getStateType() != null && rs.getStateType().isReloading();
            }
        } catch (Throwable ignored) {
            // 操作符未就绪时视为未瞄准
        }
        return new ReticleSource(gunId, index.getType(), inaccuracy,
                Mth.clamp(progress, 0f, 1f), standBase, data.getAimTime(), reloading);
    }
}
