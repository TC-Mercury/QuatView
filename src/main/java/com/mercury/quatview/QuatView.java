package com.mercury.quatview;

import com.mercury.quatview.entity.ModEntities;
import com.mercury.quatview.network.ModNetwork;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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