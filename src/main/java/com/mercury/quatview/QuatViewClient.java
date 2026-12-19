package com.mercury.quatview;

import com.mercury.quatview.client.DebugHudOverlay;
import com.mercury.quatview.client.DroneControlHandler;
import com.mercury.quatview.client.ModKeyMappings;
import com.mercury.quatview.client.PipHudOverlay;
import com.mercury.quatview.client.QuatViewCameraManager;
import com.mercury.quatview.client.TacticalHudOverlay;
import com.mercury.quatview.client.renderer.DroneRenderer;
import com.mercury.quatview.client.shader.OpticsShaderManager;
import com.mercury.quatview.client.shader.PipCameraManager;
import com.mercury.quatview.entity.ModEntities;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client-only entrypoint registering renderers, GUI overlays, key bindings,
 * dynamic FOV / hand / crosshair overrides, and shader reload hooks.
 */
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

    /** Hides the player's first-person hand/item while viewing through the drone camera. */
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

    /** Suppresses vanilla's center '+' crosshair so it does not clash with the tactical bore-sight. */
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

    /** Feeds QuatView's live speed-reactive (or fixed 60 deg PiP) FOV into Minecraft's projection matrix. */
    private static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (QuatViewCameraManager.isOverrideActive() && event.usedConfiguredFov())
            event.setFOV(QuatViewCameraManager.getState().fov);
    }

    /** Rebuilds both main and PiP PostChain instances cleanly when resource packs reload (F3+T). */
    @SubscribeEvent
    static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> {
            OpticsShaderManager.onResourceReload();
            PipCameraManager.onResourceReload();
        });
    }
}