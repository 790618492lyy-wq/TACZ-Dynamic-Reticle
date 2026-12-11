package com.goblin616.tdr.client;

import com.goblin616.tdr.TaczDynamicReticle;
import com.goblin616.tdr.config.DRConfig;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

/**
 * Battlefield 6 风格命中反馈（贴图模式，与原有矢量模式共存）。
 *
 * <b>动画直接移植自参考 addon</b>（参考/Battlefield 6 Hitmarkers/lua/autorun/coolhitmarker_bf6.lua），
 * 不再是"自己想的弹入"，而是逐条曲线的等价实现：
 *
 * 命中（lasthm = ct + 1）：
 *   state  = ease.InQuad(剩余比例) = r²         ← GMod InQuad 就是 t²
 *   state2 = 1 - state                          ← 缓动后的进度
 *   前段 state2 ≤ 1/3：size = min(state2·8, 1)   alpha = min(state2·30, 1)   ← 65ms 内从 0 弹到满尺寸
 *   后段 state2 > 1/3：size = min(state·4.5, 1)  alpha = max(state·5, 0) − 0.75 ← 长保持后淡出
 *   连发（上一发余命 > 90%）：size = max((state−0.8)·8, 1)，即从 1.6 倍"砸"回 1 倍
 *   几何：ls = 5 + 2·size，lo = 1.5·size（单位 = ScrW/640 ≈ 3px）
 *         → 四条臂从中心"炸开"：留白 lo 从 0 涨到 4.5 单位，方框同时长大
 *
 * 击杀（lastkhm = ct + 1，同时压制命中标记）：
 *   state2 = 已过比例（原始时间，不做 InQuad）
 *   size   = clamp(InBack((state2−0.5)·4 + 0.9) + 3, 0.5, 6)   ← 从 1.33 一路涨到 6（大爆发）
 *   alpha  = min(state2·8, 1)；state2 > 0.1 后 alpha = max((剩余 + 0.78/0.7)·3, 0) − 2
 *   几何：ls = 5 + 3·size，lo = −8 + 2·size ← 起始 lo 为负（四臂重叠在中心），再向外炸开成空心大 X
 *   基准不透明度 144/255（比命中淡，避免大 X 太扎眼）
 *
 * 贴图：128×128 画布内只有一段斜杠，靠 4 象限 UV 镜像拼成 X
 *       （左上正常 / 左下翻V / 右上翻U / 右下全翻，与 addon 的 DrawTexturedRectUV 完全一致）。
 *       画布里有大片留白，因此按各贴图实测的内容包围盒裁 UV（PIECE_*），
 *       等价于 addon"把整张画布塞进方框"的视觉效果，但臂长/留白可直接用像素调。
 *
 * 混合模式：<b>命中 = 常规 alpha 混合</b>（原样），<b>击杀 = 滤色（screen）</b>。
 *   screen 的 GL 写法是 blendFunc(ONE, ONE_MINUS_SRC_COLOR)，即 out = src + dst·(1−src)，
 *   要求 src 的 RGB 已经乘过自身 alpha（预乘）。而 MC 的 position_tex_color 着色器输出
 *   是 tex·vertexColor，不会把 tex.a 乘进 RGB，所以击杀用的两张贴图额外烘焙了一份
 *   预乘副本（hm_kill_pma / hm_killhead_pma），顶点色再写 (a,a,a,a) 完成淡出：
 *     src.rgb = tex.rgb·tex.a·a → 边缘羽化与淡出都保住了。
 *
 *   注意两点（都是踩过的坑）：
 *   1. 滤色的强度上限由顶点 alpha 决定。若把它压到 0.565（addon 给 alpha 混合用的基准），
 *      screen 只剩 56% 的推升力，观感就跟“半透明贴纸”没区别 —— 所以 kill_alpha 默认 1.0。
 *   2. 纯滤色在亮背景（雪地/天空）上几乎不可见：screen 只会把已经很亮的通道推向白。
 *      因此击杀先铺一层薄底衬（kill_base_alpha，普通 alpha），再叠滤色做发光。
 */
public final class Bf6HitMarkers {

    private static final float TEX = 128f;

    /** 顶点构建失败只报一次，避免刷屏 */
    private static volatile boolean LOGGED_ERR = false;

    /** 一张贴图 + 其内容包围盒（uv 原点 / 宽高，均为 128 画布内的像素） */
    private record Piece(ResourceLocation tex, int u, int v, int w, int h) {}

    /** 内容包围盒由脚本实测（alpha > 8 的边界） */
    private static final Piece PIECE_BASIC = new Piece(tex("hm_basic"), 45, 44, 64, 65);
    private static final Piece PIECE_HEAD = new Piece(tex("hm_head"), 39, 38, 76, 77);
    /** 击杀：直通版（普通 alpha 底衬用）/ 预乘版（滤色用），bbox 相同 */
    private static final Piece PIECE_KILL = new Piece(tex("hm_kill"), 14, 14, 77, 77);
    private static final Piece PIECE_KILL_HEAD = new Piece(tex("hm_killhead"), 10, 10, 85, 85);
    private static final Piece PIECE_KILL_PMA = new Piece(tex("hm_kill_pma"), 14, 14, 77, 77);
    private static final Piece PIECE_KILL_HEAD_PMA = new Piece(tex("hm_killhead_pma"), 10, 10, 85, 85);

    /** addon 的单位：ScrW()/640。1920 宽 ≈ 3 物理像素；再乘配置里的整体倍率 */
    private static final float UNIT_PX = 3.0f;

    /** addon 的几何常数（单位数）：方框边长 ls、内角相对中心的偏移 lo */
    private static final float HIT_LS_BASE = 5f, HIT_LS_GROW = 2f;
    private static final float HIT_LO_BASE = 0f, HIT_LO_GROW = 1.5f;
    private static final float KILL_LS_BASE = 5f, KILL_LS_GROW = 3f;
    private static final float KILL_LO_BASE = -8f, KILL_LO_GROW = 2f;

    private Bf6HitMarkers() {}

    private static ResourceLocation tex(String name) {
        return new ResourceLocation(TaczDynamicReticle.MODID, "textures/gui/bf6/" + name + ".png");
    }

    /**
     * 主绘制。调用点与矢量模式一致（渲染主流程末尾 / 瞄准淡出分支）。
     *
     * @param cx / cy     当前准星中心（GUI 像素）
     * @param gapR        当前准星外线半径（物理像素），仅在「间距跟随散射」开启时用作附加留白
     * @param muzzleX / Y 当前枪管跟随偏移（GUI 像素），用于「冻结锚点」模式下回推出生位置
     */
    static void draw(GuiGraphics g, float gs, float cx, float cy, float gapR,
                     float muzzleX, float muzzleY) {
        if (!DRConfig.HITMARKER_ENABLED.get()) return;

        final float u = 1f / gs;
        final float unit = UNIT_PX * DRConfig.BF6_SIZE.get().floatValue();
        final boolean follow = DRConfig.HIT_FOLLOW_CROSSHAIR.get();
        /** 动画速度倍率：把「已过时间」乘上去 = 整条时间轴等比压缩（存活时长在 HitMarkerState 里同步缩短） */
        final float speed = Math.max(0.05f, DRConfig.BF6_ANIM_SPEED.get().floatValue());
        final float hitMs = DRConfig.BF6_HIT_MS.get().floatValue();
        final float killMs = DRConfig.BF6_KILL_MS.get().floatValue();
        final float hitAlpha = DRConfig.BF6_HIT_ALPHA.get().floatValue();
        final float killAlpha = DRConfig.BF6_KILL_ALPHA.get().floatValue();
        final long now = System.currentTimeMillis();

        synchronized (HitMarkerState.LOCK) {
            for (HitMarkerState.Hm hm : HitMarkerState.collectAliveLocked(now)) {
                // ── 锚点：跟随准星 / 冻结在出生时刻的位置（语义与矢量模式一致）──
                float acx = cx, acy = cy;
                if (!follow) {
                    float offX = DRConfig.CENTER_OFFSET_X.get().floatValue() * u;
                    float offY = DRConfig.CENTER_OFFSET_Y.get().floatValue() * u;
                    acx = cx - muzzleX - offX + hm.anchorX();
                    acy = cy - muzzleY - offY + hm.anchorY();
                }

                // ── 时间轴（p = 原始已过比例，anim_speed 参与压缩）──
                long age = now - hm.t0Ms();
                final float dur = Math.max(1f, hm.kill() ? killMs : hitMs);
                final float p = Mth.clamp(age * speed / dur, 0f, 1f);

                float animSize, animAlpha, ls, lo;
                if (hm.kill()) {
                    animSize = killSize(p);
                    animAlpha = killAlphaCurve(p, hm.head()) * killAlpha;
                    ls = (KILL_LS_BASE + KILL_LS_GROW * animSize) * unit;
                    lo = (KILL_LO_BASE + KILL_LO_GROW * animSize) * unit;
                } else {
                    animSize = hitSize(p, hm.rapid());
                    animAlpha = hitAlphaCurve(p) * hitAlpha;
                    ls = (HIT_LS_BASE + HIT_LS_GROW * animSize) * unit;
                    lo = (HIT_LO_BASE + HIT_LO_GROW * animSize) * unit;
                }
                if (ls < 0.5f) continue;

                int a8 = (int) (255 * Mth.clamp(animAlpha, 0f, 1f));
                if (a8 <= 2) continue;
                // 命中：普通 alpha 混合，顶点色白 + alpha（完全不动）
                // 击杀：滤色（顶点色 (a,a,a,a) + 预乘贴图），必要时再垫一层薄底衬
                final boolean screen = hm.kill();
                final int argb = screen
                        ? (a8 << 24) | (a8 << 16) | (a8 << 8) | a8
                        : (a8 << 24) | 0xFFFFFF;

                final float ecx = acx + (float) hm.ox() * u;
                final float ecy = acy + (float) hm.oy() * u;
                final float lsG = ls * u, loG = lo * u;     // 物理像素 → GUI 像素
                final float rot = hm.rot();
                if (lsG < 0.5f) continue;

                if (!screen) {
                    Piece pc = hm.head() ? PIECE_HEAD : PIECE_BASIC;
                    g.drawManaged(() -> drawArms(g.pose(), pc, ecx, ecy, lsG, loG, argb, rot, false));
                    continue;
                }

                // ── 击杀：底衬（alpha，直通贴图）+ 滤色（预乘贴图）──
                // 纯滤色在亮背景（雪地/天空）上几乎不可见（screen 只会把已经很亮的通道推到白），
                // 所以先铺一层很薄的不透明底衬保证“任何环境下都看得见”，再叠滤色做发光。
                final Piece pcBase = hm.head() ? PIECE_KILL_HEAD : PIECE_KILL;
                final Piece pcGlow = hm.head() ? PIECE_KILL_HEAD_PMA : PIECE_KILL_PMA;
                final int base8 = (int) (a8 * Mth.clamp(DRConfig.BF6_KILL_BASE_ALPHA.get(), 0f, 1f));
                final int argbBase = (base8 << 24) | 0xFFFFFF;
                g.drawManaged(() -> {
                    if (base8 > 2) {
                        drawArms(g.pose(), pcBase, ecx, ecy, lsG, loG, argbBase, rot, false);
                    }
                    drawArms(g.pose(), pcGlow, ecx, ecy, lsG, loG, argb, rot, true);
                });
            }
        }
    }

    // ==================== addon 的动画曲线 ====================

    /** GMod math.ease.InQuad：t²（addon 用它缓动"剩余时间"） */
    private static float inQuad(float t) {
        return t * t;
    }

    /** GMod math.ease.InBack：t³ − t·sin(tπ)（先反向蓄力再冲出） */
    private static float inBack(float t) {
        return t * t * t - t * (float) Math.sin(t * Math.PI);
    }

    /** 命中：尺寸曲线 */
    private static float hitSize(float p, boolean rapid) {
        final float st = inQuad(1f - p);        // 缓动后的剩余
        final float s2 = 1f - st;               // 缓动后的进度
        float s = rapid ? Math.max((st - 0.8f) * 8f, 1f)   // 连发：从 1.6 倍砸回 1
                        : Math.min(s2 * 8f, 1f);           // 单发：0 → 1 弹入
        if (s2 > 1f / 3f) s = Math.min(st * 4.5f, 1f);     // 后段：保持 1，末段随剩余收缩
        return Mth.clamp(s, 0f, 6f);
    }

    /** 命中：不透明度曲线 */
    private static float hitAlphaCurve(float p) {
        final float st = inQuad(1f - p);
        final float s2 = 1f - st;
        float a = Math.min(s2 * 30f, 1f);                  // ~17ms 内拉满
        if (s2 > 1f / 3f) a = Math.max(st * 5f, 0f) - 0.75f;  // 之后线性淡出，剩余 15% 时归零
        return Mth.clamp(a, 0f, 1f);
    }

    /** 击杀：尺寸曲线（1.33 → 3 → 6 的大爆发，中段有 InBack 的回抽） */
    private static float killSize(float p) {
        return Mth.clamp(inBack((p - 0.5f) * 4f + 0.9f) + 3f, 0.5f, 6f);
    }

    /** 击杀：不透明度曲线（爆头残留更久，与 addon 的 0.78 / 0.7 常数一致） */
    private static float killAlphaCurve(float p, boolean head) {
        final float st = 1f - p;
        float a = Math.min(p * 8f, 1f);
        if (p > 0.1f) a = Math.max((st + (head ? 0.78f : 0.7f)) * 3f, 0f) - 2f;
        return Mth.clamp(a, 0f, 1f);
    }

    // ==================== 绘制 ====================

    /** 4 象限 UV 镜像 → 拼成 X；ls = 方框边长，lo = 内角到中心的距离（可为负 = 越中心） */
    private static void drawArms(PoseStack pose, Piece pc, float cx, float cy,
                                 float ls, float lo, int argb, float rot, boolean screen) {
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, pc.tex());
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.enableBlend();
        if (screen) {
            // 滤色：out = src + dst·(1−src)（src 已由预乘贴图 + 顶点 alpha 折算了透明度）
            RenderSystem.blendFuncSeparate(
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR,
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        } else {
            RenderSystem.defaultBlendFunc();
        }
        RenderSystem.disableCull();

        Matrix4f m = pose.last().pose();
        final float cos = (float) Math.cos(rot), sin = (float) Math.sin(rot);

        // 内容包围盒（画布归一坐标）
        final float fx0 = pc.u() / TEX, fx1 = (pc.u() + pc.w()) / TEX;
        final float fy0 = pc.v() / TEX, fy1 = (pc.v() + pc.h()) / TEX;

        final float[] px = new float[4], py = new float[4], pu = new float[4], pv = new float[4];

        var buf = Tesselator.getInstance().getBuilder();
        try {
            buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (int k = 0; k < 4; k++) {
                final boolean left = (k & 1) != 0;
                final boolean top = (k & 2) != 0;
                // 与 addon 完全一致：左上正常 / 左下翻V / 右上翻U / 右下全翻
                final boolean flipU = !left, flipV = !top;

                final float qx = left ? cx - lo - ls : cx + lo;
                final float qy = top ? cy - lo - ls : cy + lo;

                // 镜像后内容在方框内的归一区间（位置镜像）+ 纹理端点交换（内容镜像）
                final float ax0 = flipU ? 1f - fx1 : fx0, ax1 = flipU ? 1f - fx0 : fx1;
                final float ay0 = flipV ? 1f - fy1 : fy0, ay1 = flipV ? 1f - fy0 : fy1;
                final float x0 = qx + ax0 * ls, x1 = qx + ax1 * ls;
                final float y0 = qy + ay0 * ls, y1 = qy + ay1 * ls;
                final float uL = flipU ? fx1 : fx0, uR = flipU ? fx0 : fx1;
                final float vT = flipV ? fy1 : fy0, vB = flipV ? fy0 : fy1;

                px[0] = x0; py[0] = y0; pu[0] = uL; pv[0] = vT;
                px[1] = x1; py[1] = y0; pu[1] = uR; pv[1] = vT;
                px[2] = x1; py[2] = y1; pu[2] = uR; pv[2] = vB;
                px[3] = x0; py[3] = y1; pu[3] = uL; pv[3] = vB;

                for (int i = 0; i < 4; i++) {
                    float dx = px[i] - cx, dy = py[i] - cy;
                    float rx = cx + dx * cos - dy * sin;
                    float ry = cy + dx * sin + dy * cos;
                    // 注意：POSITION_TEX_COLOR 的元素顺序是 POSITION → UV0 → COLOR，
                    // 必须按这个顺序写。color() 在"当前元素不是 COLOR"时会静默空转
                    // （不写入也不推进），于是 uv 会写进 COLOR 槽、endVertex 报
                    // "Not filled all elements of the vertex"，并让 BufferBuilder
                    // 卡死在 building 状态 —— 下一帧 LevelRenderer 就会
                    // "Already building!" 直接把游戏崩掉。
                    buf.vertex(m, rx, ry, 0).uv(pu[i], pv[i]).color(argb).endVertex();
                }
            }
            BufferUploader.drawWithShader(buf.end());
        } catch (Throwable t) {
            // 兜底：无论如何都要把整套顶点收尾，避免 building 标记泄漏到下一帧
            try {
                buf.end();
            } catch (Throwable ignored) {
                // 已经处于非构建状态，忽略
            }
            if (!LOGGED_ERR) {
                LOGGED_ERR = true;
                TaczDynamicReticle.LOGGER.error("[TDR] BF6 hitmarker quad build failed", t);
            }
        } finally {
            // 恢复默认混合，避免滤色状态泄漏到后面的 HUD 绘制
            if (screen) RenderSystem.defaultBlendFunc();
        }
    }
}
