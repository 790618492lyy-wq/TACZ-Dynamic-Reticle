package com.goblin616.tdr.client;

import com.goblin616.tdr.TaczDynamicReticle;
import com.goblin616.tdr.config.DRConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * 动态准星渲染核心（v1.0.8）。
 *
 * 间距公式（基线锚定，数据全部来自 TACZ）：
 *   gap = 固定间距 + move_gain×shaped(该枪STAND基线)   ← 静止显示锚，恒定
 *               + (norm−1)×spread_gain×shaped(基线)   ← 移动扩张（norm=散射倍率）
 *               + 开火脉冲 px                          ← 弹簧弹跳，节奏匹配射速
 * 动画：
 *   - 平滑：指数缓出（无过冲弹动）；切枪/状态变化全程连续
 *   - 图元通道：上/下/左/右线、括号弧、圆环、中心点各自淡入淡出
 *   - 跑打坍缩：散射倍率超统一阈值 → 外线边扩大边淡出，只留中心点（静止恒不触发）
 *   - 瞄准：按该枪 aim_time 缩放时长，先聚拢到中心点再淡出
 * 渲染：
 *   - SDF 胶囊着色器抗锯齿（fwidth 羽化，1px 渐变边缘；亚像素线宽连续可调）
 *   - 所有尺寸为物理像素（÷GUI 缩放），不随『界面大小』变化
 *   - shader 加载失败自动回退旧平面填充（不崩溃）
 */
public class ReticleRenderer implements IGuiOverlay {

    // 图元通道
    private static final int TOP = 0, BOTTOM = 1, LEFT = 2, RIGHT = 3,
            BRACKETS = 4, CIRCLE = 5, DOT = 6, LAYER_COUNT = 7;

    private static final float[] alpha = new float[LAYER_COUNT];
    private static final float[] alphaPrev = new float[LAYER_COUNT];
    private static float gapS = 0f;      // 平滑后的间距（物理像素）
    private static float lenS = 13f;     // 平滑后的外线长（物理像素）
    private static float collapseA = 0f; // 坍缩淡出进度 0..1
    private static float collapseHold = 0f; // 坍缩最短保持时间（秒，防阈值抖动抽搐）
    private static final InspectVisibility INSPECT = new InspectVisibility();
    private static float reloadA = 1f;       // 换弹淡出系数（仅外线）
    private static boolean wasPoseFresh = false;  // 上一帧枪口捕获是否有效（恢复边沿=掏枪）
    private static Player previousPlayer;
    private static ResourceLocation previousGunId;
    private static int previousSlot = -1;
    private static float sneakProgress;     // 潜行最低间距的过渡进度
    private static float aimP = 0f;      // 瞄准动画进度 0..1（按枪 aim_time 缩放）
    private static boolean initialized = false;
    private static float muzzleX = 0f;   // 枪管惯性偏移（GUI 像素，x右y下）
    private static float muzzleY = 0f;
    private static final float[] MO = new float[2];
    private static final float[] CORR = new float[2];
    private static final float[] PROJ = new float[2];
    private static int diagTick = 0;
    private static volatile boolean BATCH_ERR_LOGGED = false;  // 批量构建异常只报一次

    @Override
    public void render(ForgeGui gui, GuiGraphics graphics, float partialTick,
                       int screenWidth, int screenHeight) {
        if (!DRConfig.ENABLED.get()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui) return;

        Player player = mc.player;
        SpreadReader.ReticleSource src = SpreadReader.resolve(player);
        float dt = Math.min(mc.getDeltaFrameTime() * 0.05f, 0.1f);

        // 枪种相同也可能是换枪：比较槽位、枪械 ID 和 TACZ 的本地换枪事件。
        int selectedSlot = player == null ? -1 : player.getInventory().selected;
        ResourceLocation gunId = src == null ? null : src.gunId();
        boolean drewGun = SpreadReader.consumeGunDraw();
        boolean switched = drewGun || player != previousPlayer || selectedSlot != previousSlot
                || !Objects.equals(gunId, previousGunId);
        previousPlayer = player;
        previousSlot = selectedSlot;
        previousGunId = gunId;
        boolean fired = SpreadReader.consumeFired();
        INSPECT.update(src != null, switched || fired, inspectKeyDown(), DRConfig.HIDE_ON_INSPECT.get(),
                DRConfig.INSPECT_DURATION.get().floatValue(), dt);
        ReticleHooks.setInspecting(INSPECT.hidden);
        if (INSPECT.remaining > 0f) MuzzlePose.markDraw();
        float sneakTarget = player != null && player.isShiftKeyDown() ? 1f : 0f;
        sneakProgress = src == null || switched ? sneakTarget
                : ease(sneakProgress, sneakTarget, DRConfig.SMOOTHING.get().floatValue(), dt);

        // ── 枪管激光跟随：中心点 = 屏幕中心 + 枪口射线投影偏移（与模型同源）──
        // 主路径：MuzzleRay 从枪模 muzzle 节点链重建 view 空间指向并透视投影；
        // 校正：PneumaBridge 弹道角与模型角之差（弹道=激光所指）；空手/无模型时回落到 0。
        float[] mo = MO;
        mo[0] = 0f; mo[1] = 0f;
        // 跟随来源优先级：装了 pneuma → 用其弹道角（含惯性，最准）；否则用 TACZ 渲染捕获
        // + 按来源加权（FollowTracker 高级分解）。两者都要求 FOLLOW_BARREL 开启。
        double fovDeg = 70.0;
        try {
            Integer fv = mc.options.fov().get();
            if (fv != null && fv > 30) fovDeg = fv;
        } catch (Throwable ignored) { }
        if (src != null && DRConfig.FOLLOW_BARREL.get()) {
            if (MuzzleRay.available()) {
                // pneuma 路径：通用增益（高级模式暂沿用通用值，pneuma 已含弹道物理）
                float gain = DRConfig.FOLLOW_GENERIC_GAIN.get().floatValue() / 100f;  // 百分比语义
                float[] so = MuzzleRay.shotOffsetDeg();
                if (gain > 0f && so != null) {
                    float[] pr = PROJ;
                    MuzzleRay.project(pr, so[0], so[1], screenHeight, fovDeg, false);
                    mo[0] = pr[0] * gain;
                    mo[1] = pr[1] * gain;
                }
            } else if (MuzzlePose.fresh()) {
                // 捕获恢复边沿（掏枪/切枪/收枪后再取出）：重启姿态跟随窗口
                if (!wasPoseFresh) MuzzlePose.markDraw();
                wasPoseFresh = true;
                float[] off = (DRConfig.FOLLOW_MODE_ADVANCED.get())
                        ? FollowTracker.tick(screenHeight, fovDeg, mc, src.type(), src.reloading())
                        : FollowTracker.genericTick(screenHeight, fovDeg, mc);
                mo[0] = off[0];
                mo[1] = off[1];
            } else {
                wasPoseFresh = false;
            }
        } else {
            wasPoseFresh = false;
        }
        // 轻量平滑（240/s 基本即时，仅抑制逐帧毛刺；枪管物理惯性由模型自身提供）
        if (src != null && DRConfig.FOLLOW_BARREL.get() && (++diagTick % 200 == 0)) {
            float[] dbg = MuzzleRay.shotOffsetDeg();
            TaczDynamicReticle.LOGGER.info(
                    "[TDR-DIAG] avail={} shotOff={} mo=({},{}) muzzle=({},{}) gain={} ads={} | pose state={} raw=({},{}) move={} ang={} gain={}",
                    MuzzleRay.available(),
                    dbg == null ? "null" : ("(" + (int) (dbg[0] * 100) / 100.0f + "," + (int) (dbg[1] * 100) / 100.0f + ")"),
                    mo[0], mo[1], muzzleX, muzzleY,
                    DRConfig.FOLLOW_GENERIC_GAIN.get(), src.aimProgress(),
                    FollowTracker.dbgState, FollowTracker.dbgYaw, FollowTracker.dbgPitch,
                    FollowTracker.dbgMove, FollowTracker.dbgAng,
                    FollowTracker.dbgGain);
        }
        muzzleX = ease(muzzleX, mo[0], 90f, dt);
        muzzleY = ease(muzzleY, mo[1], 90f, dt);
        if (Math.abs(muzzleX) < 0.02f && Math.abs(muzzleY) < 0.02f
                && Math.abs(mo[0]) < 0.02f && Math.abs(mo[1]) < 0.02f) {
            muzzleX = 0f; muzzleY = 0f;
        }
        // 用户配置的准星中心偏移（物理像素 → GUI 像素）；无论是否开启枪口跟随都生效
        float gsCenter = (float) mc.getWindow().getGuiScale();
        if (gsCenter <= 0f) gsCenter = 1f;
        final float uOffX = DRConfig.CENTER_OFFSET_X.get().floatValue() / gsCenter;
        final float uOffY = DRConfig.CENTER_OFFSET_Y.get().floatValue() / gsCenter;
        final float bcx = screenWidth / 2f + muzzleX + uOffX;
        final float bcy = screenHeight / 2f + muzzleY + uOffY;
        HitMarkerState.curAnchorX = muzzleX + uOffX;
        HitMarkerState.curAnchorY = muzzleY + uOffY;
        HitMarkerState.curGap = 0f;

        if (src == null) {
            // 非枪械状态：命中反馈照常（空手/近战兜底事件驱动），中心点按配置
            float gs0 = (float) mc.getWindow().getGuiScale();
            if (gs0 <= 0f) gs0 = 1f;
            final float gxo = DRConfig.CENTER_OFFSET_X.get().floatValue() / gs0;
            final float gyo = DRConfig.CENTER_OFFSET_Y.get().floatValue() / gs0;
            drawHitMarkers(graphics, gs0, screenWidth / 2f + gxo, screenHeight / 2f + gyo, 0f);
            if (DRConfig.NON_GUN_CENTER_DOT.get()) {
                drawBareDot(graphics, gs0, screenWidth / 2f + gxo, screenHeight / 2f + gyo);
            }
            return;
        }

        ReticleStyle style = DRConfig.styleForType(src.type());

        // 换枪不沿用上一把的换弹淡出；当前武器的 ADS / 换弹规则仍独立生效。
        boolean hideLines = DRConfig.HIDE_LINES_ON_RELOAD.get() && src.reloading();
        reloadA = (fired || switched) ? 1f : ease(reloadA, hideLines ? 0f : 1f, 9f, dt);

        // ── 瞄准动画：时间=该枪 aim_time×anim_scale；前 60% 聚拢、后 40% 淡出 ──
        float rawAim = DRConfig.AIM_FADE_OUT.get() ? src.aimProgress() : 0f;
        double aimTime = Math.max(0.05, src.aimTime());
        if (switched) aimP = Math.min(aimP, rawAim); // 不把上一把枪已经收拢的准星带到新枪上
        aimP = ease(aimP, rawAim, (float) (2.0 / aimTime) * DRConfig.AIM_ANIM_SCALE.get().floatValue(), dt);
        aimP = Mth.clamp(aimP, 0f, 1f);
        float aimFade = 1f - smooth01((aimP - 0.6f) / 0.4f);
        if (aimFade <= 0.02f) {
            // 瞄满：准星本体隐藏；命中反馈仍有效，且(Pneuma)瞄准时也有惯性 → 锚=枪管中心
            float gs2 = (float) mc.getWindow().getGuiScale();
            if (gs2 <= 0f) gs2 = 1f;
            drawHitMarkers(graphics, gs2, bcx, bcy, 0f);
            return;
        }

        float pulse = (style == ReticleStyle.CIRCLE) ? 0f
                : SpreadReader.updateAndGetPulse(dt) * DRConfig.PULSE_MULT.get().floatValue();
        float targetGap;
        if (style == ReticleStyle.CIRCLE) {
            targetGap = (float) DRConfig.gapForType(src.type()); // 重型武器：静态准星
        } else {
            targetGap = computeTarget(src, pulse);
        }
        targetGap *= aimGapScale(aimP);
        float targetLen = (float) DRConfig.lineLengthForType(src.type()) * (1f - 0.6f * aimP);

        if (!initialized) {
            gapS = targetGap;
            lenS = targetLen;
            collapseA = 0f;
            collapseHold = 0f;
            float[] t = new float[LAYER_COUNT];
            layerTargets(style, t);
            for (int i = 0; i < LAYER_COUNT; i++) { alpha[i] = t[i]; alphaPrev[i] = t[i]; }
            initialized = true;
        } else {
            float smooth = DRConfig.SMOOTHING.get().floatValue();
            gapS = ease(gapS, targetGap, smooth, dt);
            lenS = ease(lenS, targetLen, smooth, dt);
            float[] targets = new float[LAYER_COUNT];
            layerTargets(style, targets);
            float fade = DRConfig.LAYER_FADE.get().floatValue();
            for (int i = 0; i < LAYER_COUNT; i++) {
                alphaPrev[i] = alpha[i];
                alpha[i] = ease(alpha[i], targets[i], fade, dt);
                if (alpha[i] > 0.999f) alpha[i] = 1f;
            }
            // 跑打坍缩（带迟滞 + 最短触发时间 + 独立开关）：阈值附近来回抖动不再抽搐
            double ct = DRConfig.COLLAPSE_THRESHOLD.get();
            boolean collapseOn = DRConfig.COLLAPSE_ENABLED.get() && ct > 0;
            if (!collapseOn) {
                collapseHold = 0f;
            }
            float normF = (float) normOf(src);
            boolean wasActive = collapseHold > 0f || collapseA > 0.01f;
            // 上升阈值 = ct，下降阈值 = ct-0.08（回差）；进入后至少保持 0.45s
            float onTh = (float) ct;
            float offTh = (float) Math.max(ct - 0.08, 1.01);
            boolean inCollapse = wasActive ? normF > offTh : normF > onTh;
            collapseHold = inCollapse ? Math.min(collapseHold + dt, 10f)
                                      : Math.max(0f, collapseHold - dt * 2.5f);
            // 触发后保持期内即使 norm 回落也不退出
            boolean wantCollapse = collapseOn && (inCollapse || collapseHold > 0f);
            float want = !wantCollapse ? 0f
                    : Mth.clamp((normF - onTh) / (onTh * 0.35f) + 0.5f, 0.6f, 1f);
            collapseA = ease(collapseA, want, DRConfig.COLLAPSE_SPEED.get().floatValue(), dt);
        }

        float gs = (float) mc.getWindow().getGuiScale();
        if (gs <= 0f) gs = 1f;
        float renderedGap = drawLayers(graphics, style, gs, aimFade, INSPECT.alpha, reloadA, bcx, bcy);
        // 命中反馈按配置读实际绘制间距，而不是低散射时可能过小的动画值。
        HitMarkerState.curGap = renderedGap;
        drawHitMarkers(graphics, gs, bcx, bcy, renderedGap);
    }

    /** 非枪械状态：仅中心点圆盘（含可选描边盘），不画任何外线 */
    private static void drawBareDot(GuiGraphics g, float gs, float cx, float cy) {
        OUTLINE_DISCS.clear();
        LINE_DISCS.clear();
        if (!DRConfig.SHOW_CENTER_DOT.get()) return;
        float u = 1f / gs;
        // 空手中心点恒在屏幕正中心
        float ot = DRConfig.SHOW_OUTLINE.get() ? DRConfig.OUTLINE_THICKNESS.get().floatValue() * u : 0f;
        float dotR = DRConfig.CENTER_DOT_RADIUS.get().floatValue() * u;
        int baseColor = DRConfig.RETICLE_COLOR.get();
        int baseOutline = DRConfig.OUTLINE_COLOR.get();
        if (ot > 0) {
            OUTLINE_DISCS.add(new DiscEl(cx, cy, dotR + Math.max(0.3f, ot * 0.55f), baseOutline));
        }
        LINE_DISCS.add(new DiscEl(cx, cy, dotR, (0xFF << 24) | (baseColor & 0xFFFFFF)));
        PoseStack pose = g.pose();
        g.drawManaged(() -> {
            flushDiscs(pose, OUTLINE_DISCS);
            flushDiscs(pose, LINE_DISCS);
        });
    }

    /** 指数平滑：帧率无关且数学上无过冲 */
    private static float ease(float value, float target, float k, float dt) {
        return value + (target - value) * (1f - (float) Math.exp(-k * dt));
    }

    private static boolean inspectKeyDown() {
        try {
            return com.tacz.guns.client.input.InspectKey.INSPECT_KEY.isDown();
        } catch (LinkageError ignored) {
            return false; // 某些 TACZ 版本没有这个客户端字段；不要中断 HUD。
        }
    }

    static final class InspectVisibility {
        float alpha = 1f;
        float remaining;
        boolean hidden;
        private boolean wasDown;

        void update(boolean hasGun, boolean interrupted, boolean down, boolean hideWhileInspecting,
                    float duration, float dt) {
            boolean pressed = down && !wasDown;
            wasDown = down; // 切枪时也记住按键；按住检视键不会让新枪立刻隐藏。
            if (!hasGun || interrupted) {
                alpha = 1f;
                remaining = 0f;
                hidden = false;
                return;
            }
            if (pressed) remaining = duration;
            remaining = Math.max(0f, remaining - dt);
            hidden = hideWhileInspecting && remaining > 0f;
            alpha = ease(alpha, hidden ? 0f : 1f, 7f, dt);
        }
    }

    /** smoothstep 缓和，输入越界自动钳制 */
    private static float smooth01(float x) {
        x = Mth.clamp(x, 0f, 1f);
        return x * x * (3f - 2f * x);
    }

    /** 散射倍率 norm = 当前散射 ÷ 该枪站射基线。静止=1.0 */
    private static double normOf(SpreadReader.ReticleSource src) {
        double base = Math.max(0.001, src.standBase());
        return src.inaccuracy() / base;
    }

    private static float computeTarget(SpreadReader.ReticleSource src, float pulse) {
        double fixed = DRConfig.gapForType(src.type());
        double e = DRConfig.CURVE_EXPONENT.get();
        double ref = DRConfig.CURVE_REFERENCE.get();
        double base = Math.max(0.001, src.standBase());
        double curveBase = DRConfig.shaped(base, ref, e);
        double norm = normOf(src);

        double anchor = fixed + DRConfig.MOVE_GAIN.get() * curveBase;
        double expand = Math.max(0.0, norm - 1.0) * DRConfig.SPREAD_GAIN.get() * curveBase;
        return (float) (anchor + expand) + pulse;
    }

    private static void layerTargets(ReticleStyle style, float[] out) {
        boolean cross = style == ReticleStyle.CROSS || style == ReticleStyle.CROSS_NO_TOP;
        Arrays.fill(out, 0f);
        out[TOP] = style == ReticleStyle.CROSS ? 1f : 0f;
        out[BOTTOM] = cross ? 1f : 0f;
        out[LEFT] = cross ? 1f : 0f;
        out[RIGHT] = cross ? 1f : 0f;
        out[BRACKETS] = style == ReticleStyle.BRACKETS ? 1f : 0f;
        out[CIRCLE] = style == ReticleStyle.CIRCLE ? 1f : 0f;
        out[DOT] = (style == ReticleStyle.CIRCLE || !DRConfig.SHOW_CENTER_DOT.get()) ? 0f : 1f;
    }

    // ================= 绘制 =================

    private static float drawLayers(GuiGraphics g, ReticleStyle style, float gs, float aimFade,
                                    float globalA, float lineA, float cx, float cy) {
        OUTLINE_ELEMS.clear();
        LINE_ELEMS.clear();
        OUTLINE_DISCS.clear();
        LINE_DISCS.clear();

        float u = 1f / gs;
        float thicknessPx = DRConfig.LINE_THICKNESS.get().floatValue();
        float outlinePx = DRConfig.SHOW_OUTLINE.get() ? DRConfig.OUTLINE_THICKNESS.get().floatValue() : 0f;
        boolean showDot = style != ReticleStyle.CIRCLE && DRConfig.SHOW_CENTER_DOT.get();
        float dotRadiusPx = showDot
                ? DRConfig.CENTER_DOT_RADIUS.get().floatValue() * (1f - 0.5f * aimP) : 0f;
        boolean hasBars = style == ReticleStyle.CROSS || style == ReticleStyle.CROSS_NO_TOP
                || alpha[BOTTOM] > 0.02f; // 其他样式切入时，旧外线可能仍在淡出
        float geometryFloor = minimumGapPx(thicknessPx, outlinePx, dotRadiusPx, hasBars);
        // 重型武器保持静态圆环；其他样式仅在计算出的间距不够时才用姿态下限。
        float gapPx = style == ReticleStyle.CIRCLE ? Math.max(gapS, geometryFloor)
                : visualGapPx(gapS, geometryFloor, DRConfig.MIN_GAP_STANDING.get().floatValue(),
                        DRConfig.MIN_GAP_SNEAKING.get().floatValue(), sneakProgress, aimP);
        float t = thicknessPx * u;
        float ot = outlinePx * u;
        float outlinePad = outlineRadius(outlinePx) * u;
        float r = gapPx * u;
        float len = lenS * u;
        float expand = DRConfig.EXIT_EXPAND.get().floatValue() * u;
        int baseColor = DRConfig.RETICLE_COLOR.get();
        int baseOutline = DRConfig.OUTLINE_COLOR.get();

        drawBar(TOP, cx, cy, r, len, t, ot, outlinePad, baseColor, baseOutline, aimFade * globalA * lineA, expand, 0f, -1f);
        drawBar(BOTTOM, cx, cy, r, len, t, ot, outlinePad, baseColor, baseOutline, aimFade * globalA * lineA, expand, 0f, 1f);
        drawBar(LEFT, cx, cy, r, len, t, ot, outlinePad, baseColor, baseOutline, aimFade * globalA * lineA, expand, -1f, 0f);
        drawBar(RIGHT, cx, cy, r, len, t, ot, outlinePad, baseColor, baseOutline, aimFade * globalA * lineA, expand, 1f, 0f);

        drawLayer(BRACKETS, aimFade * globalA * lineA, expand, a -> {
            float bracketR = Math.max(1f, r + len * 0.5f + a.retreat());
            float arcRad = (float) (Math.PI / 180.0 * DRConfig.BRACKET_ARC_DEG.get());
            int line = applyAlpha(baseColor, a.alpha());
            int outline = applyAlphaRaw(baseOutline, a.alpha());
            addArc(cx, cy, bracketR, arcRad, 0f, t, outlinePad, line, outline);
            addArc(cx, cy, bracketR, arcRad, 90f, t, outlinePad, line, outline);
            addArc(cx, cy, bracketR, arcRad, 180f, t, outlinePad, line, outline);
            addArc(cx, cy, bracketR, arcRad, 270f, t, outlinePad, line, outline);
        });

        drawLayer(CIRCLE, aimFade * globalA * lineA, expand, a -> {
            int line = applyAlpha(baseColor, a.alpha());
            int outline = applyAlphaRaw(baseOutline, a.alpha());
            addArc(cx, cy, r + a.retreat(), (float) (Math.PI * 2), 0f, t, outlinePad, line, outline);
        });

        if (showDot && alpha[DOT] > 0.02f) {
            float a = alpha[DOT] * aimFade * globalA;
            if (a > 0.02f) {
                float dotR = dotRadiusPx * u;
                if (ot > 0) OUTLINE_DISCS.add(new DiscEl(cx, cy, dotR + outlineRadius(outlinePx) * u, applyAlphaRaw(baseOutline, a)));
                LINE_DISCS.add(new DiscEl(cx, cy, dotR, applyAlpha(baseColor, a)));
            }
        }

        PoseStack pose = g.pose();
        g.drawManaged(() -> {
            flushQuads(pose, OUTLINE_ELEMS);
            flushDiscs(pose, OUTLINE_DISCS);
            flushQuads(pose, LINE_ELEMS);
            flushDiscs(pose, LINE_DISCS);
        });
        return gapPx;
    }

    /** 以姿态下限保底，开镜时与原间距同速收拢，并继续保留防重叠的几何下限。 */
    static float visualGapPx(float calculatedGap, float geometryFloor, float standingFloor,
                             float sneakingFloor, float sneakProgress, float aimProgress) {
        float stanceFloor = Mth.lerp(sneakProgress, standingFloor, Math.min(standingFloor, sneakingFloor));
        return Math.max(calculatedGap, Math.max(geometryFloor, stanceFloor * aimGapScale(aimProgress)));
    }

    private static float aimGapScale(float aimProgress) {
        return 1f - 0.92f * aimProgress;
    }

    /** 保底只限制绘制间距，不改散射曲线或开火脉冲。单位为物理像素。 */
    static float minimumGapPx(float thickness, float outline, float dotRadius, boolean hasBars) {
        float padding = outlineRadius(outline);
        float capRadius = thickness * 0.5f + padding;
        float capExtension = hasBars ? outline * 0.35f : 0f;
        float dotEdge = dotRadius > 0f ? dotRadius + padding : 0f;
        // 垂直两条线的端帽圆心相距 sqrt(2) × gap；有中心点时还要避开其外缘。
        float separation = hasBars ? (float) Math.sqrt(2.0) * capRadius : capRadius;
        return capExtension + Math.max(separation, capRadius + dotEdge) + 1f;
    }

    private static float outlineRadius(float outline) {
        return outline > 0f ? Math.max(0.3f, outline * 0.55f) : 0f;
    }

    /** 命中反馈的一条杠（可带法向偏移形成爆头双杠）；dir 已含实例随机旋转 */
    private static void hitArm(float cx, float cy, float dx, float dy, double perpOff,
                               float inner, float armLen, float th, float ot,
                               int lineColor, int outlineColor) {
        float px = -dy, py = dx;
        float mx = cx + dx * (inner + armLen / 2f) + px * (float) perpOff;
        float my = cy + dy * (inner + armLen / 2f) + py * (float) perpOff;
        addCapsule(LINE_ELEMS, mx, my, dx, dy, armLen / 2f, th / 2f, lineColor);
    }

    /**
     * 命中反馈主绘制（render 主流程调用，ADS/非持枪亦生效）。
     * gapR：当前准星外线中心半径（物理像素），空手/瞄满时传 0。
     */
    private static void drawHitMarkers(GuiGraphics g, float gs, float cx, float cy, float gapR) {
        if (!DRConfig.HITMARKER_ENABLED.get()) return;
        // 只要本 MOD 命中反馈工作，就每帧压制 TACZ 内建反馈（含瞄具/非持枪状态）
        if (DRConfig.SUPPRESS_TACZ_HITMARKER.get()) HitMarkerState.suppressPublic();

        // 模式分流：BF6 贴图模式走独立渲染器（两种实现共存，互不影响）
        if (DRConfig.HIT_MODE.get() == com.goblin616.tdr.config.HitmarkerMode.BF6) {
            TdrSounds.pump();   // 每帧放出到期的 BF6 音效（延迟 55ms 以便被击杀音覆盖）
            Bf6HitMarkers.draw(g, gs, cx, cy, gapR, muzzleX, muzzleY);
            return;
        }

        float u = 1f / gs;
        float hmt = DRConfig.HIT_LINE_THICKNESS.get().floatValue() * u;
        float hmLen = DRConfig.HIT_ARM_LENGTH.get().floatValue() * u;
        float hmDg = DRConfig.HIT_DOUBLE_GAP.get().floatValue() * u;

        float hitSpread = DRConfig.HIT_SPREAD_DIST.get().floatValue() * u;
        float killSpread = DRConfig.KILL_SPREAD_DIST.get().floatValue() * u;
        long now = System.currentTimeMillis();
        float speed = DRConfig.HIT_ANIM_SPEED.get().floatValue();
        OUTLINE_ELEMS.clear();
        LINE_ELEMS.clear();
        boolean any = false;
        synchronized (HitMarkerState.LOCK) {
            final double spacingV = DRConfig.HIT_SPACING.get();
            final boolean follow = DRConfig.HIT_FOLLOW_CROSSHAIR.get();
            final boolean scaleGap = DRConfig.HIT_SCALE_WITH_GAP.get();
            int opMode;
            try { opMode = DRConfig.HIT_SPACING_OP.get(); } catch (Throwable err) { opMode = 0; }
            for (HitMarkerState.Hm hm : HitMarkerState.collectAliveLocked(now)) {
                any = true;
                // 跟随开启：锚点=当前准星中心；关闭：锚点=出生瞬间冻结中心（原地播放至消失）
                float acx = cx, acy = cy, gapForBase = gapR;
                if (!follow) {
                    // cx 已含“当前”枪口+中心偏移；冻结语义 = 用出生时刻的锚点替换当前锚点
                    float curOffX = DRConfig.CENTER_OFFSET_X.get().floatValue() * u;
                    float curOffY = DRConfig.CENTER_OFFSET_Y.get().floatValue() * u;
                    acx = cx - muzzleX - curOffX + hm.anchorX();
                    acy = cy - muzzleY - curOffY + hm.anchorY();
                    gapForBase = hm.anchorGap();
                }
                float baseGap;
                if (scaleGap) {
                    double b = switch (opMode) {
                        case 1 -> gapForBase - spacingV;
                        case 2 -> gapForBase * spacingV;
                        case 3 -> spacingV > 1e-6 ? gapForBase / spacingV : gapForBase;
                        default -> gapForBase + spacingV;
                    };
                    baseGap = (float) Math.max(0.0, b) * u;
                } else {
                    baseGap = (float) Math.max(0.0, spacingV) * u;
                }
                long age = now - hm.t0Ms();
                int durMs = hm.kill()
                        ? (hm.head() ? DRConfig.HEADSHOT_KILL_DURATION_MS.get() : DRConfig.KILL_DURATION_MS.get())
                        : (hm.head() ? DRConfig.HEADSHOT_DURATION_MS.get() : DRConfig.HIT_DURATION_MS.get());
                float p = Math.min(1f, age * speed / (float) durMs);
                float gm = p * (2f - p);                    // easeOutQuad 快出慢收
                float hmA = p < 0.65f ? 1f : 1f - (p - 0.65f) / 0.35f;
                int hmRgb = hm.kill() ? DRConfig.HIT_KILL_COLOR.get() : DRConfig.HIT_COLOR.get();
                int hmLine = applyAlpha(hmRgb, hmA);
                int hmOutline = 0;
                float dist = baseGap + (hm.kill() ? killSpread : hitSpread) * gm;
                double cos = Math.cos(hm.rot()), sin = Math.sin(hm.rot());
                float ecx = acx + (float) hm.ox() * u;
                float ecy = acy + (float) hm.oy() * u;
                float[][] base = {{0.7071f, 0.7071f}, {0.7071f, -0.7071f},
                        {-0.7071f, 0.7071f}, {-0.7071f, -0.7071f}};
                for (float[] d : base) {
                    float rx = (float) (d[0] * cos - d[1] * sin);
                    float ry = (float) (d[0] * sin + d[1] * cos);
                    if (hm.head()) {
                        hitArm(ecx, ecy, rx, ry, -hmDg * 0.5f, dist, hmLen, hmt, 0f, hmLine, hmOutline);
                        hitArm(ecx, ecy, rx, ry, hmDg * 0.5f, dist, hmLen, hmt, 0f, hmLine, hmOutline);
                    } else {
                        hitArm(ecx, ecy, rx, ry, 0f, dist, hmLen, hmt, 0f, hmLine, hmOutline);
                    }
                }
            }
        }
        if (!any) return;
        PoseStack pose = g.pose();
        g.drawManaged(() -> {
            flushQuads(pose, OUTLINE_ELEMS);
            flushQuads(pose, LINE_ELEMS);
        });
    }


    private record LayerArgs(float alpha, float retreat) {}
    private interface LayerBody { void draw(LayerArgs a); }

    /** 一条方向外线：退场/坍缩时按进度附加扩张 → "边扩大边消失" */
    private static void drawBar(int layer, float cx, float cy, float r, float len,
                                float t, float ot, float outlinePad, int baseColor, int baseOutline,
                                float aimFade, float expandPx, float dirX, float dirY) {
        float a = alpha[layer];
        float eff = a * (1f - collapseA);
        if (eff <= 0.02f) return;
        float off = 0f;
        if (alphaPrev[layer] > a + 1e-6f && a < 0.999f) off += (1f - a) * expandPx;
        if (collapseA > 0.001f) off += collapseA * expandPx;
        int line = applyAlpha(baseColor, eff * aimFade);
        int outline = applyAlphaRaw(baseOutline, eff * aimFade);
        addBar(cx, cy, r + off, len, t, ot, outlinePad, line, outline, dirX, dirY);
    }

    private static void drawLayer(int layer, float aimFade, float expandPx, LayerBody body) {
        float a = alpha[layer];
        float eff = a * (1f - collapseA);
        if (eff <= 0.02f) return;
        float off = 0f;
        if (alphaPrev[layer] > a + 1e-6f && a < 0.999f) off += (1f - a) * expandPx;
        if (collapseA > 0.001f) off += collapseA * expandPx;
        body.draw(new LayerArgs(eff * aimFade, off));
    }

    // ================= 几何（胶囊元数据 → SDF） =================

    private static final List<CapsuleEl> OUTLINE_ELEMS = new ArrayList<>();
    private static final List<CapsuleEl> LINE_ELEMS = new ArrayList<>();
    /** 中心点圆盘（CPU 三角扇，硬边缘但轮廓为正圆） */
    private record DiscEl(float cx, float cy, float r, int argb) {}
    private static final List<DiscEl> OUTLINE_DISCS = new ArrayList<>();
    private static final List<DiscEl> LINE_DISCS = new ArrayList<>();

    /** 胶囊：中心 + 长轴单位方向 + 半长 + 半径（=半宽）+ ARGB。halfLen=0 即圆盘 */
    private record CapsuleEl(float cx, float cy, float dx, float dy, float halfLen, float r, int argb) {}

    /** 一条外线胶囊 + 外描边胶囊（SDF 下描边=同心大圆帽胶囊，先画描边再画主线） */
    private static void addBar(float cx, float cy, float gap, float len,
                               float t, float ot, float outlinePad, int lineColor, int outlineColor,
                               float dirX, float dirY) {
        float mx = cx + (gap + len / 2f) * dirX;
        float my = cy + (gap + len / 2f) * dirY;
        if (outlinePad > 0) {
            // 描边：同心大半径胶囊（端点随圆帽同步外扩），先画描边再画主线
            addCapsule(OUTLINE_ELEMS, mx, my, dirX, dirY, len / 2f + ot * 0.35f, t / 2f + outlinePad, outlineColor);
        }
        addCapsule(LINE_ELEMS, mx, my, dirX, dirY, len / 2f, t / 2f, lineColor);
    }

    /** 弧：每段胶囊沿切线布置（SDF 羽化消除分段接缝感）；描边为同心大半径胶囊 */
    private static void addArc(float cx, float cy, float radius, float sweep, float centerAngleDeg,
                               float t, float outlinePad, int lineColor, int outlineColor) {
        double a0 = Math.toRadians(centerAngleDeg) - sweep / 2.0;
        if (outlinePad > 0) addArcSegments(OUTLINE_ELEMS, cx, cy, radius, a0, sweep, t / 2f + outlinePad, outlineColor);
        addArcSegments(LINE_ELEMS, cx, cy, radius, a0, sweep, t / 2f, lineColor);
    }

    private static void addArcSegments(List<CapsuleEl> out, float cx, float cy, float radius,
                                       double a0, double sweep, float r, int color) {
        int steps = Math.max(3, (int) Math.ceil(sweep / Math.toRadians(4.0)));
        for (int i = 0; i < steps; i++) {
            double a1 = a0 + sweep * i / steps;
            double a2 = a0 + sweep * (i + 1) / steps;
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float c2 = (float) Math.cos(a2), s2 = (float) Math.sin(a2);
            float ux = c2 - c1, uy = s2 - s1;
            float ul = Math.max(1e-4f, (float) Math.hypot(ux, uy));
            ux /= ul; uy /= ul;
            // 弦中点的单位径向 × 半径 = 胶囊中心；半长 = 半弦长（微过画消缝）
            float rr = Math.max(1e-4f, (float) Math.hypot(c1 + c2, s1 + s2) / 2f);
            float mx = cx + radius * (c1 + c2) * 0.5f / rr;
            float my = cy + radius * (s1 + s2) * 0.5f / rr;
            float half = ul * radius / 2f + r * 0.5f;
            out.add(new CapsuleEl(mx, my, ux, uy, half, r, color));
        }
    }

    private static void addCapsule(List<CapsuleEl> out, float mx, float my, float dx, float dy,
                                   float halfLen, float r, int color) {
        out.add(new CapsuleEl(mx, my, dx, dy, halfLen, r, color));
    }

    /** 圆盘提交：24 段三角扇，硬边缘、正圆轮廓 */
    private static void flushDiscs(PoseStack pose, List<DiscEl> discs) {
        if (discs.isEmpty()) return;
        PoseStack.Pose p = pose.last();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        var buf = Tesselator.getInstance().getBuilder();
        try {
            buf.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            final int seg = 24;
            for (DiscEl d : discs) {
                int c = d.argb();
                for (int i = 0; i < seg; i++) {
                    double a1 = (double) i / seg * Math.PI * 2;
                    double a2 = (double) (i + 1) / seg * Math.PI * 2;
                    buf.vertex(p.pose(), d.cx(), d.cy(), 0).color(c).endVertex();
                    buf.vertex(p.pose(), d.cx() + d.r() * (float) Math.cos(a1), d.cy() + d.r() * (float) Math.sin(a1), 0).color(c).endVertex();
                    buf.vertex(p.pose(), d.cx() + d.r() * (float) Math.cos(a2), d.cy() + d.r() * (float) Math.sin(a2), 0).color(c).endVertex();
                }
            }
            BufferUploader.drawWithShader(buf.end());
        } catch (Throwable t) {
            abortBatch(buf, t);
        } finally {
            discs.clear();
        }
    }

    /**
     * 批量构建中途出错时必须把 BufferBuilder 收尾：否则它的 building 标记会留到下一帧，
     * LevelRenderer 调 begin() 时抛 "Already building!"，直接把整个游戏崩掉。
     */
    private static void abortBatch(BufferBuilder buf, Throwable t) {
        try {
            buf.end();
        } catch (Throwable ignored) {
            // 已经不在构建状态，忽略
        }
        if (!BATCH_ERR_LOGGED) {
            BATCH_ERR_LOGGED = true;
            TaczDynamicReticle.LOGGER.error("[TDR] render batch failed", t);
        }
    }

    /**
     * 提交：胶囊 → 旋转矩形 quad（长轴方向精确贴合），uv 携带各向同性归一的像素局部坐标
     * （沿轴 ±(L+0.5)、法向 ±(r+0.5)，均 ÷ q）。优先走 SDF 着色器（真抗锯齿）；
     * shader 不可用时回退为旋转矩形平面填充（半径钳制）。
     */
    private static void flushQuads(PoseStack pose, List<CapsuleEl> elems) {
        if (elems.isEmpty()) return;
        PoseStack.Pose p = pose.last();
        boolean sdf = false; // v1.0.11 用户要求：关闭 SDF/羽化/抗锯齿路径
        if (sdf) {
            TdrShaders.bind();
        } else {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableCull();
        }
        var buf = Tesselator.getInstance().getBuilder();
        try {
            buf.begin(VertexFormat.Mode.QUADS,
                    sdf ? DefaultVertexFormat.POSITION_COLOR_TEX : DefaultVertexFormat.POSITION_COLOR);
            for (CapsuleEl raw : elems) {
                // 旋转元在轴对齐导数下无法精确还原半径：把胶囊镜像到最接近的轴向（形状等价）
                CapsuleEl e = raw;
                if (sdf && raw.dx() != raw.dy()) {
                    e = Math.abs(raw.dx()) >= Math.abs(raw.dy())
                            ? new CapsuleEl(raw.cx(), raw.cy(), raw.dx() >= 0 ? 1f : -1f, 0f, raw.halfLen(), raw.r(), raw.argb())
                            : new CapsuleEl(raw.cx(), raw.cy(), 0f, raw.dy() >= 0 ? 1f : -1f, raw.halfLen(), raw.r(), raw.argb());
                }
                float r = e.r();
                float L = e.halfLen();
                r = Math.max(r, 0.15f);              // 极细下限（≈1 物理像素）
                float pxv = -e.dy(), pyv = e.dx();
                float ex = L + r;                     // 半长轴 = 半长+半径（胶囊端头圆帽）
                float ey = r;                         // 短轴半宽 = 精确半径，无 padding
                float[] sxs = {-ex, ex, ex, -ex};
                float[] sys = {-ey, -ey, ey, ey};
                float[] xs = new float[4], ys = new float[4];
                for (int i = 0; i < 4; i++) {
                    xs[i] = e.cx() + e.dx() * sxs[i] + pxv * sys[i];
                    ys[i] = e.cy() + e.dy() * sxs[i] + pyv * sys[i];
                }
                if (sdf) {
                    // 逐轴单位归一（±1）：shader 用 fwidth(x)/fwidth(y) 还原各轴物理半宽，
                    // 胶囊物理长度/半径与轴向完全无关（短厚元 = 圆盘，无需特判）
                    float ax = 1f / Math.max(ex, 0.05f), ay = 1f / Math.max(ey, 0.05f);
                    for (int i = 0; i < 4; i++) {
                        buf.vertex(p.pose(), xs[i], ys[i], 0).color(e.argb())
                                .uv(sxs[i] * ax, sys[i] * ay).endVertex();
                    }
                } else {
                    for (int i = 0; i < 4; i++) {
                        buf.vertex(p.pose(), xs[i], ys[i], 0).color(e.argb()).endVertex();
                    }
                }
            }
            BufferUploader.drawWithShader(buf.end());
        } catch (Throwable t) {
            abortBatch(buf, t);
        } finally {
            elems.clear();
            if (sdf) {
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            }
        }
    }

    private static int applyAlpha(int rgb, float alphaScale) {
        int a = (int) (255 * Math.min(1f, Math.max(0f, alphaScale)));
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    private static int applyAlphaRaw(int argb, float alphaScale) {
        int orig = (argb >>> 24) & 0xFF;
        int a = (int) (orig * Math.min(1f, Math.max(0f, alphaScale)));
        return (a << 24) | (argb & 0xFFFFFF);
    }

    /** 原版准星抑制（持枪时取消 vanilla crosshair 层） */
    @Mod.EventBusSubscriber(modid = TaczDynamicReticle.MODID, value = Dist.CLIENT)
    public static class VanillaSuppression {
        @SubscribeEvent
        public static void onLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
            try { DRConfig.SPEC.save(); } catch (Throwable ignored) { }
        }

        @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
        public static void onRenderOverlayPre(RenderGuiOverlayEvent.Pre event) {
            if (!DRConfig.ENABLED.get()) return;
            if (!"crosshair".equals(event.getOverlay().id().getPath())) return;
            // 先于 TACZ 的处理器（其优先级更低）清其时间戳，保证本帧就不绘内建命中反馈
            if (DRConfig.HITMARKER_ENABLED.get()) HitMarkerState.suppressPublic();
            if (DRConfig.HIDE_VANILLA_CROSSHAIR.get()) event.setCanceled(true);
        }
    }
}
