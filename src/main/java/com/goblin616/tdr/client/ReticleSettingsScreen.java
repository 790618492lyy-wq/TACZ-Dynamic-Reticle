package com.goblin616.tdr.client;

import com.goblin616.tdr.TaczDynamicReticle;
import com.goblin616.tdr.config.DRConfig;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * 动态准星设置界面。入口：游戏内按 U，或 MOD 列表『Config』按钮。
 *
 * 数值项 = 滑块 + −/+ 步进按钮（滑块拖不动的极细区间用 ±step 精确逼近）。
 * 所有改动即时生效并写入 tacz_dynamic_reticle-client.toml（每次改动、松手、关闭均落盘）。
 */
public class ReticleSettingsScreen extends Screen {

    public static final KeyMapping OPEN_SETTINGS = new KeyMapping(
            "key." + TaczDynamicReticle.MODID + ".settings",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_U,
            "key.categories." + TaczDynamicReticle.MODID);

    private final Screen parent;
    private Button doneButton;
    private Button resetButton;
    private final List<Entry> entries = new ArrayList<>();
    private final List<AbstractWidget> scrollables = new ArrayList<>();
    private final List<Integer> baseYs = new ArrayList<>();
    private int scrollY = 0;
    private int maxScroll = 0;

    public ReticleSettingsScreen() {
        this(null);
    }

    public ReticleSettingsScreen(Screen parent) {
        super(Component.translatable("screen." + TaczDynamicReticle.MODID + ".settings"));
        this.parent = parent;
    }

    /** 一行可编辑配置（double / bool / enum），改动即时生效并落盘 */
    static final class Entry {
        final Component label;
        final ForgeConfigSpec.DoubleValue dbl;
        final ForgeConfigSpec.BooleanValue bool;
        final ForgeConfigSpec.EnumValue<? extends Enum<?>> enumV;
        final double min, max, step, def;
        Runnable afterSet;
        boolean noOp;
        boolean inputMode;
        boolean buttonRow;
        boolean header;
        Runnable action;

        Entry(Component label, ForgeConfigSpec.DoubleValue v, double min, double max, double step, double def) {
            this.label = label; this.dbl = v; this.bool = null; this.enumV = null;
            this.min = min; this.max = max; this.step = step; this.def = def;
        }

        Entry(Component label, ForgeConfigSpec.BooleanValue v, boolean def) {
            this.label = label; this.dbl = null; this.bool = v; this.enumV = null;
            this.min = 0; this.max = 1; this.step = 1; this.def = def ? 1 : 0;
        }

        Entry(Component label, ForgeConfigSpec.EnumValue<? extends Enum<?>> v, int def) {
            this.label = label; this.dbl = null; this.bool = null; this.enumV = v;
            this.min = 0; this.max = Math.max(1, v.get().getDeclaringClass().getEnumConstants().length - 1);
            this.step = 1; this.def = def;
        }

        double get() {
            if (enumV != null) return enumV.get().ordinal();
            return dbl != null ? dbl.get() : (bool.get() ? 1.0 : 0.0);
        }
        boolean isDouble() { return dbl != null; }
        boolean isEnum() { return enumV != null; }

        void set(double v) {
            if (enumV != null) { setEnum((int) Math.round(v)); return; }
            double nv = Mth.clamp(Math.round(v * 1000.0) / 1000.0, min, max);
            if (dbl != null) {
                dbl.set(nv);
            } else {
                bool.set(nv >= 0.5);
            }
            save();
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private void setEnum(int ord) {
            Enum<?>[] cs = enumV.get().getDeclaringClass().getEnumConstants();
            int i = Mth.clamp(ord, 0, cs.length - 1);
            ((ForgeConfigSpec.EnumValue) enumV).set(cs[i]);
            save();
        }

        void cycleEnum() {
            Enum<?>[] cs = enumV.get().getDeclaringClass().getEnumConstants();
            setEnum((enumV.get().ordinal() + 1) % cs.length);
        }

        Component enumText() {
            return Component.translatable("tacz_dynamic_reticle.mode."
                    + enumV.get().name().toLowerCase(java.util.Locale.ROOT));
        }

        String fmtValue() {
            return dbl != null ? String.format("%.3f", dbl.get()) : (bool.get() ? "ON" : "OFF");
        }

        static void save() {
            try {
                DRConfig.SPEC.save();
            } catch (Throwable t) {
                TaczDynamicReticle.LOGGER.warn("[TDR] config save failed", t);
            }
        }
    }

    @Override
    protected void init() {
        entries.clear();
        scrollables.clear();
        baseYs.clear();
        numInputs.clear();
        opButtons.clear();
        entries.add(num("tacz_dynamic_reticle.screen.line_thickness",
                DRConfig.LINE_THICKNESS, 0.05, 6.0, 0.05, 2.0));
        entries.add(num("tacz_dynamic_reticle.screen.outline_thickness",
                DRConfig.OUTLINE_THICKNESS, 0.0, 4.0, 0.05, 0.35));
        entries.add(num("tacz_dynamic_reticle.screen.center_dot_radius",
                DRConfig.CENTER_DOT_RADIUS, 0.05, 6.0, 0.05, 2.0));
        entries.add(num("tacz_dynamic_reticle.screen.pulse_mult",
                DRConfig.PULSE_MULT, 0.0, 10.0, 0.05, 3.5));
        entries.add(bool("tacz_dynamic_reticle.screen.hide_inspect", DRConfig.HIDE_ON_INSPECT, true));
        entries.add(num("tacz_dynamic_reticle.screen.inspect_time",
                DRConfig.INSPECT_DURATION, 1.0, 10.0, 0.1, 4.0));
        entries.add(bool("tacz_dynamic_reticle.screen.hide_reload", DRConfig.HIDE_LINES_ON_RELOAD, true));
        entries.add(bool("tacz_dynamic_reticle.screen.show_outline", DRConfig.SHOW_OUTLINE, true));
        entries.add(bool("tacz_dynamic_reticle.screen.show_center_dot", DRConfig.SHOW_CENTER_DOT, true));
        entries.add(bool("tacz_dynamic_reticle.screen.non_gun_dot", DRConfig.NON_GUN_CENTER_DOT, true));
        entries.add(bool("tacz_dynamic_reticle.screen.hide_vanilla", DRConfig.HIDE_VANILLA_CROSSHAIR, true));
        entries.add(num("tacz_dynamic_reticle.screen.line_length",
                DRConfig.LINE_LENGTH, 2.0, 32.0, 0.5, 13.0));
        entries.add(num("tacz_dynamic_reticle.screen.move_gain",
                DRConfig.MOVE_GAIN, 0.0, 30.0, 0.1, 9.0));
        entries.add(num("tacz_dynamic_reticle.screen.spread_gain",
                DRConfig.SPREAD_GAIN, 0.0, 60.0, 0.5, 19.0));
        entries.add(num("tacz_dynamic_reticle.screen.min_gap_standing", DRConfig.MIN_GAP_STANDING,
                0.0, 40.0, 0.5, DRConfig.MIN_GAP_STANDING.getDefault()));
        entries.add(num("tacz_dynamic_reticle.screen.min_gap_sneaking", DRConfig.MIN_GAP_SNEAKING,
                0.0, 40.0, 0.5, DRConfig.MIN_GAP_SNEAKING.getDefault()));
        entries.add(num("tacz_dynamic_reticle.screen.aim_anim_scale",
                DRConfig.AIM_ANIM_SCALE, 0.5, 6.0, 0.1, 2.5));
        entries.add(bool("tacz_dynamic_reticle.screen.collapse_enable", DRConfig.COLLAPSE_ENABLED, false));
        entries.add(num("tacz_dynamic_reticle.screen.collapse_threshold",
                DRConfig.COLLAPSE_THRESHOLD, 1.0, 2.5, 0.01, 1.3));
        entries.add(num("tacz_dynamic_reticle.screen.smoothing",
                DRConfig.SMOOTHING, 1.0, 40.0, 0.5, 11.0));
        entries.add(num("tacz_dynamic_reticle.screen.exit_expand",
                DRConfig.EXIT_EXPAND, 0.0, 60.0, 0.5, 16.0));
        entries.add(bool("tacz_dynamic_reticle.screen.follow_barrel", DRConfig.FOLLOW_BARREL, true));
        entries.add(bool("tacz_dynamic_reticle.screen.follow_advanced_mode", DRConfig.FOLLOW_MODE_ADVANCED, true));
        entries.add(num("tacz_dynamic_reticle.screen.follow_generic_gain",
                DRConfig.FOLLOW_GENERIC_GAIN, 0.0, 1000.0, 10.0, 100.0));
        entries.add(button("tacz_dynamic_reticle.screen.open_follow_advanced",
                () -> { if (this.minecraft != null) this.minecraft.setScreen(new FollowAdvancedScreen(this)); }));
        Entry cOffX = num("tacz_dynamic_reticle.screen.center_offset_x",
                DRConfig.CENTER_OFFSET_X, -1000000.0, 1000000.0, 0, 0.0);
        cOffX.inputMode = true;
        entries.add(cOffX);
        Entry cOffY = num("tacz_dynamic_reticle.screen.center_offset_y",
                DRConfig.CENTER_OFFSET_Y, -1000000.0, 1000000.0, 0, 0.0);
        cOffY.inputMode = true;
        entries.add(cOffY);
        // ── 命中反馈：模式选择（矢量 / BF6），两套实现共存 ──
        entries.add(mode("tacz_dynamic_reticle.screen.hm_mode", DRConfig.HIT_MODE));
        entries.add(bool("tacz_dynamic_reticle.screen.hm_enabled", DRConfig.HITMARKER_ENABLED, true));
        entries.add(header("tacz_dynamic_reticle.screen.hm_bf6_section"));
        entries.add(num("tacz_dynamic_reticle.screen.bf6_anim_speed",
                DRConfig.BF6_ANIM_SPEED, 0.25, 4.0, 0.05, 1.2));
        entries.add(num("tacz_dynamic_reticle.screen.bf6_hit_ms",
                DRConfig.BF6_HIT_MS, 80.0, 4000.0, 10.0, 1000.0));
        entries.add(num("tacz_dynamic_reticle.screen.bf6_kill_ms",
                DRConfig.BF6_KILL_MS, 80.0, 4000.0, 10.0, 1000.0));
        entries.add(num("tacz_dynamic_reticle.screen.bf6_size",
                DRConfig.BF6_SIZE, 0.2, 4.0, 0.05, 1.2));
        entries.add(num("tacz_dynamic_reticle.screen.bf6_hit_alpha",
                DRConfig.BF6_HIT_ALPHA, 0.05, 1.0, 0.05, 1.0));
        entries.add(num("tacz_dynamic_reticle.screen.bf6_kill_alpha",
                DRConfig.BF6_KILL_ALPHA, 0.05, 1.0, 0.05, 1.0));
        entries.add(num("tacz_dynamic_reticle.screen.bf6_kill_base",
                DRConfig.BF6_KILL_BASE_ALPHA, 0.0, 1.0, 0.05, 0.4));
        entries.add(num("tacz_dynamic_reticle.screen.bf6_rapid",
                DRConfig.BF6_RAPID_WINDOW_MS, 0.0, 500.0, 10.0, 100.0));
        entries.add(bool("tacz_dynamic_reticle.screen.bf6_sound", DRConfig.BF6_SOUND_ENABLED, true));
        entries.add(num("tacz_dynamic_reticle.screen.bf6_volume",
                DRConfig.BF6_SOUND_VOLUME, 0.0, 100.0, 5.0, 70.0));
        entries.add(num("tacz_dynamic_reticle.screen.bf6_pitch",
                DRConfig.BF6_SOUND_PITCH_JITTER, 0.0, 0.2, 0.01, 0.04));
        entries.add(header("tacz_dynamic_reticle.screen.hm_vector_section"));
        Entry hmScale = bool("tacz_dynamic_reticle.screen.hm_scale", DRConfig.HIT_SCALE_WITH_GAP, false);
        hmScale.afterSet = this::refreshOpControls;
        entries.add(hmScale);
        entries.add(num("tacz_dynamic_reticle.screen.hm_spacing",
                DRConfig.HIT_SPACING, 0.0, 120.0, 0.5, 0.0));
        entries.add(spacer("tacz_dynamic_reticle.screen.hm_op"));
        entries.add(num("tacz_dynamic_reticle.screen.hm_arm",
                DRConfig.HIT_ARM_LENGTH, 0.5, 32.0, 0.5, 19.0));
        entries.add(num("tacz_dynamic_reticle.screen.hm_thick",
                DRConfig.HIT_LINE_THICKNESS, 0.25, 4.0, 0.05, 1.7));
        entries.add(num("tacz_dynamic_reticle.screen.hm_dgap",
                DRConfig.HIT_DOUBLE_GAP, 0.25, 6.0, 0.05, 4.0));
        entries.add(num("tacz_dynamic_reticle.screen.hm_spread",
                DRConfig.HIT_SPREAD_DIST, 0.0, 120.0, 0.5, 18.0));
        entries.add(num("tacz_dynamic_reticle.screen.hm_kill_spread",
                DRConfig.KILL_SPREAD_DIST, 0.0, 120.0, 0.5, 55.0));
        entries.add(num("tacz_dynamic_reticle.screen.hm_anim_speed",
                DRConfig.HIT_ANIM_SPEED, 0.25, 4.0, 0.05, 3.5));
        entries.add(bool("tacz_dynamic_reticle.screen.hm_jit_pos", DRConfig.HIT_JITTER_POS, true));
        entries.add(num("tacz_dynamic_reticle.screen.hm_jit_r",
                DRConfig.HIT_JITTER_POS_R, 0.1, 10.0, 0.05, 1.5));
        entries.add(bool("tacz_dynamic_reticle.screen.hm_jit_rot", DRConfig.HIT_JITTER_ROT, true));
        entries.add(num("tacz_dynamic_reticle.screen.hm_jit_deg",
                DRConfig.HIT_JITTER_ROT_DEG, 1.0, 45.0, 0.5, 8.0));


        final int doneY = height - 32;
        doneButton = Button.builder(
                Component.translatable("tacz_dynamic_reticle.screen.done"),
                b -> onClose()).bounds(width / 2 - 150, doneY, 140, 20).build();
        resetButton = Button.builder(
                Component.translatable("tacz_dynamic_reticle.screen.reset"),
                b -> resetAll()).bounds(width / 2 + 10, doneY, 140, 20).build();
        // 固定底栏先注册，点击顺序与视觉层级一致。
        addRenderableWidget(doneButton);
        addRenderableWidget(resetButton);
        int y = 34;
        for (Entry e : entries) {
            buildRow(e, y);
            y += 22;
        }
        maxScroll = Math.max(0, y + 6 - (height - 38));
        scrollY = 0;
        refreshOpControls();
    }

    private static Entry num(String langKey, ForgeConfigSpec.DoubleValue v,
                             double min, double max, double step, double def) {
        return new Entry(Component.translatable(langKey), v, min, max, step, def);
    }

    private static Entry bool(String langKey, ForgeConfigSpec.BooleanValue v, boolean def) {
        return new Entry(Component.translatable(langKey), v, def);
    }

    /** 枚举行（点击整行循环切换） */
    private static Entry mode(String langKey, ForgeConfigSpec.EnumValue<? extends Enum<?>> v) {
        return new Entry(Component.translatable(langKey), v, 0);
    }

    /** 分组标题行（只读，不参与编辑/重置） */
    private static Entry header(String langKey) {
        Entry e = new Entry(Component.translatable(langKey),
                DRConfig.LINE_THICKNESS, 0, 0, 0, 0);
        e.noOp = true;
        e.header = true;
        return e;
    }

    private static Component enumButtonLabel(Entry e) {
        return e.label.copy().append(Component.literal(": ")).append(e.enumText());
    }

    private final java.util.List<Button> opButtons = new java.util.ArrayList<>();

    private static Entry button(String langKey, Runnable action) {
        Entry e = new Entry(Component.translatable(langKey),
                DRConfig.LINE_THICKNESS, 0, 0, 0, 0);
        e.noOp = true; e.buttonRow = true; e.action = action;
        return e;
    }

    private static Entry spacer(String langKey) {
        Entry e = new Entry(Component.translatable(langKey),
                DRConfig.LINE_THICKNESS, 0, 0, 0, 0);
        e.noOp = true;
        return e;
    }

    private final java.util.List<net.minecraft.client.gui.components.EditBox> numInputs =
            new java.util.ArrayList<>();

    private void buildRow(Entry e, int y) {
        int cx = width / 2;
        if (e.buttonRow) {
            Button b = Button.builder(e.label, btn -> { if (e.action != null) e.action.run(); })
                    .bounds(cx - 150, y, 278, 20).build();
            trackScrollable(b, y);
            return;
        }
        if (e.header) {
            trackScrollable(new LabelRow(cx - 150, y, 278, e.label), y);
            return;
        }
        if (e.isEnum()) {
            Button b = Button.builder(enumButtonLabel(e), btn -> {
                e.cycleEnum();
                btn.setMessage(enumButtonLabel(e));
            }).bounds(cx - 150, y, 278, 20).build();
            trackScrollable(b, y);
            return;
        }
        if (e.inputMode) {
            trackScrollable(new LabelRow(cx - 150, y, 150, e.label), y);
            NumberInputBox box = new NumberInputBox(this.font, cx + 6, y, 122, 20, e);
            numInputs.add(box);
            trackScrollable(box, y);
            return;
        }
        if (e.noOp) {
            opButtons.clear();
            String[] glyphs = {"+", "−", "×", "÷"};
            for (int i = 0; i < 4; i++) {
                final int mode = i;
                Button b = Button.builder(Component.literal(glyphs[i]), btn -> {
                    DRConfig.HIT_SPACING_OP.set(mode);
                    Entry.save();
                    refreshOpControls();
                }).bounds(cx - 150 + i * 34, y, 30, 20).build();
                opButtons.add(b);
                trackScrollable(b, y);
            }
            return;
        }
        if (e.isDouble()) {
            trackScrollable(new EntrySlider(cx - 150, y, 236, e), y);
            trackScrollable(new StepButton(cx + 90, y, 18, "−", e, -1, this), y);
            trackScrollable(new StepButton(cx + 110, y, 18, "+", e, +1, this), y);
        } else {
            trackScrollable(Button.builder(boolLabel(e), btn -> {
                e.set(e.get() >= 0.5 ? 0 : 1);
                btn.setMessage(boolLabel(e));
                if (e.afterSet != null) e.afterSet.run();
            }).bounds(cx - 150, y, 278, 20).build(), y);
        }
    }

    private void trackScrollable(AbstractWidget w, int baseY) {
        addRenderableWidget(w);
        scrollables.add(w);
        baseYs.add(baseY);
    }

    private void applyScroll() {
        for (int i = 0; i < scrollables.size(); i++) {
            scrollables.get(i).setY(baseYs.get(i) + scrollY);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        for (var box : numInputs) {
            if (box.isMouseOver(mouseX, mouseY) && box.isFocused()) {
                return super.mouseScrolled(mouseX, mouseY, delta);
            }
        }
        if (maxScroll > 0) {
            int nv = Mth.clamp(scrollY + (int) Math.copySign(22, delta), -maxScroll, 0);
            if (nv != scrollY) {
                scrollY = nv;
                applyScroll();
                return true;
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    private static Component boolLabel(Entry e) {
        return e.label.copy().append(Component.literal(": " + e.fmtValue()));
    }

    /** 滑块（0..1 归一 ↔ [min,max]），消息显示实际值 */
    static class EntrySlider extends AbstractSliderButton {
        private final Entry entry;

        EntrySlider(int x, int y, int w, Entry e) {
            super(x, y, w, 20, Component.empty(), 0.5);
            this.entry = e;
            this.value = norm(e.get());
            updateMessage();
        }

        private double norm(double v) { return (v - entry.min) / (entry.max - entry.min); }
        private double denorm(double n) { return entry.min + (entry.max - entry.min) * n; }

        @Override
        protected void updateMessage() {
            setMessage(entry.label.copy().append(Component.literal(": " + entry.fmtValue())));
        }

        @Override
        protected void applyValue() {
            entry.set(denorm(this.value));
            updateMessage();
        }

        /** 外部（步进按钮）改动后同步滑块位置与消息 */
        void sync() {
            this.value = norm(entry.get());
            updateMessage();
        }
    }

    /** −/+ 步进按钮：单击一步，按住每 4 tick 连续一步；改动后同步刷新同行滑块 */
    static class StepButton extends AbstractWidget {
        private final Entry entry;
        private final int dir;
        private final String glyph;
        private final ReticleSettingsScreen screen;
        private boolean holding;
        private int ticks;

        StepButton(int x, int y, int size, String glyph, Entry e, int dir, ReticleSettingsScreen screen) {
            super(x, y, size, 20, Component.literal(glyph));
            this.glyph = glyph; this.entry = e; this.dir = dir; this.screen = screen;
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            if (isMouseOver(mouseX, mouseY) && button == 0) {
                holding = true;
                ticks = 0;
                doStep();
                return true;
            }
            return false;
        }

        @Override
        public boolean mouseReleased(double mouseX, double mouseY, int button) {
            holding = false;
            return false;
        }

        void tickHeld() {
            if (holding && ++ticks % 4 == 0) doStep();
        }

        private void doStep() {
            entry.set(entry.get() + dir * entry.step);
            screen.refreshSliders();
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            Font font = Minecraft.getInstance().font;
            graphics.drawString(font, glyph,
                    getX() + width / 2 - font.width(glyph) / 2, getY() + 6, 0xFFFFFF);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {}
    }

    @Override
    public void tick() {
        super.tick();
        for (var l : children()) {
            if (l instanceof StepButton sb) sb.tickHeld();
            else if (l instanceof NumberInputBox nb) nb.tick();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (mouseY >= 28 && mouseY < height - 38) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        // Scissor 只裁剪画面，不会自动裁剪输入。底栏空白处也不能点到隐藏控件。
        return (doneButton.isMouseOver(mouseX, mouseY) || resetButton.isMouseOver(mouseX, mouseY))
                && super.mouseClicked(mouseX, mouseY, button);
    }

    /** 从 Forge 声明恢复默认值，一次落盘，再重建所有控件。 */
    private void resetAll() {
        setFocused(null); // 先提交失焦输入，避免旧值覆盖刚恢复的默认值
        DRConfig.resetToDefaults();
        Entry.save();
        if (this.minecraft != null) {
            this.minecraft.setScreen(new ReticleSettingsScreen(parent));
        }
    }

    private void refreshOpControls() {
        boolean follow = DRConfig.HIT_SCALE_WITH_GAP.get();
        String[] glyphs = {"+", "−", "×", "÷"};
        int curMode;
        try { curMode = DRConfig.HIT_SPACING_OP.get(); } catch (Throwable t2) { curMode = 0; }
        for (int i = 0; i < opButtons.size() && i < 4; i++) {
            Button b = opButtons.get(i);
            b.active = follow;
            String g = glyphs[i];
            if (follow && curMode == i) {
                b.setMessage(Component.literal(g).withStyle(net.minecraft.ChatFormatting.YELLOW,
                        net.minecraft.ChatFormatting.BOLD));
            } else {
                b.setMessage(Component.literal(g));
            }
        }
    }

    /** 纯文本标签行（输入框的前缀说明） */
    static class LabelRow extends AbstractWidget {
        private final Component text;
        LabelRow(int x, int y, int w, Component text) {
            super(x, y, w, 20, text);
            this.text = text;
        }
        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            graphics.drawString(Minecraft.getInstance().font, text, getX(), getY() + 6, 0xE0E0E0);
        }
        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) { }
    }

    /** 自由数值输入框：任意正负数（含小数），回车/失焦即写入配置 */
    static class NumberInputBox extends net.minecraft.client.gui.components.EditBox {
        private final Entry entry;
        NumberInputBox(net.minecraft.client.gui.Font font, int x, int y, int w, int h, Entry e) {
            super(font, x, y, w, h, e.label);
            this.entry = e;
            setBordered(true);
            setValue(formatInitial(e));
            setHint(Component.literal("0"));
            setResponder(this::apply);
        }
        private static String formatInitial(Entry e) {
            double v = e.get();
            return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
        }
        private void apply(String raw) {
            String s = raw.trim().replace(',', '.');
            if (s.isEmpty() || s.equals("-") || s.equals("+") || s.equals(".")) return;
            try {
                double v = Double.parseDouble(s);
                if (Double.isFinite(v)) entry.set(v);
            } catch (NumberFormatException ignored) { }
        }
        @Override
        public void setFocused(boolean focused) {
            if (!focused && isFocused()) {   // 仅在“失去焦点”瞬间提交一次
                apply(getValue());
                setValue(formatInitial(entry));
            }
            super.setFocused(focused);
        }
    }

    /** 步进后同步滑块位置与消息 */
    void refreshSliders() {
        for (var l : children()) {
            if (l instanceof EntrySlider s) s.sync();
        }
    }

    @Override
    public void onClose() {
        Entry.save();
        if (parent != null && this.minecraft != null) {
            this.minecraft.setScreen(parent);
        } else {
            super.onClose();
        }
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // 滚动内容区裁剪；底部按钮在裁剪区之外被一并裁掉，需在 disableScissor 后手动补画
        graphics.enableScissor(0, 28, width, height - 38);
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.disableScissor();
        if (doneButton != null) doneButton.render(graphics, mouseX, mouseY, partialTick);
        if (resetButton != null) resetButton.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 14, 0xFFFFFF);
        graphics.drawCenteredString(this.font,
                Component.translatable("tacz_dynamic_reticle.screen.hint"),
                this.width / 2, height - 12, 0xA0A0A0);
    }

    @Mod.EventBusSubscriber(modid = TaczDynamicReticle.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class Register {
        @SubscribeEvent
        public static void onKeys(RegisterKeyMappingsEvent event) {
            event.register(OPEN_SETTINGS);
        }
    }

    @Mod.EventBusSubscriber(modid = TaczDynamicReticle.MODID, value = Dist.CLIENT)
    public static class KeyHandler {
        @SubscribeEvent
        public static void onKey(InputEvent.Key event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || mc.screen != null) return;
            while (OPEN_SETTINGS.consumeClick()) {
                mc.setScreen(new ReticleSettingsScreen());
            }
        }
    }
}
