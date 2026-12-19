package com.mercury.quatview.client.shader;

import com.mercury.quatview.QuatView;
import com.mercury.quatview.client.QuatViewCameraManager;
import com.mercury.quatview.core.camera.VisionMode;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

public final class OpticsShaderManager {

    static final ResourceLocation OPTICS_CHAIN_ID =
            ResourceLocation.fromNamespaceAndPath(QuatView.MODID, "shaders/post/optics.json");

    private static VisionMode mode = VisionMode.OFF;
    private static PostChain postChain;
    private static int lastWidth = -1;
    private static int lastHeight = -1;
    private static volatile boolean needsReload = true;
    private static boolean loadFailed = false;
    private static final long START_NANOS = System.nanoTime();

    private OpticsShaderManager() {
    }

    public static VisionMode getMode() {
        return mode;
    }

    public static void setMode(VisionMode newMode) {
        if (newMode != null)
            mode = newMode;
    }

    public static void cycleMode() {
        mode = mode.next();
    }

    public static void reset() {
        mode = VisionMode.OFF;
    }

    public static void onResourceReload() {
        needsReload = true;
        loadFailed = false;
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL)
            return;

        if (PipCameraManager.isRenderingPip()) {
            PipCameraManager.processPipOptics(event);
            return;
        }

        if (!QuatViewCameraManager.isOverrideActive() || mode == VisionMode.OFF)
            return;

        Minecraft mc = Minecraft.getInstance();
        RenderTarget mainTarget = mc.getMainRenderTarget();

        if (needsReload)
            reloadChain(mc, mainTarget);

        if (postChain == null || loadFailed)
            return;

        if (mainTarget.width != lastWidth || mainTarget.height != lastHeight) {
            postChain.resize(mainTarget.width, mainTarget.height);
            lastWidth = mainTarget.width;
            lastHeight = mainTarget.height;
        }

        float elapsedSeconds = (float) ((System.nanoTime() - START_NANOS) * 1.0e-9);
        float farPlane = mc.gameRenderer.getDepthFar();

        postChain.setUniform("VisionMode", mode.getShaderId());
        postChain.setUniform("Time", elapsedSeconds);
        postChain.setUniform("NearPlane", GameRenderer.PROJECTION_Z_NEAR);
        postChain.setUniform("FarPlane", farPlane);

        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.resetTextureMatrix();

        postChain.process(event.getPartialTick().getGameTimeDeltaTicks());
        mainTarget.bindWrite(false);
    }

    private static void reloadChain(Minecraft mc, RenderTarget mainTarget) {
        needsReload = false;
        if (postChain != null) {
            postChain.close();
            postChain = null;
        }
        try {
            postChain = new PostChain(
                    mc.getTextureManager(),
                    mc.getResourceManager(),
                    mainTarget,
                    OPTICS_CHAIN_ID
            );
            postChain.resize(mainTarget.width, mainTarget.height);
            lastWidth = mainTarget.width;
            lastHeight = mainTarget.height;
            loadFailed = false;
            QuatView.LOGGER.info("QuatView optics post-processing chain loaded.");
        } catch (Exception e) {
            loadFailed = true;
            QuatView.LOGGER.error("Failed to load QuatView optics shader chain", e);
        }
    }
}