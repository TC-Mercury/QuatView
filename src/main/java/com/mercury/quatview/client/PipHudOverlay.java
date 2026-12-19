package com.mercury.quatview.client;

import com.mercury.quatview.client.shader.PipCameraManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;

/**
 * Top-right Picture-in-Picture (PiP) monitor displaying the raw OpenGL color texture
 * rendered by PipCameraManager's off-screen TextureTarget FBO.
 */
public final class PipHudOverlay {

    private static final int MARGIN = 8;
    private static final int HEADER_HEIGHT = 11;

    private static final int BORDER_COLOR = 0xCC00D2EB;
    private static final int HEADER_BG = 0xCC0D1117;
    private static final int HEADER_TEXT = 0xFF00D2EB;
    private static final int RETICLE_COLOR = 0xAA00E5FF;

    private PipHudOverlay() {
    }

    public static void render(GuiGraphics gui, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || !PipCameraManager.shouldShowOverlay())
            return;

        int texId = PipCameraManager.getColorTextureId();
        if (texId <= 0)
            return;

        int viewW = Math.max(120, gui.guiWidth() / 4);
        int viewH = Math.max(68, Math.round(viewW / PipCameraManager.getAspectRatio()));

        int x1 = gui.guiWidth() - MARGIN;
        int x0 = x1 - viewW;
        int y0 = MARGIN + HEADER_HEIGHT;
        int y1 = y0 + viewH;

        // 1. Frame border, header bar, and dark fallback backdrop
        gui.fill(x0 - 1, y0 - HEADER_HEIGHT - 1, x1 + 1, y1 + 1, BORDER_COLOR);
        gui.fill(x0, y0 - HEADER_HEIGHT, x1, y0, HEADER_BG);
        gui.fill(x0, y0, x1, y1, 0xFF05080D);

        // Flush GuiGraphics's batched fills before issuing a raw draw call so the backdrop doesn't paint over the FBO quad
        gui.flush();

        // 2. Blit the off-screen FBO color attachment directly onto a screen-space quad.
        // V coordinates are flipped (1 -> 0) because OpenGL textures have origin at bottom-left while GUI space is top-left.
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, texId);
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();

        Matrix4f mat = gui.pose().last().pose();
        BufferBuilder buf = Tesselator.getInstance()
                .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buf.addVertex(mat, x0, y0, 0.0f).setUv(0.0f, 1.0f);
        buf.addVertex(mat, x0, y1, 0.0f).setUv(0.0f, 0.0f);
        buf.addVertex(mat, x1, y1, 0.0f).setUv(1.0f, 0.0f);
        buf.addVertex(mat, x1, y0, 0.0f).setUv(1.0f, 1.0f);
        BufferUploader.drawWithShader(buf.buildOrThrow());

        RenderSystem.enableDepthTest();
        RenderSystem.enableBlend();

        // 3. Scaled header label and nose-sensor center crosshair
        String title = "NOSE CAM [" + PipCameraManager.getVisionMode() + "]  [P/O]";
        PoseStack pose = gui.pose();
        pose.pushPose();
        pose.translate(x0 + 4, y0 - HEADER_HEIGHT + 2.5f, 0.0f);
        pose.scale(0.75f, 0.75f, 1.0f);
        gui.drawString(mc.font, title, 0, 0, HEADER_TEXT, false);
        pose.popPose();

        int mcx = (x0 + x1) / 2;
        int mcy = (y0 + y1) / 2;
        gui.fill(mcx - 6, mcy, mcx - 2, mcy + 1, RETICLE_COLOR);
        gui.fill(mcx + 3, mcy, mcx + 7, mcy + 1, RETICLE_COLOR);
        gui.fill(mcx, mcy - 5, mcx + 1, mcy - 2, RETICLE_COLOR);
        gui.fill(mcx, mcy + 3, mcx + 1, mcy + 6, RETICLE_COLOR);
    }
}