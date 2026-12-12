package com.example.irgrip;

import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;

@Mod(IRGrip.MODID)
public class IRGrip {
    public static final String MODID = "irgrip";

    public IRGrip() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, GripConfig.SPEC);
    }
}
