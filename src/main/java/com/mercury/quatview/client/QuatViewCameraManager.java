package com.mercury.quatview.client;

import com.mercury.quatview.api.ICameraTarget;
import com.mercury.quatview.client.shader.PipCameraManager;
import com.mercury.quatview.core.camera.CameraController;
import com.mercury.quatview.core.camera.CameraMode;
import com.mercury.quatview.core.camera.CameraState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Client-side facade bridging Minecraft hooks (CameraMixin, FOV event, HUD overlays)
 * to the engine-agnostic CameraController.
 *
 * Maintains a separate zero-allocation PIP_STATE for the off-screen nose camera pass so
 * rendering the second viewpoint never disturbs MAIN_CONTROLLER's spring-damper or dt clock.
 */
public final class QuatViewCameraManager {

    // Narrower optical lens FOV for the nose sensor feed compared to the dynamic third-person chase FOV
    private static final float PIP_OPTICAL_FOV = 60.0f;
    private static final float QUAT_EPSILON = 1.0e-6f;

    private static final CameraController MAIN_CONTROLLER = new CameraController();
    private static final MinecraftCameraRaycaster RAYCASTER = new MinecraftCameraRaycaster();
    private static boolean enabled = true;

    // Dedicated zero-allocation state and scratch buffers for the nested PiP nose camera pass
    private static final CameraState PIP_STATE = new CameraState();
    private static final Vector3d PIP_PREV_POS = new Vector3d();
    private static final Vector3d PIP_CURR_POS = new Vector3d();
    private static final Vector3d PIP_LOCAL_OFFSET = new Vector3d();
    private static final Vector3f PIP_OFFSET_SCRATCH = new Vector3f();
    private static final Quaternionf PIP_PREV_ROT = new Quaternionf();
    private static final Quaternionf PIP_CURR_ROT = new Quaternionf();

    private QuatViewCameraManager() {
    }

    public static CameraController getMainController() {
        return MAIN_CONTROLLER;
    }

    public static void setTarget(ICameraTarget target) {
        MAIN_CONTROLLER.setTarget(target);
        PipCameraManager.invalidateFrame();
    }

    public static void clearTarget() {
        MAIN_CONTROLLER.setTarget(null);
        RAYCASTER.setContext(null, null);
        PipCameraManager.invalidateFrame();
    }

    public static boolean isOverrideActive() {
        return enabled && MAIN_CONTROLLER.hasActiveTarget();
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void cycleMode() {
        MAIN_CONTROLLER.cycleMode();
    }

    public static CameraMode getMode() {
        return MAIN_CONTROLLER.getMode();
    }

    /**
     * Updates whichever camera pass is currently active (PiP nose pass or primary viewport pass).
     * Called directly from CameraMixin at the tail of Camera.setup.
     */
    public static boolean update(BlockGetter level, Entity contextEntity, float partialTick) {
        if (!isOverrideActive())
            return false;

        if (PipCameraManager.isRenderingPip())
            return updatePipState(partialTick);

        RAYCASTER.setContext(level, contextEntity);
        return MAIN_CONTROLLER.update(partialTick, RAYCASTER);
    }

    /** Returns the active pass's CameraState transparently so mixins and FOV hooks need no branching. */
    public static CameraState getState() {
        return PipCameraManager.isRenderingPip() ? PIP_STATE : MAIN_CONTROLLER.getState();
    }

    /**
     * Computes a rigid COCKPIT transform for the off-screen nose camera directly from target snapshots
     * via LERP + SLERP, bypassing spring-damper physics and wall raycasts intentionally.
     */
    private static boolean updatePipState(float partialTick) {
        ICameraTarget target = MAIN_CONTROLLER.getTarget();
        if (target == null || !target.isCameraTargetValid())
            return false;

        float t = Math.max(0.0f, Math.min(1.0f, partialTick));
        target.getPrevPosition(PIP_PREV_POS);
        target.getCurrentPosition(PIP_CURR_POS);
        target.getPrevOrientation(PIP_PREV_ROT);
        target.getCurrentOrientation(PIP_CURR_ROT);
        target.getLocalCameraOffset(CameraMode.COCKPIT, PIP_LOCAL_OFFSET);

        safeNormalize(PIP_PREV_ROT);
        safeNormalize(PIP_CURR_ROT);

        PIP_PREV_POS.lerp(PIP_CURR_POS, t, PIP_STATE.position);
        PIP_PREV_ROT.slerp(PIP_CURR_ROT, t, PIP_STATE.orientation);
        safeNormalize(PIP_STATE.orientation);

        PIP_OFFSET_SCRATCH.set(
                (float) PIP_LOCAL_OFFSET.x,
                (float) PIP_LOCAL_OFFSET.y,
                (float) PIP_LOCAL_OFFSET.z
        );
        PIP_STATE.orientation.transform(PIP_OFFSET_SCRATCH);
        PIP_STATE.position.add(PIP_OFFSET_SCRATCH.x, PIP_OFFSET_SCRATCH.y, PIP_OFFSET_SCRATCH.z);
        PIP_STATE.fov = PIP_OPTICAL_FOV;
        PIP_STATE.mode = CameraMode.COCKPIT;
        return true;
    }

    private static void safeNormalize(Quaternionf q) {
        if (q.lengthSquared() < QUAT_EPSILON)
            q.identity();
        else
            q.normalize();
    }
}