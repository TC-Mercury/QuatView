package com.mercury.quatview.client;

import com.mercury.quatview.client.shader.OpticsShaderManager;
import com.mercury.quatview.core.camera.CameraMode;
import com.mercury.quatview.core.camera.CameraState;
import com.mercury.quatview.core.camera.FlightControlMode;
import com.mercury.quatview.core.camera.VisionMode;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Avionics-style 2D tactical HUD layer drawn crisp above post-processing shaders.
 *
 * Uses the camera's live vertical FOV to compute the exact pinhole focal length in pixels:
 *   f_px = (H / 2) / tan(FOV / 2)
 * This locks both the roll-stabilized artificial horizon pitch ladder and the 3D MOUSE_AIM
 * target reticle accurately onto real-world directions even as dynamic FOV shifts with speed.
 */
public final class TacticalHudOverlay {

    private static final int LADDER_CLIP_PX = 54;
    private static final int[] PITCH_RUNGS = { -60, -45, -30, -15, 0, 15, 30, 45, 60 };
    private static final double MAX_VISIBLE_DELTA_RAD = Math.toRadians(55.0);

    // Zero-allocation scratch buffers
    private static final Vector3f FWD = new Vector3f();
    private static final Vector3f UP = new Vector3f();
    private static final Vector3f RIGHT = new Vector3f();
    private static final Quaternionf ROT_Z = new Quaternionf();
    private static final Vector3f AIM_DIR = new Vector3f();
    private static final Quaternionf INV_ROT = new Quaternionf();

    private TacticalHudOverlay() {
    }

    public static void render(GuiGraphics gui, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || !QuatViewCameraManager.isOverrideActive())
            return;

        CameraState state = QuatViewCameraManager.getState();
        state.getForward(FWD);
        state.getUp(UP);
        state.getRight(RIGHT);

        double pitchRad = Math.asin(Mth.clamp(FWD.y, -1.0f, 1.0f));
        float rollRad = (float) Math.atan2(RIGHT.y, UP.y);

        int cx = gui.guiWidth() / 2;
        int cy = gui.guiHeight() / 2;

        // Exact optical focal length in GUI pixels for current dynamic vertical FOV
        double halfFovRad = Math.toRadians(state.fov * 0.5);
        double focalLenPx = (gui.guiHeight() * 0.5) / Math.tan(halfFovRad);

        int primary = pickPrimaryColor();
        int secondary = (primary & 0x00FFFFFF) | 0x88000000;
        Font font = mc.font;

        // 1. Artificial horizon & pitch ladder rotated around screen center by camera roll
        PoseStack pose = gui.pose();
        pose.pushPose();
        pose.translate(cx, cy, 0.0f);
        pose.mulPose(ROT_Z.rotationZ(rollRad));

        for (int deg : PITCH_RUNGS) {
            double deltaRad = pitchRad - Math.toRadians(deg);
            if (Math.abs(deltaRad) > MAX_VISIBLE_DELTA_RAD)
                continue;

            // Perspective projection of pitch rung onto screen Y: y = f_px * tan(pitch - rung)
            int y = (int) Math.round(focalLenPx * Math.tan(deltaRad));
            if (Math.abs(y) > LADDER_CLIP_PX)
                continue;

            if (deg == 0) {
                // 0-degree horizon bar
                gui.fill(-56, y, -18, y + 1, primary);
                gui.fill( 18, y,  56, y + 1, primary);
                gui.fill(-56, y, -55, y + 4, primary);
                gui.fill( 55, y,  56, y + 4, primary);
            } else if (deg > 0) {
                // Positive climb rungs: solid bars with ticks pointing toward the horizon
                gui.fill(-32, y, -16, y + 1, secondary);
                gui.fill( 16, y,  32, y + 1, secondary);
                gui.fill(-32, y, -31, y + 4, secondary);
                gui.fill( 31, y,  32, y + 4, secondary);
                drawRungLabel(gui, font, Integer.toString(deg), 35, y - 2, secondary);
            } else {
                // Negative dive rungs: dashed bars with upward ticks pointing toward the horizon
                gui.fill(-32, y, -25, y + 1, secondary);
                gui.fill(-22, y, -16, y + 1, secondary);
                gui.fill( 16, y,  22, y + 1, secondary);
                gui.fill( 25, y,  32, y + 1, secondary);
                gui.fill(-32, y - 3, -31, y + 1, secondary);
                gui.fill( 31, y - 3,  32, y + 1, secondary);
                drawRungLabel(gui, font, Integer.toString(deg), 35, y - 2, secondary);
            }
        }
        pose.popPose();

        // 2. Fixed center aircraft bore-sight reference symbol
        gui.fill(cx - 11, cy, cx - 4, cy + 1, primary);
        gui.fill(cx + 5,  cy, cx + 12, cy + 1, primary);
        gui.fill(cx - 4,  cy, cx - 3, cy + 3, primary);
        gui.fill(cx + 4,  cy, cx + 5, cy + 3, primary);
        gui.fill(cx,      cy, cx + 1, cy + 1, primary);

        // 3. Pinhole projection of the 3D MOUSE_AIM target ray into screen coordinates
        if (DroneControlHandler.getFlightMode() == FlightControlMode.MOUSE_AIM
                && state.mode != CameraMode.FREE_LOOK) {
            DroneControlHandler.getAimDirection(AIM_DIR);
            // Transform world-space aim ray into camera-local space via conjugate quaternion
            INV_ROT.set(state.orientation).conjugate();
            INV_ROT.transform(AIM_DIR);

            // Project only when the aim vector is in front of the camera (-Z forward)
            if (AIM_DIR.z < -0.05f) {
                int ax = cx + (int) Math.round(focalLenPx * (AIM_DIR.x / -AIM_DIR.z));
                int ay = cy - (int) Math.round(focalLenPx * (AIM_DIR.y / -AIM_DIR.z));
                ax = Mth.clamp(ax, 14, gui.guiWidth() - 14);
                ay = Mth.clamp(ay, 14, gui.guiHeight() - 14);

                // Open 10x10 pixel-art square reticle + center dot matching Minecraft's aesthetic
                int aimColor = 0xEEFFE478;
                gui.fill(ax - 3, ay - 5, ax + 4, ay - 4, aimColor);
                gui.fill(ax - 3, ay + 4, ax + 4, ay + 5, aimColor);
                gui.fill(ax - 5, ay - 3, ax - 4, ay + 4, aimColor);
                gui.fill(ax + 4, ay - 3, ax + 5, ay + 4, aimColor);
                gui.fill(ax,     ay,     ax + 1, ay + 1, aimColor);
            }
        }
    }

    private static void drawRungLabel(GuiGraphics gui, Font font, String text, int x, int y, int color) {
        PoseStack pose = gui.pose();
        pose.pushPose();
        pose.translate(x, y, 0.0f);
        pose.scale(0.6f, 0.6f, 1.0f);
        gui.drawString(font, text, 0, 0, color, false);
        pose.popPose();
    }

    /** Adapts HUD ink color to keep contrast high against Sobel cyan and Ironbow palettes. */
    private static int pickPrimaryColor() {
        VisionMode mode = OpticsShaderManager.getMode();
        if (mode == VisionMode.SOBEL)
            return 0xEEFFF5D6;
        if (mode == VisionMode.FLIR_IRON)
            return 0xEECCF9FF;
        return 0xCC00E5FF;
    }
}