package com.goblin616.tdr.client;

import com.goblin616.tdr.TaczDynamicReticle;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;

/**
 * 动态准星 SDF 着色器注册（抗锯齿）。
 * 加载失败时 ReticleRenderer 自动回退旧平面填充路径，绝不崩溃。
 */
@Mod.EventBusSubscriber(modid = TaczDynamicReticle.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class TdrShaders {

    public static final ResourceLocation SDF_LOC =
            new ResourceLocation(TaczDynamicReticle.MODID, "core/tdr_sdf");

    private static ShaderInstance sdfShader;

    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) {
        try {
            event.registerShader(
                    new ShaderInstance(event.getResourceProvider(), SDF_LOC,
                            DefaultVertexFormat.POSITION_COLOR_TEX),
                    instance -> sdfShader = instance);
        } catch (IOException e) {
            TaczDynamicReticle.LOGGER.error("[TDR] SDF shader load failed, falling back to flat fill", e);
        }
    }

    /** registerShader 成功才会回调注入实例；null = 加载失败走回退 */
    public static boolean sdfReady() {
        return sdfShader != null;
    }

    /** 绑定 SDF 着色器；预乘 alpha 混合（One / OneMinusSrcAlpha），由 shader 输出 * cov */
    public static void bind() {
        RenderSystem.setShader(() -> sdfShader);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.disableCull();
    }
}
