package com.goblin616.tdr.client;

import com.goblin616.tdr.TaczDynamicReticle;
import com.goblin616.tdr.config.DRConfig;
import com.goblin616.tdr.config.HitmarkerMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.Random;

/**
 * BF6 命中音效：命中（两种变体随机）/ 爆头 / 击杀 / 爆头击杀。
 * 仅在「命中反馈 = BF6 模式 + 音效开关打开」时发声；矢量模式完全静音（保持原版手感）。
 *
 * 延迟 55ms 播放（与参考实现一致）：单发致死会同时触发「命中」与「击杀」两个事件，
 * 用同一时刻的待播槽覆盖即可保证只响击杀音，不会叠成双响。
 *
 * 音频资源来自 Battlefield 6 Hitmarkers 素材，已转 44.1kHz 单声道 OGG。
 */
public final class TdrSounds {

    private static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, TaczDynamicReticle.MODID);

    public static final RegistryObject<SoundEvent> BF6_HIT = reg("bf6_hit");
    public static final RegistryObject<SoundEvent> BF6_HEAD = reg("bf6_head");
    public static final RegistryObject<SoundEvent> BF6_KILL = reg("bf6_kill");
    public static final RegistryObject<SoundEvent> BF6_KILL_HEAD = reg("bf6_kill_head");

    private static final Random RAND = new Random();
    private static final long DELAY_NANO = 55_000_000L;

    /** 待播槽：任意时刻最多一个（后到者覆盖先到者） */
    private record Pending(boolean kill, boolean head, long dueNano) {}
    private static volatile Pending pending = null;

    private TdrSounds() {}

    private static RegistryObject<SoundEvent> reg(String name) {
        return SOUNDS.register(name,
                () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(TaczDynamicReticle.MODID, name)));
    }

    /** 由主类在构造时挂到 mod 事件总线 */
    public static void registerAll(IEventBus modBus) {
        SOUNDS.register(modBus);
    }

    private static boolean armed() {
        return DRConfig.HITMARKER_ENABLED.get()
                && DRConfig.HIT_MODE.get() == HitmarkerMode.BF6
                && DRConfig.BF6_SOUND_ENABLED.get()
                && DRConfig.BF6_SOUND_VOLUME.get() > 0.0;
    }

    /** 命中（含爆头）：延迟排队，若窗口内发生击杀则被击杀音覆盖 */
    public static void queueHit(boolean head) {
        if (!armed()) return;
        Pending p = pending;
        if (p != null && p.kill()) return;   // 已有击杀音待播，不要被普通命中顶掉
        pending = new Pending(false, head, System.nanoTime() + DELAY_NANO);
    }

    /** 击杀（含爆头击杀）：立即覆盖任何待播的命中音 */
    public static void queueKill(boolean head) {
        if (!armed()) return;
        pending = new Pending(true, head, System.nanoTime() + DELAY_NANO);
    }

    /** 每帧调用（渲染层），把到期的待播音效放出来 */
    public static void pump() {
        Pending p = pending;
        if (p == null) return;
        long now = System.nanoTime();
        if (now < p.dueNano()) return;
        pending = null;
        if (now - p.dueNano() > 500_000_000L) return;   // 超过 0.5s 的陈旧排队直接丢弃
        if (!armed()) return;
        RegistryObject<SoundEvent> holder =
                p.kill() ? (p.head() ? BF6_KILL_HEAD : BF6_KILL)
                         : (p.head() ? BF6_HEAD : BF6_HIT);
        play(holder);
    }

    private static void play(RegistryObject<SoundEvent> holder) {
        if (!holder.isPresent()) return;
        float vol = DRConfig.BF6_SOUND_VOLUME.get().floatValue() / 100f;
        if (vol <= 0.001f) return;
        float jitter = DRConfig.BF6_SOUND_PITCH_JITTER.get().floatValue();
        float pitch = 1f + (float) ((RAND.nextDouble() * 2.0 - 1.0) * jitter);
        try {
            Minecraft.getInstance().getSoundManager().play(
                    SimpleSoundInstance.forUI(holder.get(), vol, Math.max(0.1f, pitch)));
        } catch (Throwable ignored) {
            // 音频设备异常不应影响命中反馈本身
        }
    }
}
