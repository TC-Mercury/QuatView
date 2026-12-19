package com.mercury.quatview.client;

import com.mercury.quatview.api.ICameraTarget;
import com.mercury.quatview.client.shader.OpticsShaderManager;
import com.mercury.quatview.core.camera.CameraState;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.Locale;

/**
 * Top-left live telemetry panel (toggled via H) exposing real-time mathematical diagnostics:
 * camera position, raw unit quaternion components, unit norm |q| (drift verification),
 * basis forward vector, Euler attitude readout, active optic/control modes, speed, FOV, and FPS.
 */
public final class DebugHudOverlay {

    private static final int MARGIN = 8;
    private static final int PADDING = 6;
    private static final int LINE_HEIGHT = 11;
    private static final int PANEL_WIDTH = 224;

    private static final int BG_COLOR = 0xAA0D1117;
    private static final int ACCENT_COLOR = 0xFF00D2EB;
    private static final int HEADER_COLOR = 0xFF00D2EB;
    private static final int TEXT_COLOR = 0xFFE6EDF3;
    private static final int MUTED_COLOR = 0xFF8B949E;

    // Zero-allocation scratch buffers for per-frame telemetry formatting
    private static final Vector3f FWD = new Vector3f();
    private static final Vector3f UP = new Vector3f();
    private static final Vector3f RIGHT = new Vector3f();
    private static final Vector3d PREV_POS = new Vector3d();
    private static final Vector3d CURR_POS = new Vector3d();

    private static boolean visible = true;

    private DebugHudOverlay() {
    }

    public static void toggle() {
        visible = !visible;
    }

    public static boolean isVisible() {
        return visible;
    }

    public static void render(GuiGraphics gui, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (!visible || mc.options.hideGui || !QuatViewCameraManager.isOverrideActive())
            return;

        CameraState state = QuatViewCameraManager.getState();
        Quaternionf q = state.orientation;
        state.getForward(FWD);
        state.getUp(UP);
        state.getRight(RIGHT);

        float norm = (float) Math.sqrt(q.lengthSquared());
        double pitchDeg = Math.toDegrees(Math.asin(Mth.clamp(FWD.y, -1.0f, 1.0f)));
        double yawDeg = Math.toDegrees(Math.atan2(-FWD.x, -FWD.z));
        double rollDeg = Math.toDegrees(Math.atan2(RIGHT.y, UP.y));
        double speedBps = computeTargetSpeedBps();

        String[] lines = {
                String.format(Locale.ROOT, "QUATVIEW TELEMETRY  [%s]", state.mode),
                String.format(Locale.ROOT, "Pos  : %7.2f, %6.2f, %7.2f",
                        state.position.x, state.position.y, state.position.z),
                String.format(Locale.ROOT, "Quat : w%+.3f x%+.3f y%+.3f z%+.3f",
                        q.w, q.x, q.y, q.z),
                String.format(Locale.ROOT, "Norm : |q| = %.5f", norm),
                String.format(Locale.ROOT, "Fwd  : (%+.2f, %+.2f, %+.2f)", FWD.x, FWD.y, FWD.z),
                String.format(Locale.ROOT, "Att  : P%+6.1f  Y%+6.1f  R%+6.1f",
                        pitchDeg, yawDeg, rollDeg),
                String.format(Locale.ROOT, "Optic: %-10s  [G] Cycle", OpticsShaderManager.getMode()),
                String.format(Locale.ROOT, "Ctrl : %-10s  [M] Switch", DroneControlHandler.getFlightMode()),
                String.format(Locale.ROOT, "Vel  : %5.2f b/s   FOV: %.0f   FPS: %d",
                        speedBps, state.fov, mc.getFps())
        };

        int panelHeight = PADDING * 2 + lines.length * LINE_HEIGHT;
        int x0 = MARGIN;
        int y0 = MARGIN;

        gui.fill(x0, y0, x0 + PANEL_WIDTH, y0 + panelHeight, BG_COLOR);
        gui.fill(x0, y0, x0 + 2, y0 + panelHeight, ACCENT_COLOR);

        Font font = mc.font;
        int textX = x0 + PADDING + 2;
        int textY = y0 + PADDING;

        for (int i = 0; i < lines.length; i++) {
            int color = (i == 0) ? HEADER_COLOR : (i == lines.length - 1 ? MUTED_COLOR : TEXT_COLOR);
            gui.drawString(font, lines[i], textX, textY + i * LINE_HEIGHT, color, false);
        }
    }

    private static double computeTargetSpeedBps() {
        ICameraTarget target = QuatViewCameraManager.getMainController().getTarget();
        if (target == null || !target.isCameraTargetValid())
            return 0.0;
        target.getPrevPosition(PREV_POS);
        target.getCurrentPosition(CURR_POS);
        return PREV_POS.distance(CURR_POS) * 20.0;
    }
}