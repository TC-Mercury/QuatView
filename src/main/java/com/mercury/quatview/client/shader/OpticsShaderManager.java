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

/**
 * Manages the full-screen GLSL post-processing chain (optics.json / optics.fsh)
 * for the main viewport and delegates to PipCameraManager during off-screen PiP passes.
 *
 * Hooked at RenderLevelStageEvent.Stage.AFTER_LEVEL so the optical filter processes
 * the complete 3D world (terrain, entities, sky, water) while leaving the 2D HUD crisp on top.
 */
public final class OpticsShaderManager {

    // Package-private so PipCameraManager reuses the exact same multi-pass shader definition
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

    /** Flags the PostChain for safe rebuild on the render thread after a resource pack reload (F3+T). */
    public static void onResourceReload() {
        needsReload = true;
        loadFailed = false;
    }

    /**
     * Runs once the 3D scene finishes rendering into the active RenderTarget.
     * Routes off-screen PiP passes to PipCameraManager so the main screen and nose camera
     * can run completely independent optical modes simultaneously.
     */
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

        // Keep internal ping-pong FBO attachments synchronized with window resizing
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

        // Full-screen post pass overwrites every pixel cleanly without depth testing or alpha blending
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.resetTextureMatrix();

        postChain.process(event.getPartialTick().getGameTimeDeltaTicks());
        // PostChain leaves its internal swap target bound; rebind mainTarget for subsequent GUI rendering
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