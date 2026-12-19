package com.mercury.quatview;

import com.mercury.quatview.client.DebugHudOverlay;
import com.mercury.quatview.client.DroneControlHandler;
import com.mercury.quatview.client.ModKeyMappings;
import com.mercury.quatview.client.QuatViewCameraManager;
import com.mercury.quatview.client.renderer.DroneRenderer;
import com.mercury.quatview.entity.ModEntities;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = QuatView.MODID, dist = Dist.CLIENT)
@EventBusSubscriber(modid = QuatView.MODID, value = Dist.CLIENT)
public class QuatViewClient {
    public QuatViewClient(ModContainer container) {
        NeoForge.EVENT_BUS.addListener(DroneControlHandler::onMovementInput);
        NeoForge.EVENT_BUS.addListener(DroneControlHandler::onClientTick);
        NeoForge.EVENT_BUS.addListener(QuatViewClient::onRenderHand);
        NeoForge.EVENT_BUS.addListener(QuatViewClient::onComputeFov);
    }

    private static void onRenderHand(RenderHandEvent event) {
        if (QuatViewCameraManager.isOverrideActive())
            event.setCanceled(true);
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        QuatView.LOGGER.info("QuatView client setup complete.");
    }

    @SubscribeEvent
    static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.DRONE.get(), DroneRenderer::new);
    }

    @SubscribeEvent
    static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        ModKeyMappings.register(event);
    }

    @SubscribeEvent
    static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(
                ResourceLocation.fromNamespaceAndPath(QuatView.MODID, "debug_hud"),
                DebugHudOverlay::render
        );
    }

    private static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (QuatViewCameraManager.isOverrideActive() && event.usedConfiguredFov())
            event.setFOV(QuatViewCameraManager.getState().fov);
    }
}