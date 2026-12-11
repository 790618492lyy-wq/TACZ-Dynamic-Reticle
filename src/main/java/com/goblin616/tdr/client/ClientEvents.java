package com.goblin616.tdr.client;

import com.goblin616.tdr.TaczDynamicReticle;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = TaczDynamicReticle.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class ClientEvents {

    /** 在原版准星之上注册动态准星层 */
    @SubscribeEvent
    public static void onRegisterOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("dynamic_reticle", new ReticleRenderer());
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        // SpreadReader 通过静态 @SubscribeEvent 监听 GunShootEvent，注册到游戏总线
        MinecraftForge.EVENT_BUS.register(SpreadReader.class);
        // 游戏内 MOD 列表『Config』按钮入口（Configured / Forge 扩展点）
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new ConfigScreenHandler.ConfigScreenFactory(
                        (minecraft, parent) -> new ReticleSettingsScreen(parent)));
        TaczDynamicReticle.LOGGER.info("[TDR] Client setup complete; dynamic reticle armed.");
    }
}
