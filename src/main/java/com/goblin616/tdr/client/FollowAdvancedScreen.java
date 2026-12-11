package com.goblin616.tdr.client;

import com.goblin616.tdr.TaczDynamicReticle;
import com.goblin616.tdr.config.DRConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * 高级跟随设置：按枪口移动来源分别配置跟随增益，输入框式（整数百分比）。
 * 数值单位 = 百分比：100% = 准星精确落在枪口指向；范围 0~1000。
 * 仅在【未安装】TACZ: Project Pneuma 时生效（装了 pneuma 使用其弹道角，含全部物理惯性）。
 */
public class FollowAdvancedScreen extends Screen {

    private static final double MIN = 0.0, MAX = 1000.0, STEP = 10.0;

    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private Button resetButton, backButton;
    private int scrollY = 0, maxScroll = 0;

    private static final class Row {
        final ForgeConfigSpec.DoubleValue val;
        final Component label;
        Row(String langKey, ForgeConfigSpec.DoubleValue v) {
            this.label = Component.translatable("tacz_dynamic_reticle.screen." + langKey);
            this.val = v;
        }
        double get() { return val.get(); }
        void set(double v) {
            val.set(Mth.clamp(Math.rint(v), MIN, MAX));
        }
    }

    public FollowAdvancedScreen(Screen parent) {
        super(Component.translatable("screen." + TaczDynamicReticle.MODID + ".follow_advanced"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        rows.clear();
        rows.add(new Row("gr_rifle", DRConfig.GAIN_RECOIL_RIFLE));
        rows.add(new Row("gr_pistol", DRConfig.GAIN_RECOIL_PISTOL));
        rows.add(new Row("gr_smg", DRConfig.GAIN_RECOIL_SMG));
        rows.add(new Row("gr_shotgun", DRConfig.GAIN_RECOIL_SHOTGUN));
        rows.add(new Row("gr_sniper", DRConfig.GAIN_RECOIL_SNIPER));
        rows.add(new Row("gr_mg", DRConfig.GAIN_RECOIL_MG));
        rows.add(new Row("gr_heavy", DRConfig.GAIN_RECOIL_HEAVY));
        rows.add(new Row("g_move", DRConfig.GAIN_MOVE));
        rows.add(new Row("g_look", DRConfig.GAIN_LOOK));
        rows.add(new Row("g_pose", DRConfig.GAIN_POSE));
        rows.add(new Row("g_reload", DRConfig.GAIN_RELOAD));
        rows.add(new Row("g_idle", DRConfig.GAIN_IDLE));

        widgets.clear();
        baseYs.clear();
        boxes.clear();
        final int btnY = height - 28;
        // 先注册固定按钮，避免裁剪掉的滚动项抢走点击。
        resetButton = addRenderableWidget(Button.builder(
                Component.translatable("tacz_dynamic_reticle.screen.reset"),
                b -> resetAll()).bounds(width / 2 - 150, btnY, 140, 20).build());
        backButton = addRenderableWidget(Button.builder(
                Component.translatable("tacz_dynamic_reticle.screen.back"),
                b -> onClose()).bounds(width / 2 + 10, btnY, 140, 20).build());
        int y = 34;
        for (Row r : rows) {
            buildRow(r, y);
            y += 22;
        }
        int contentBottom = 34 + rows.size() * 22 + 4;
        maxScroll = Math.max(0, contentBottom - (height - 34));
        scrollY = 0;
    }

    private final List<net.minecraft.client.gui.components.AbstractWidget> widgets = new ArrayList<>();
    private final List<Integer> baseYs = new ArrayList<>();
    private final List<PctBox> boxes = new ArrayList<>();

    private void buildRow(Row r, int y) {
        int cx = width / 2;
        Button minus = Button.builder(Component.literal("−"),
                b -> { r.set(r.get() - STEP); save(); refreshAll(); })
                .bounds(cx - 210, y, 20, 20).build();
        PctBox box = new PctBox(this.font, cx - 187, y, 120, r);
        Button plus = Button.builder(Component.literal("+"),
                b -> { r.set(r.get() + STEP); save(); refreshAll(); })
                .bounds(cx - 64, y, 20, 20).build();
        addRenderableWidget(minus); widgets.add(minus); baseYs.add(y);
        addRenderableWidget(box); widgets.add(box); baseYs.add(y); boxes.add(box);
        addRenderableWidget(plus); widgets.add(plus); baseYs.add(y);
    }

    private void resetAll() {
        setFocused(null); // 先提交失焦输入，再恢复默认值
        for (Row row : rows) row.val.set(row.val.getDefault());
        save();
        refreshAll();
    }

    private void refreshAll() {
        for (PctBox b : boxes) b.sync();
    }

    private static void save() {
        try { DRConfig.SPEC.save(); } catch (Throwable ignored) { }
    }

    /** 整数百分比输入框：只收数字，失焦/每帧提交并 clamp */
    private static final class PctBox extends net.minecraft.client.gui.components.EditBox {
        private final Row row;
        PctBox(Font font, int x, int y, int w, Row r) {
            super(font, x, y, w, 20, Component.empty());
            this.row = r;
            setBordered(true);
            setHint(Component.literal("0"));
            setValue(fmt(r.get()));
            setResponder(this::apply);
        }
        private static String fmt(double v) { return String.valueOf((long) Math.rint(v)); }
        private void apply(String raw) {
            String t = raw.trim();
            if (t.isEmpty()) return;
            try {
                double v = Double.parseDouble(t);
                if (Double.isFinite(v)) row.set(v);
            } catch (NumberFormatException ignored) { }
        }
        @Override
        public void setFocused(boolean focused) {
            if (!focused && isFocused()) {   // 仅在"失去焦点"瞬间提交一次
                apply(getValue());
                setValue(fmt(row.get()));
            }
            super.setFocused(focused);
        }
        void sync() { if (!isFocused()) setValue(fmt(row.get())); }
    }

    private void applyScroll() {
        for (int i = 0; i < widgets.size(); i++) {
            widgets.get(i).setY(baseYs.get(i) + scrollY);
        }
    }

    @Override
    public void tick() {
        super.tick();
        for (PctBox b : boxes) b.sync();   // ± 按钮与外部改动实时回显
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // 点输入框外任意处让当前聚焦框提交
        boolean inContent = mouseY >= 30 && mouseY < height - 32;
        boolean inFooter = resetButton.isMouseOver(mouseX, mouseY) || backButton.isMouseOver(mouseX, mouseY);
        boolean hit = (inContent || inFooter) && super.mouseClicked(mouseX, mouseY, button);
        for (PctBox b : boxes) {
            if (b.isFocused() && !b.isMouseOver(mouseX, mouseY)) b.setFocused(false);
        }
        return hit;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (maxScroll > 0) {
            int nv = Mth.clamp(scrollY + (int) Math.copySign(22, delta), -maxScroll, 0);
            if (nv != scrollY) { scrollY = nv; applyScroll(); }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.enableScissor(0, 30, width, height - 32);
        // 行标签（跟随滚动，与控件同区裁剪）
        int cx = width / 2;
        for (int i = 0; i < rows.size(); i++) {
            int y = baseYs.get(i * 3) + scrollY;   // 每行 3 个 widget（−, 框, +）
            graphics.drawString(this.font, rows.get(i).label, cx - 38, y + 6, 0xE0E0E0);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.disableScissor();
        resetButton.render(graphics, mouseX, mouseY, partialTick);
        backButton.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 12, 0xFFFFFF);
        graphics.drawCenteredString(this.font,
                Component.translatable("tacz_dynamic_reticle.screen.advanced_hint"),
                this.width / 2, 22, 0xFFE08A);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        save();
        if (parent != null && this.minecraft != null) this.minecraft.setScreen(parent);
        else super.onClose();
    }
}
