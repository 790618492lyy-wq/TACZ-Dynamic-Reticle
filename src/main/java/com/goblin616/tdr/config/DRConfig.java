package com.goblin616.tdr.config;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.goblin616.tdr.client.ReticleStyle;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * 全部视觉参数玩家可配置（单位：物理像素，以 1080p 为基准，不随 GUI『界面大小』变化）。
 *
 * 间距公式 v1.0.5（静态部分还原至 1.0.3 验证过的曲线模型；动态部分为混合模型）：
 *   shaped(s) = s × (s/curve_reference)^(curve_exponent−1)   （1.0.3 原曲线）
 *   dyn = move_gain×shaped(当前散射)                          ← 静态大间距来源（1.0.3 同款）
 *       + (norm−1)×spread_gain×shaped(基线)  ← 移动扩张（norm=散射倍率）
 *       + 连射热度 × heat_gain
 *   gap = fixed(类型) + dyn
 *   norm = dyn / (collapse_threshold × curve_reference)
 *   norm ≥ 1（移动/奔跑/持续射击）→ 跑打坍缩：外线边扩大边淡出，只留中心点（MW2019 行为）
 */
public class DRConfig {

    public static final ForgeConfigSpec SPEC;

    // ---- 通用绘制 ----
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    public static final ForgeConfigSpec.BooleanValue HIDE_VANILLA_CROSSHAIR;
    public static final ForgeConfigSpec.BooleanValue SHOW_CENTER_DOT;
    public static final ForgeConfigSpec.BooleanValue NON_GUN_CENTER_DOT;
    public static final ForgeConfigSpec.BooleanValue SHOW_OUTLINE;
    public static final ForgeConfigSpec.DoubleValue CENTER_DOT_RADIUS;
    public static final ForgeConfigSpec.DoubleValue LINE_LENGTH;
    public static final ForgeConfigSpec.DoubleValue LINE_LENGTH_PISTOL;
    public static final ForgeConfigSpec.DoubleValue LINE_THICKNESS;
    public static final ForgeConfigSpec.DoubleValue OUTLINE_THICKNESS;
    public static final ForgeConfigSpec.IntValue RETICLE_COLOR;
    public static final ForgeConfigSpec.IntValue OUTLINE_COLOR;

    // ---- 间距公式 ----
    public static final ForgeConfigSpec.DoubleValue CURVE_EXPONENT;
    public static final ForgeConfigSpec.DoubleValue CURVE_REFERENCE;
    public static final ForgeConfigSpec.DoubleValue MOVE_GAIN;
    public static final ForgeConfigSpec.DoubleValue SPREAD_GAIN;
    public static final ForgeConfigSpec.DoubleValue MIN_GAP_STANDING;
    public static final ForgeConfigSpec.DoubleValue MIN_GAP_SNEAKING;
    public static final ForgeConfigSpec.DoubleValue PULSE_KICK;
    public static final ForgeConfigSpec.DoubleValue PULSE_MULT;
    public static final ForgeConfigSpec.DoubleValue PULSE_SPRING;
    public static final ForgeConfigSpec.DoubleValue PULSE_DAMP;
    public static final ForgeConfigSpec.DoubleValue PULSE_MAX;
    public static final ForgeConfigSpec.DoubleValue AIM_ANIM_SCALE;

    // ---- 跑打坍缩 ----
    public static final ForgeConfigSpec.BooleanValue COLLAPSE_ENABLED;
    public static final ForgeConfigSpec.DoubleValue COLLAPSE_THRESHOLD;
    public static final ForgeConfigSpec.DoubleValue COLLAPSE_SPEED;

    // ---- 动画 ----
    public static final ForgeConfigSpec.DoubleValue SMOOTHING;
    public static final ForgeConfigSpec.DoubleValue LAYER_FADE;
    public static final ForgeConfigSpec.DoubleValue EXIT_EXPAND;

    // ---- 命中反馈 ----
    public static final ForgeConfigSpec.EnumValue<HitmarkerMode> HIT_MODE;
    public static final ForgeConfigSpec.BooleanValue HITMARKER_ENABLED;
    public static final ForgeConfigSpec.BooleanValue HIT_FOLLOW_CROSSHAIR;
    public static final ForgeConfigSpec.BooleanValue HIT_SCALE_WITH_GAP;
    public static final ForgeConfigSpec.BooleanValue SUPPRESS_TACZ_HITMARKER;
    public static final ForgeConfigSpec.IntValue HIT_DURATION_MS;
    public static final ForgeConfigSpec.IntValue HEADSHOT_DURATION_MS;
    public static final ForgeConfigSpec.IntValue KILL_DURATION_MS;
    public static final ForgeConfigSpec.IntValue HEADSHOT_KILL_DURATION_MS;
    public static final ForgeConfigSpec.IntValue HIT_COLOR;
    public static final ForgeConfigSpec.IntValue HIT_KILL_COLOR;
    public static final ForgeConfigSpec.DoubleValue HIT_ARM_LENGTH;
    public static final ForgeConfigSpec.DoubleValue HIT_LINE_THICKNESS;
    public static final ForgeConfigSpec.DoubleValue HIT_DOUBLE_GAP;
    public static final ForgeConfigSpec.DoubleValue HIT_SPREAD_DIST;
    public static final ForgeConfigSpec.DoubleValue KILL_SPREAD_DIST;
    public static final ForgeConfigSpec.IntValue KILL_MAX_ACTIVE;
    public static final ForgeConfigSpec.DoubleValue HIT_ANIM_SPEED;
    public static final ForgeConfigSpec.BooleanValue HIT_JITTER_POS;
    public static final ForgeConfigSpec.DoubleValue HIT_JITTER_POS_R;
    public static final ForgeConfigSpec.BooleanValue HIT_JITTER_ROT;
    public static final ForgeConfigSpec.DoubleValue HIT_JITTER_ROT_DEG;
    public static final ForgeConfigSpec.DoubleValue HIT_SPACING;
    public static final ForgeConfigSpec.IntValue HIT_SPACING_OP;

    // ---- 命中反馈：BF6 贴图模式 ----
    public static final ForgeConfigSpec.DoubleValue BF6_ANIM_SPEED;
    public static final ForgeConfigSpec.DoubleValue BF6_HIT_MS;
    public static final ForgeConfigSpec.DoubleValue BF6_KILL_MS;
    public static final ForgeConfigSpec.DoubleValue BF6_SIZE;
    public static final ForgeConfigSpec.DoubleValue BF6_HIT_ALPHA;
    public static final ForgeConfigSpec.DoubleValue BF6_KILL_ALPHA;
    public static final ForgeConfigSpec.DoubleValue BF6_KILL_BASE_ALPHA;
    public static final ForgeConfigSpec.DoubleValue BF6_RAPID_WINDOW_MS;
    public static final ForgeConfigSpec.BooleanValue BF6_SOUND_ENABLED;
    public static final ForgeConfigSpec.DoubleValue BF6_SOUND_VOLUME;
    public static final ForgeConfigSpec.DoubleValue BF6_SOUND_PITCH_JITTER;

    // ---- 枪管跟随（Project Pneuma 兼容）----
    public static final ForgeConfigSpec.BooleanValue FOLLOW_BARREL;
    public static final ForgeConfigSpec.DoubleValue CENTER_OFFSET_X;
    public static final ForgeConfigSpec.DoubleValue CENTER_OFFSET_Y;
    public static final ForgeConfigSpec.BooleanValue FOLLOW_MODE_ADVANCED;
    public static final ForgeConfigSpec.DoubleValue FOLLOW_GENERIC_GAIN;
    public static final ForgeConfigSpec.DoubleValue GAIN_RECOIL_RIFLE;
    public static final ForgeConfigSpec.DoubleValue GAIN_RECOIL_PISTOL;
    public static final ForgeConfigSpec.DoubleValue GAIN_RECOIL_SMG;
    public static final ForgeConfigSpec.DoubleValue GAIN_RECOIL_SHOTGUN;
    public static final ForgeConfigSpec.DoubleValue GAIN_RECOIL_SNIPER;
    public static final ForgeConfigSpec.DoubleValue GAIN_RECOIL_MG;
    public static final ForgeConfigSpec.DoubleValue GAIN_RECOIL_HEAVY;
    public static final ForgeConfigSpec.DoubleValue GAIN_MOVE;
    public static final ForgeConfigSpec.DoubleValue GAIN_LOOK;
    public static final ForgeConfigSpec.DoubleValue GAIN_POSE;
    public static final ForgeConfigSpec.DoubleValue GAIN_RELOAD;
    public static final ForgeConfigSpec.DoubleValue GAIN_IDLE;

    // ---- 行为 ----
    public static final ForgeConfigSpec.BooleanValue AIM_FADE_OUT;
    public static final ForgeConfigSpec.BooleanValue FOLLOW_CROSSHAIR;
    public static final ForgeConfigSpec.BooleanValue HIDE_ON_INSPECT;
    public static final ForgeConfigSpec.DoubleValue INSPECT_DURATION;
    public static final ForgeConfigSpec.BooleanValue HIDE_LINES_ON_RELOAD;
    public static final ForgeConfigSpec.DoubleValue BRACKET_ARC_DEG;

    // ---- 各武器类型固定间距 ----
    public static final ForgeConfigSpec.DoubleValue GAP_RIFLE;
    public static final ForgeConfigSpec.DoubleValue GAP_SMG;
    public static final ForgeConfigSpec.DoubleValue GAP_MG;
    public static final ForgeConfigSpec.DoubleValue GAP_SNIPER;
    public static final ForgeConfigSpec.DoubleValue GAP_PISTOL;
    public static final ForgeConfigSpec.DoubleValue GAP_SHOTGUN;
    public static final ForgeConfigSpec.DoubleValue GAP_HEAVY;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.comment("TACZ Dynamic Reticle - COD MW2019 style dynamic reticle",
                "所有尺寸单位为『物理像素』（以 1080p 为基准），不受游戏内『界面大小』影响。").push("reticle");
        ENABLED = b.comment("总开关（false = 不渲染，回退原版/TACZ 准星）")
                .define("enabled", true);
        HIDE_VANILLA_CROSSHAIR = b.comment("隐藏原版 Minecraft 十字准星（本 MOD 全权接管）")
                .define("hide_vanilla_crosshair", true);
        SHOW_CENTER_DOT = b.comment("是否绘制中心点（重型武器强制不画）")
                .define("show_center_dot", true);
        SHOW_OUTLINE = b.comment("是否为线条绘制外描边（半透明黑；追求极细可关闭）")
                .define("show_outline", true);
        NON_GUN_CENTER_DOT = b.comment("手持非枪械物品（近战/消耗品/投掷物/空手）时只显示中心点，不显示外线")
                .define("non_gun_center_dot", true);
        CENTER_DOT_RADIUS = b.comment("中心点半径（物理像素，实心圆形）")
                .defineInRange("center_dot_radius", 2.0, 0.1, 6.0);
        LINE_LENGTH = b.comment("外线长度（物理像素；步枪/冲锋枪/机枪/狙击枪统一）")
                .defineInRange("line_length", 13.0, 1.0, 64.0);
        LINE_LENGTH_PISTOL = b.comment("手枪外线长度（MW2019 手枪准星更短）")
                .defineInRange("line_length_pistol", 7.0, 1.0, 64.0);
        LINE_THICKNESS = b.comment("外线粗细（物理像素，越小越细；下限 0.05 ≈ 单像素部分覆盖的极细发丝线）")
                .defineInRange("line_thickness", 2.0, 0.1, 6.0);
        OUTLINE_THICKNESS = b.comment("外描边带宽（物理像素）")
                .defineInRange("outline_thickness", 0.35, 0.0, 4.0);
        RETICLE_COLOR = b.comment("准星主色（0xRRGGBB）").defineInRange("reticle_color", 0xFFFFFF, 0, 0xFFFFFF);
        OUTLINE_COLOR = b.comment("描边颜色 ARGB")
                .defineInRange("outline_color", 0x60000000, Integer.MIN_VALUE, Integer.MAX_VALUE);
        b.pop();

        b.push("spread");
        CURVE_EXPONENT = b.comment("散射曲线指数（1.0.3 同款）：1=线性；2=低散射集中、高散射拉开（默认）")
                .defineInRange("curve_exponent", 2.0, 0.3, 3.0);
        CURVE_REFERENCE = b.comment("曲线归一参考散射值（TACZ 多数步枪站射约 4.5）")
                .defineInRange("curve_reference", 4.5, 0.5, 50.0);
        MOVE_GAIN = b.comment("主增益：曲线值×此数=动态间距部分（即 1.0.3 的 spread_multiplier）")
                .defineInRange("move_gain", 9.0, 0.0, 100.0);
        SPREAD_GAIN = b.comment("移动扩张增益：(当前散射/站射基线 − 1) × 基线曲线值 × 此值，"
                + "叠加到间距上（默认 19 → 典型移动态各枪 +5~10px，全部肉眼可见）")
                .defineInRange("spread_gain", 19.0, 0.0, 60.0);
        MIN_GAP_STANDING = b.comment("站立/非潜行时动态准星的最小显示间距（物理像素；仅当正常计算值更小时生效）")
                .defineInRange("min_gap_standing", 10.0, 0.0, 40.0);
        MIN_GAP_SNEAKING = b.comment("潜行时动态准星的最小显示间距（物理像素；建议低于站立值，不改变武器散射）")
                .defineInRange("min_gap_sneaking", 7.0, 0.0, 40.0);
        PULSE_KICK = b.comment("开火脉冲：每发瞬间弹开的位移(px)，随后弹簧回弹产生开合。0=关闭开火跳动")
                .defineInRange("pulse_kick", 5.0, 0.0, 30.0);
        PULSE_MULT = b.comment("开火跳动倍率：作用于每发脉冲弹开幅度的总乘数（0~10）")
                .defineInRange("pulse_multiplier", 3.5, 0.0, 10.0);
        PULSE_SPRING = b.comment("脉冲回弹刚度（越大回弹越快、开合频率越高）")
                .defineInRange("pulse_spring", 900.0, 100.0, 4000.0);
        PULSE_DAMP = b.comment("脉冲阻尼（越大越『干脆』不反复开合；越小弹跳次数越多。16≈每次开火弹 1~2 下）")
                .defineInRange("pulse_damp", 16.0, 2.0, 80.0);
        PULSE_MAX = b.comment("脉冲位移上限（px）").defineInRange("pulse_max", 26.0, 2.0, 80.0);
        AIM_ANIM_SCALE = b.comment("瞄准动画时长倍率：准星聚拢+淡出时长 = 该枪 aim_time × 此值")
                .defineInRange("aim_anim_scale", 2.5, 0.5, 6.0);
        b.pop();

        b.push("sprint_collapse");
        COLLAPSE_ENABLED = b.comment("跑打隐藏总开关：开启后，当移动/开火使实际散射倍率超过下方阈值时，外线扩大淡出仅留中心点")
                .define("collapse_enabled", false);
        COLLAPSE_THRESHOLD = b.comment("跑打隐藏阈值（散射倍率，统一固定值）：当前散射 ÷ 该枪站射基线 "
                + "达到此倍率时外线边扩大边淡出、只留中心点。静止恒为 1.0 → 永不触发，"
                + "静止准星绝不半透明。默认 1.3：普通走路不触发；冲刺+持续开火的实际散射膨胀才会触发隐藏。0=关闭")
                .defineInRange("collapse_threshold", 1.3, 0.0, 3.0);
        COLLAPSE_SPEED = b.comment("坍缩淡入淡出速率（每秒）").defineInRange("collapse_speed", 10.0, 1.0, 30.0);
        b.pop();

        b.push("animation");
        SMOOTHING = b.comment("间距/线长平滑速率（每秒指数逼近，纯缓出无弹动；越大越快）")
                .defineInRange("smoothing", 11.0, 1.0, 40.0);
        LAYER_FADE = b.comment("切枪动画中图元淡入淡出速率（每秒）")
                .defineInRange("layer_fade", 9.0, 1.0, 30.0);
        EXIT_EXPAND = b.comment("退场外线在淡出途中的额外扩张量（物理像素；0=关闭切枪扩张效果）")
                .defineInRange("exit_expand", 16.0, 0.0, 80.0);
        b.pop();

        b.push("barrel");
        FOLLOW_BARREL = b.comment("准星中心点跟随枪管（需安装TACZ: Project Pneuma；未安装时自动无效）。开启后中心点跟随枪口惯性指向，外线与命中反馈跟随中心点；瞄准ADS时同样跟随")
                .define("follow_barrel", true);
        CENTER_OFFSET_X = b.comment("准星中心 X 轴像素偏移（叠加在枪口跟随之上；0=原位，正=向右，负=向左，不限范围）")
                .defineInRange("center_offset_x", 0.0, -1000000.0, 1000000.0);
        CENTER_OFFSET_Y = b.comment("准星中心 Y 轴像素偏移（0=原位，正=向下，负=向上，不限范围；用于补偿整合包的弹道落点差）")
                .defineInRange("center_offset_y", 0.0, -1000000.0, 1000000.0);
        FOLLOW_MODE_ADVANCED = b.comment("跟随数值模式：true=高级（按移动原因分别配权），false=通用（单一强度）")
                .define("advanced_mode", true);
        FOLLOW_GENERIC_GAIN = b.comment("通用跟随强度（百分比：100% = 准星精确落在枪口指向，即枪口任何动作准星全额照做；0~1000，>100 过冲；装了 Project Pneuma 时同样作用于弹道跟随）")
                .defineInRange("generic_gain", 100.0, 0.0, 1000.0);
        GAIN_RECOIL_RIFLE = b.comment("高级：步枪开枪后坐力跟随（%，100=准星精确落在枪口指向）").defineInRange("recoil_rifle", 100.0, 0.0, 1000.0);
        GAIN_RECOIL_PISTOL = b.comment("高级：手枪开枪后坐力跟随（%，100=准星精确落在枪口指向）")
                .defineInRange("recoil_pistol", 100.0, 0.0, 1000.0);
        GAIN_RECOIL_SMG = b.comment("高级：冲锋枪开枪后坐力跟随（%，100=准星精确落在枪口指向）").defineInRange("recoil_smg", 100.0, 0.0, 1000.0);
        GAIN_RECOIL_SHOTGUN = b.comment("高级：霰弹枪开枪后坐力跟随（%，100=准星精确落在枪口指向）").defineInRange("recoil_shotgun", 100.0, 0.0, 1000.0);
        GAIN_RECOIL_SNIPER = b.comment("高级：狙击枪开枪后坐力跟随（%，100=准星精确落在枪口指向）").defineInRange("recoil_sniper", 100.0, 0.0, 1000.0);
        GAIN_RECOIL_MG = b.comment("高级：机枪开枪后坐力跟随（%，100=准星精确落在枪口指向）").defineInRange("recoil_mg", 100.0, 0.0, 1000.0);
        GAIN_RECOIL_HEAVY = b.comment("高级：重型武器开枪后坐力跟随（%，100=准星精确落在枪口指向）").defineInRange("recoil_heavy", 100.0, 0.0, 1000.0);
        GAIN_MOVE = b.comment("高级：移动/走跑跳跃摆动跟随（%）").defineInRange("move", 100.0, 0.0, 1000.0);
        GAIN_LOOK = b.comment("高级：视角转动带动（%）").defineInRange("look", 100.0, 0.0, 1000.0);
        GAIN_POSE = b.comment("高级：掏枪/收枪与检视合并档（%，姿态动画期间枪口摆动的跟随强度）").defineInRange("draw_or_inspect", 100.0, 0.0, 1000.0);
        GAIN_RELOAD = b.comment("高级：换弹动画跟随（%）").defineInRange("reload", 100.0, 0.0, 1000.0);
        GAIN_IDLE = b.comment("高级：常驻/其他（待机呼吸等未单列来源的剩余量，%）")
                .defineInRange("idle", 100.0, 0.0, 1000.0);
        b.pop();

        b.push("behavior");
        AIM_FADE_OUT = b.comment("举枪瞄准进度接近满时淡出准星（MW2019 行为）")
                .define("aim_fade_out", true);
        FOLLOW_CROSSHAIR = b.comment("命中反馈跟随准星位置：外线可见时锁准星中心，瞄准时锁屏幕中心")
                .define("follow_crosshair", true);
        HIDE_ON_INSPECT = b.comment("检视武器时渐隐整个准星（含中心点）；开火瞬间恢复显示")
                .define("hide_on_inspect", true);
        INSPECT_DURATION = b.comment("检视动画预计时长（秒，用于无公开 API 的近似计时；开火会提前结束）")
                .defineInRange("inspect_duration", 4.0, 1.0, 10.0);
        HIDE_LINES_ON_RELOAD = b.comment("换弹时渐隐准星外线（保留中心点）；开火/取消换弹立即恢复")
                .define("hide_lines_on_reload", true);
        BRACKET_ARC_DEG = b.comment("霰弹枪括号弧的张角（度）").defineInRange("bracket_arc_deg", 42.0, 10.0, 90.0);

        b.pop();

        b.push("hitmarker");
        HIT_MODE = b.comment("命中反馈绘制模式：VECTOR = 本 MOD 原有矢量实现（[hitmarker] 参数段）；"
                + "BF6 = Battlefield 6 贴图风格（[hitmarker_bf6] 参数段）。两种实现共存，随时可切换")
                .defineEnum("mode", HitmarkerMode.VECTOR);
        HITMARKER_ENABLED = b.comment("命中反馈总开关（X 命中/双杠爆头/红色击杀）")
                .define("enabled", true);
        HIT_FOLLOW_CROSSHAIR = b.comment("命中/击杀反馈是否跟随准星移动。关闭时：反馈在命中瞬间冻结于当时屏幕位置，原地播放直至消失（不随枪口漂移）")
                .define("follow_crosshair", true);
        HIT_SCALE_WITH_GAP = b.comment("命中反馈间距跟随准星当前间距（散射越大命中 X 越靠外）")
                .define("scale_with_gap", false);
        SUPPRESS_TACZ_HITMARKER = b.comment("抑制 TACZ 内建命中反馈（反射清零其时间戳；失败自动静默降级）")
                .define("suppress_tacz_hitmarker", true);
        HIT_DURATION_MS = b.comment("普通命中显示时长（毫秒）").defineInRange("hit_duration_ms", 350, 50, 2000);
        HEADSHOT_DURATION_MS = b.comment("爆头命中时长").defineInRange("headshot_duration_ms", 420, 50, 2000);
        KILL_DURATION_MS = b.comment("普通击杀时长").defineInRange("kill_duration_ms", 550, 50, 2000);
        HEADSHOT_KILL_DURATION_MS = b.comment("爆头击杀时长").defineInRange("headshot_kill_duration_ms", 650, 50, 2000);
        HIT_COLOR = b.comment("命中/爆头颜色（0xRRGGBB）").defineInRange("hit_color", 0xFFFFFF, 0, 0xFFFFFF);
        HIT_KILL_COLOR = b.comment("击杀颜色（0xRRGGBB，默认红）").defineInRange("kill_color", 0xFF4D4D, 0, 0xFFFFFF);
        HIT_ARM_LENGTH = b.comment("单条杠长度（物理像素）").defineInRange("arm_length", 19.0, 0.5, 32.0);
        HIT_LINE_THICKNESS = b.comment("杠粗细（物理像素）").defineInRange("line_thickness", 1.7, 0.25, 4.0);
        HIT_DOUBLE_GAP = b.comment("爆头双杠两条线之间的间距（物理像素）").defineInRange("double_gap", 4.0, 0.25, 6.0);
        HIT_SPREAD_DIST = b.comment("命中反馈向外释放位移（物理像素，非击杀）").defineInRange("spread_dist", 18.0, 0.0, 120.0);
        KILL_SPREAD_DIST = b.comment("击杀反馈向外释放位移（物理像素）").defineInRange("kill_spread_dist", 55.0, 0.0, 120.0);
        KILL_MAX_ACTIVE = b.comment("同屏击杀反馈上限（超出立即淘汰最旧）").defineInRange("kill_max_active", 3, 1, 8);
        HIT_ANIM_SPEED = b.comment("命中/击杀反馈动画速度倍率（0.25=慢4倍 .. 4=快4倍；默认3.6档干脆节奏）")
                .defineInRange("anim_speed", 3.5, 0.25, 4.0);
        HIT_JITTER_POS = b.comment("命中反馈随机位置偏移开关：每次出现时在以准星中心为圆心的小圆内随机落点")
                .define("jitter_pos", true);
        HIT_JITTER_POS_R = b.comment("随机位置偏移的最大半径（物理像素）").defineInRange("jitter_pos_radius", 1.5, 0.1, 10.0);
        HIT_JITTER_ROT = b.comment("命中反馈随机旋转角开关：每次出现时绕中心随机小角度偏转")
                .define("jitter_rot", true);
        HIT_JITTER_ROT_DEG = b.comment("随机旋转角的幅度（度，±范围内）").defineInRange("jitter_rot_deg", 8.0, 1.0, 45.0);
        HIT_SPACING = b.comment("命中反馈间距数值（物理像素）。关闭跟随准星间距时=命中X的固定起始半径（0=从屏幕中心出发）；"
                + "开启跟随时=与准星当前间距做+−×÷运算的右操作数（默认+）")
                .defineInRange("spacing", 0.0, 0.0, 120.0);
        HIT_SPACING_OP = b.comment("跟随模式下的间距运算符：0=加 1=减 2=乘 3=除（界面用 + − × ÷ 按钮切换）")
                .defineInRange("spacing_op_mode", 0, 0, 3);
        b.pop();

        b.push("hitmarker_bf6");
        b.comment("命中反馈 BF6 贴图模式（仅当 [hitmarker].mode = \"BF6\" 时生效）",
                "动画曲线移植自 Battlefield 6 Hitmarkers addon：四臂从中心炸开 + 快速淡入 + 长保持 + 收缩淡出；",
                "击杀为 InBack 大爆发（先回抽再冲出）。此分节的时长独立于 [hitmarker] 的矢量时长。");
        BF6_ANIM_SPEED = b.comment("动画速度倍率：1.0 = addon 原始节奏；>1 更快（整条时间轴等比压缩，",
                "含弹开/淡出/击杀爆发，标记存活时长同步缩短）。1.2 ≈ 快两成")
                .defineInRange("anim_speed", 1.2, 0.25, 4.0);
        BF6_HIT_MS = b.comment("命中标记时长（毫秒）。addon 原值为 1000；约 61% 处淡到全透明，",
                "之后仅保留占位直到时长结束（连发时会不断重置）；实际时长还会被 anim_speed 压缩")
                .defineInRange("hit_ms", 1000.0, 80.0, 4000.0);
        BF6_KILL_MS = b.comment("击杀标记时长（毫秒）。addon 原值为 1000；爆头击杀收尾时仍留一点余晖")
                .defineInRange("kill_ms", 1000.0, 80.0, 4000.0);
        BF6_SIZE = b.comment("整体尺寸倍率（1.0 ≈ addon 在 1080p 下的原始大小：X 约 30~51 物理像素）")
                .defineInRange("size", 1.2, 0.2, 4.0);
        BF6_HIT_ALPHA = b.comment("命中标记不透明度（0~1）")
                .defineInRange("hit_alpha", 1.0, 0.05, 1.0);
        BF6_KILL_ALPHA = b.comment("击杀标记「滤色强度」（0~1）。滤色（screen）的亮度上限由这个值决定：",
                "1.0 = 满强度发光；压低它会让标记变淡（这正是 1.0.37 手感偏淡的原因——它沿用了 addon 给 alpha",
                "混合用的 144/255）")
                .defineInRange("kill_alpha", 1.0, 0.05, 1.0);
        BF6_KILL_BASE_ALPHA = b.comment("击杀标记底衬不透明度（0~1）。滤色只会把背景“往上推”，在雪地/亮天空这类",
                "已经很亮的背景上会几乎隐身；这里先铺一层薄的不透明底衬保证任何环境下都看得见，",
                "再叠滤色做发光。0 = 纯滤色（亮背景接近看不见），0.4 是比较稳的折中")
                .defineInRange("kill_base_alpha", 0.4, 0.0, 1.0);
        BF6_RAPID_WINDOW_MS = b.comment("连发判定窗（毫秒）：上一发标记还在这个窗口内又命中时，",
                "新标记直接从 1.6 倍尺寸「砸」回 1 倍（addon 的 hmnotfirstone 分支），避免连发时看不到动画")
                .defineInRange("rapid_window_ms", 100.0, 0.0, 500.0);
        BF6_SOUND_ENABLED = b.comment("BF6 命中音效（命中/爆头/击杀/爆头击杀，与视觉同步触发）")
                .define("sound_enabled", true);
        BF6_SOUND_VOLUME = b.comment("音效音量（%）").defineInRange("sound_volume", 70.0, 0.0, 100.0);
        BF6_SOUND_PITCH_JITTER = b.comment("音效音高随机幅度（±，0.04≈每次略有差异，避免机械重复）")
                .defineInRange("sound_pitch_jitter", 0.04, 0.0, 0.2);
        b.pop();

        b.push("type_gaps");
        b.comment("各武器类型『固定间距』（物理像素），曲线动态部分叠加其上。");
        GAP_RIFLE = b.defineInRange("rifle", 3.0, 0.0, 200.0);
        GAP_SMG = b.defineInRange("smg", 2.0, 0.0, 200.0);
        GAP_MG = b.defineInRange("mg", 5.0, 0.0, 200.0);
        GAP_SNIPER = b.defineInRange("sniper", 10.0, 0.0, 200.0);
        GAP_PISTOL = b.defineInRange("pistol", 1.5, 0.0, 200.0);
        GAP_SHOTGUN = b.defineInRange("shotgun", 8.0, 0.0, 200.0);
        GAP_HEAVY = b.defineInRange("heavy", 5.0, 0.0, 200.0);
        b.pop();

        SPEC = b.build();
    }

    private DRConfig() {}

    /** 从 Forge 的配置声明恢复所有客户端选项，不依赖设置页是否展示该选项。 */
    public static void resetToDefaults() {
        resetValues(SPEC.getValues());
    }

    private static void resetValues(UnmodifiableConfig values) {
        for (Object value : values.valueMap().values()) {
            if (value instanceof UnmodifiableConfig section) {
                resetValues(section);
            } else if (value instanceof ForgeConfigSpec.ConfigValue<?> option) {
                restoreDefault(option);
            }
        }
    }

    private static <T> void restoreDefault(ForgeConfigSpec.ConfigValue<T> option) {
        option.set(option.getDefault());
    }

    /** 1.0.3 同款散射曲线：shaped = s × (s/ref)^(e−1)，e=1 时退化为 s */
    public static double shaped(double s, double ref, double e) {
        return (e == 1.0 || s <= 0) ? s : s * Math.pow(s / ref, e - 1.0);
    }

    /** 根据 TACZ 类型字符串取该类型的『固定间距』 */
    public static double gapForType(String type) {
        if (type == null) return GAP_RIFLE.get();
        return switch (type) {
            case "smg" -> GAP_SMG.get();
            case "mg" -> GAP_MG.get();
            case "sniper" -> GAP_SNIPER.get();
            case "pistol" -> GAP_PISTOL.get();
            case "shotgun" -> GAP_SHOTGUN.get();
            case "rpg" -> GAP_HEAVY.get();
            default -> GAP_RIFLE.get();
        };
    }

    /** 根据 TACZ 类型字符串决定准星样式 */
    public static ReticleStyle styleForType(String type) {
        if (type == null) return ReticleStyle.CROSS;
        return switch (type) {
            case "sniper", "pistol" -> ReticleStyle.CROSS_NO_TOP;
            case "shotgun" -> ReticleStyle.BRACKETS;
            case "rpg" -> ReticleStyle.CIRCLE;
            default -> ReticleStyle.CROSS;
        };
    }

    /** 该类型的外线长度 */
    public static double lineLengthForType(String type) {
        if ("pistol".equals(type)) return LINE_LENGTH_PISTOL.get();
        return LINE_LENGTH.get();
    }
}
