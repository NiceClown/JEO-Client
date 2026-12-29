package com.justenoughoritechclient;

import com.justenoughoritechclient.client.ClientBootstrap;
import com.mojang.logging.LogUtils;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

@Mod(value = JustEnoughOritech.MOD_ID, dist = Dist.CLIENT)
public final class JustEnoughOritech {
    public static final String MOD_ID = "just_enough_oritech_client";
    public static final Logger LOGGER = LogUtils.getLogger();

    public JustEnoughOritech(IEventBus bus) {
        ClientBootstrap.register(bus);
    }
}
