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
import com.mercury.quatview.client.shader.OpticsShaderManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import com.mercury.quatview.client.TacticalHudOverlay;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import com.mercury.quatview.client.PipHudOverlay;
import com.mercury.quatview.client.shader.PipCameraManager;

@Mod(value = QuatView.MODID, dist = Dist.CLIENT)
@EventBusSubscriber(modid = QuatView.MODID, value = Dist.CLIENT)
public class QuatViewClient {
    public QuatViewClient(ModContainer container) {
        NeoForge.EVENT_BUS.addListener(DroneControlHandler::onMovementInput);
        NeoForge.EVENT_BUS.addListener(DroneControlHandler::onClientTick);
        NeoForge.EVENT_BUS.addListener(QuatViewClient::onRenderHand);
        NeoForge.EVENT_BUS.addListener(QuatViewClient::onComputeFov);
        NeoForge.EVENT_BUS.addListener(OpticsShaderManager::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(QuatViewClient::onRenderGuiLayerPre);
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

    private static void onRenderGuiLayerPre(RenderGuiLayerEvent.Pre event) {
        if (QuatViewCameraManager.isOverrideActive()
                && VanillaGuiLayers.CROSSHAIR.equals(event.getName())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(
                ResourceLocation.fromNamespaceAndPath(QuatView.MODID, "tactical_hud"),
                TacticalHudOverlay::render
        );
        event.registerAboveAll(
                ResourceLocation.fromNamespaceAndPath(QuatView.MODID, "debug_hud"),
                DebugHudOverlay::render
        );
        event.registerAboveAll(
                ResourceLocation.fromNamespaceAndPath(QuatView.MODID, "pip_hud"),
                PipHudOverlay::render
        );
    }

    private static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (QuatViewCameraManager.isOverrideActive() && event.usedConfiguredFov())
            event.setFOV(QuatViewCameraManager.getState().fov);
    }

    @SubscribeEvent
    static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> {
            OpticsShaderManager.onResourceReload();
            PipCameraManager.onResourceReload();
        });
    }
}