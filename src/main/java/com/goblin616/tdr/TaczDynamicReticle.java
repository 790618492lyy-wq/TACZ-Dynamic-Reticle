package com.goblin616.tdr;

import com.goblin616.tdr.client.TdrSounds;
import com.goblin616.tdr.config.DRConfig;
import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

@Mod(TaczDynamicReticle.MODID)
public class TaczDynamicReticle {
    public static final String MODID = "tacz_dynamic_reticle";
    public static final String VERSION = "1.0.40";
    public static final Logger LOGGER = LogUtils.getLogger();

    public TaczDynamicReticle() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, DRConfig.SPEC, "tacz_dynamic_reticle-client.toml");
        // BF6 命中音效（仅客户端；仅 BF6 模式发声）
        if (net.minecraftforge.fml.loading.FMLEnvironment.dist == net.minecraftforge.api.distmarker.Dist.CLIENT) {
            TdrSounds.registerAll(FMLJavaModLoadingContext.get().getModEventBus());
        }
        LOGGER.info("[TDR] TACZ Dynamic Reticle v{} loading (author: goblin616)", VERSION);
    }
}
