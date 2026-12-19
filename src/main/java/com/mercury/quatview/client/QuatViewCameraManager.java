package com.mercury.quatview.client;

import com.mercury.quatview.api.ICameraTarget;
import com.mercury.quatview.core.camera.CameraController;
import com.mercury.quatview.core.camera.CameraMode;
import com.mercury.quatview.core.camera.CameraState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;

public final class QuatViewCameraManager {

    private static final CameraController MAIN_CONTROLLER = new CameraController();
    private static final MinecraftCameraRaycaster RAYCASTER = new MinecraftCameraRaycaster();
    private static boolean enabled = true;

    private QuatViewCameraManager() {
    }

    public static CameraController getMainController() {
        return MAIN_CONTROLLER;
    }

    public static void setTarget(ICameraTarget target) {
        MAIN_CONTROLLER.setTarget(target);
    }

    public static void clearTarget() {
        MAIN_CONTROLLER.setTarget(null);
        RAYCASTER.setContext(null, null);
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

    public static boolean update(BlockGetter level, Entity contextEntity, float partialTick) {
        if (!isOverrideActive())
            return false;
        RAYCASTER.setContext(level, contextEntity);
        return MAIN_CONTROLLER.update(partialTick, RAYCASTER);
    }

    public static CameraState getState() {
        return MAIN_CONTROLLER.getState();
    }
}