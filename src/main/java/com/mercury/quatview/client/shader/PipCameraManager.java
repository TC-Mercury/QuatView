package com.mercury.quatview.client.shader;

import com.mercury.quatview.QuatView;
import com.mercury.quatview.client.QuatViewCameraManager;
import com.mercury.quatview.core.camera.CameraMode;
import com.mercury.quatview.core.camera.VisionMode;
import com.mercury.quatview.mixin.MinecraftAccessor;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.PostChain;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.opengl.GL11;

/**
 * Off-screen Framebuffer Object (FBO) manager for the Picture-in-Picture (PiP) nose camera.
 *
 * Each frame before the main scene renders (hooked via GameRendererMixin), this class swaps
 * Minecraft's mainRenderTarget to a 1/3-scale off-screen TextureTarget (color + depth attachments),
 * renders a complete second camera pass from the drone's nose (COCKPIT), runs an independent
 * optical PostChain on it, and restores the primary RenderTarget and projection matrix.
 */
public final class PipCameraManager {

    // Clamp off-screen FBO dimensions: 1/3 scale (~1/9th pixel load) keeps frame rate high
    private static final int MIN_WIDTH = 256;
    private static final int MAX_WIDTH = 640;
    private static final int MIN_HEIGHT = 144;
    private static final int MAX_HEIGHT = 360;

    private static boolean enabled = true;
    private static VisionMode visionMode = VisionMode.FLIR_WHOT;

    private static TextureTarget pipTarget;
    private static PostChain pipPostChain;
    private static boolean renderingPip = false;
    private static boolean hasValidFrame = false;
    private static volatile boolean needsChainReload = true;
    private static boolean chainLoadFailed = false;
    private static final long START_NANOS = System.nanoTime();

    private PipCameraManager() {
    }

    /** True strictly while the nested off-screen nose camera pass is executing. */
    public static boolean isRenderingPip() {
        return renderingPip;
    }

    /** Used by RenderTargetMixin to lock glViewport whenever Minecraft rebinds pipTarget with setViewport=false. */
    public static boolean isPipTarget(RenderTarget target) {
        return renderingPip && target != null && target == pipTarget;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void toggle() {
        enabled = !enabled;
        if (!enabled)
            hasValidFrame = false;
    }

    public static VisionMode getVisionMode() {
        return visionMode;
    }

    public static void cycleVisionMode() {
        visionMode = visionMode.next();
    }

    /** Marks the cached FBO texture stale when switching or disconnecting targets. */
    public static void invalidateFrame() {
        hasValidFrame = false;
    }

    public static void onResourceReload() {
        needsChainReload = true;
        chainLoadFailed = false;
    }

    /** Suppresses the PiP monitor automatically when the main camera is already in COCKPIT mode. */
    public static boolean shouldShowOverlay() {
        return enabled
                && hasValidFrame
                && pipTarget != null
                && QuatViewCameraManager.isOverrideActive()
                && QuatViewCameraManager.getMode() != CameraMode.COCKPIT;
    }

    /** Returns the raw OpenGL color texture handle of the off-screen FBO for HUD blitting. */
    public static int getColorTextureId() {
        return pipTarget != null ? pipTarget.getColorTextureId() : -1;
    }

    public static float getAspectRatio() {
        if (pipTarget == null || pipTarget.height <= 0)
            return 16.0f / 9.0f;
        return (float) pipTarget.width / (float) pipTarget.height;
    }

    /**
     * Executes the nested off-screen render-to-texture pass into pipTarget.
     * Re-entrancy is guarded by renderingPip so GameRendererMixin does not recurse infinitely.
     */
    public static void renderPipIfActive(
            Minecraft mc,
            GameRenderer gameRenderer,
            DeltaTracker deltaTracker
    ) {
        if (renderingPip)
            return;

        if (!enabled
                || mc.level == null
                || mc.player == null
                || mc.options.hideGui
                || !QuatViewCameraManager.isOverrideActive()
                || QuatViewCameraManager.getMode() == CameraMode.COCKPIT) {
            hasValidFrame = false;
            return;
        }

        RenderTarget mainTarget = mc.getMainRenderTarget();
        int targetW = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, mainTarget.width / 3));
        int targetH = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, mainTarget.height / 3));
        ensureTarget(targetW, targetH);

        renderingPip = true;
        RenderSystem.backupProjectionMatrix();
        try {
            ((MinecraftAccessor) mc).quatview$setMainRenderTarget(pipTarget);
            pipTarget.clear(Minecraft.ON_OSX);
            pipTarget.bindWrite(true);

            gameRenderer.renderLevel(deltaTracker);

            // Minecraft clears sky/clouds with alpha=0, which causes position_tex.fsh to discard those pixels.
            // Masking RGB off and clearing only the alpha channel forces alpha=1.0 in a single GPU call.
            pipTarget.bindWrite(false);
            RenderSystem.colorMask(false, false, false, true);
            // Yes, I am manually nuking the alpha channel. Leave me alone.
            RenderSystem.clearColor(0.0f, 0.0f, 0.0f, 1.0f);
            RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);

            hasValidFrame = true;
        } finally {
            // Always restore color mask, primary FBO, and projection even if a render exception occurs
            RenderSystem.colorMask(true, true, true, true);
            ((MinecraftAccessor) mc).quatview$setMainRenderTarget(mainTarget);
            mainTarget.bindWrite(true);
            RenderSystem.restoreProjectionMatrix();
            renderingPip = false;
        }
    }

    /** Runs the dedicated PiP PostChain at the end of the off-screen level pass (AFTER_LEVEL). */
    static void processPipOptics(RenderLevelStageEvent event) {
        if (visionMode == VisionMode.OFF || pipTarget == null)
            return;

        Minecraft mc = Minecraft.getInstance();
        if (needsChainReload)
            reloadPipChain(mc);

        if (pipPostChain == null || chainLoadFailed)
            return;

        float elapsedSeconds = (float) ((System.nanoTime() - START_NANOS) * 1.0e-9);
        float farPlane = mc.gameRenderer.getDepthFar();

        pipPostChain.setUniform("VisionMode", visionMode.getShaderId());
        pipPostChain.setUniform("Time", elapsedSeconds);
        pipPostChain.setUniform("NearPlane", GameRenderer.PROJECTION_Z_NEAR);
        pipPostChain.setUniform("FarPlane", farPlane);

        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.resetTextureMatrix();

        pipPostChain.process(event.getPartialTick().getGameTimeDeltaTicks());
        pipTarget.bindWrite(false);
    }

    private static void ensureTarget(int width, int height) {
        if (pipTarget == null) {
            pipTarget = new TextureTarget(width, height, true, Minecraft.ON_OSX);
            needsChainReload = true;
        } else if (pipTarget.width != width || pipTarget.height != height) {
            pipTarget.resize(width, height, Minecraft.ON_OSX);
            if (pipPostChain != null)
                pipPostChain.resize(width, height);
        }
    }

    private static void reloadPipChain(Minecraft mc) {
        needsChainReload = false;
        if (pipPostChain != null) {
            pipPostChain.close();
            pipPostChain = null;
        }
        try {
            pipPostChain = new PostChain(
                    mc.getTextureManager(),
                    mc.getResourceManager(),
                    pipTarget,
                    OpticsShaderManager.OPTICS_CHAIN_ID
            );
            pipPostChain.resize(pipTarget.width, pipTarget.height);
            chainLoadFailed = false;
            QuatView.LOGGER.info("QuatView PiP off-screen optics chain loaded ({}x{}).",
                    pipTarget.width, pipTarget.height);
        } catch (Exception e) {
            chainLoadFailed = true;
            QuatView.LOGGER.error("Failed to load QuatView PiP optics chain", e);
        }
    }
}