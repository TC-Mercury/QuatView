package com.mercury.quatview;

import com.mercury.quatview.entity.ModEntities;
import com.mercury.quatview.network.ModNetwork;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common entrypoint for the QuatView mod (runs on both logical client and server).
 * Wires shared entity types and C2S flight-control networking onto the mod lifecycle bus.
 */
@Mod(QuatView.MODID)
public class QuatView {
    public static final String MODID = "quatview";
    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);

    public QuatView(IEventBus modEventBus, ModContainer modContainer) {
        ModEntities.register(modEventBus);
        modEventBus.addListener(ModNetwork::register);
        LOGGER.info("QuatView initialized.");
    }
}