package com.example.irgrip;

import net.minecraft.client.KeyMapping;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = IRGrip.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class GripModEvents {
    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent e) {
        e.register(GripClient.TOGGLE);
        e.register(GripClient.DEBUG_KEY);
    }
}
