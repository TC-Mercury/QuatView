package com.mercury.quatview.client;

import com.mercury.quatview.core.camera.CameraMode;
import com.mercury.quatview.entity.DroneEntity;
import com.mercury.quatview.network.DroneInputPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import com.mercury.quatview.client.shader.OpticsShaderManager;

import java.util.Comparator;
import java.util.List;

public final class DroneControlHandler {

    private static final double LINK_SEARCH_RADIUS = 64.0;
    private static final float FREE_LOOK_SPEED = 0.08f;

    private static float cachedForward = 0.0f;
    private static float cachedStrafe = 0.0f;
    private static float cachedLift = 0.0f;

    private DroneControlHandler() {
    }

    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!QuatViewCameraManager.isOverrideActive())
            return;

        Input input = event.getInput();

        cachedForward = input.forwardImpulse;
        cachedStrafe = -input.leftImpulse;
        cachedLift = (input.jumping ? 1.0f : 0.0f) - (input.shiftKeyDown ? 1.0f : 0.0f);

        input.forwardImpulse = 0.0f;
        input.leftImpulse = 0.0f;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;

        if (mc.level == null || player == null) {
            QuatViewCameraManager.clearTarget();
            OpticsShaderManager.reset();
            return;
        }

        while (ModKeyMappings.TOGGLE_LINK.consumeClick()) {
            toggleDroneLink(player);
        }

        while (ModKeyMappings.CYCLE_MODE.consumeClick()) {
            if (QuatViewCameraManager.isOverrideActive()) {
                QuatViewCameraManager.cycleMode();
                player.displayClientMessage(
                        Component.literal("QuatView Mode: " + QuatViewCameraManager.getMode()), true);
            }
        }

        while (ModKeyMappings.CYCLE_VISION.consumeClick()) {
            if (QuatViewCameraManager.isOverrideActive()) {
                OpticsShaderManager.cycleMode();
                player.displayClientMessage(
                        Component.literal("QuatView Optics: " + OpticsShaderManager.getMode()), true);
            }
        }

        while (ModKeyMappings.TOGGLE_HUD.consumeClick()) {
            DebugHudOverlay.toggle();
        }

        if (!(QuatViewCameraManager.getMainController().getTarget() instanceof DroneEntity drone))
            return;

        if (!drone.isCameraTargetValid()) {
            QuatViewCameraManager.clearTarget();
            OpticsShaderManager.reset();
            return;
        }

        if (mc.screen != null) {
            PacketDistributor.sendToServer(new DroneInputPayload(drone.getId(), 0, 0, 0, 0, 0, 0));
            return;
        }

        float pitch = axis(ModKeyMappings.PITCH_UP.isDown(), ModKeyMappings.PITCH_DOWN.isDown());
        float yaw = axis(ModKeyMappings.YAW_LEFT.isDown(), ModKeyMappings.YAW_RIGHT.isDown());
        float roll = axis(ModKeyMappings.ROLL_LEFT.isDown(), ModKeyMappings.ROLL_RIGHT.isDown());

        if (QuatViewCameraManager.getMode() == CameraMode.FREE_LOOK) {
            QuatViewCameraManager.getMainController()
                    .addFreeLookInput(yaw * FREE_LOOK_SPEED, pitch * FREE_LOOK_SPEED);
            pitch = 0.0f;
            yaw = 0.0f;
        }

        PacketDistributor.sendToServer(new DroneInputPayload(
                drone.getId(), cachedForward, cachedStrafe, cachedLift, pitch, yaw, roll));
    }

    private static void toggleDroneLink(LocalPlayer player) {
        if (QuatViewCameraManager.getMainController().getTarget() instanceof DroneEntity active) {
            PacketDistributor.sendToServer(new DroneInputPayload(active.getId(), 0, 0, 0, 0, 0, 0));
            QuatViewCameraManager.clearTarget();
            OpticsShaderManager.reset();
            player.displayClientMessage(Component.literal("QuatView: Drone disconnected"), true);
            return;
        }

        AABB searchBox = player.getBoundingBox().inflate(LINK_SEARCH_RADIUS);
        List<DroneEntity> drones = player.level().getEntitiesOfClass(DroneEntity.class, searchBox);
        drones.stream()
                .min(Comparator.comparingDouble(d -> d.distanceToSqr(player)))
                .ifPresentOrElse(
                        nearest -> {
                            QuatViewCameraManager.setTarget(nearest);
                            player.displayClientMessage(
                                    Component.literal("QuatView: Linked (" + QuatViewCameraManager.getMode() + ")"),
                                    true);
                        },
                        () -> player.displayClientMessage(
                                Component.literal("QuatView: No drone within 64 blocks"), true)
                );
    }

    private static float axis(boolean positive, boolean negative) {
        return (positive ? 1.0f : 0.0f) - (negative ? 1.0f : 0.0f);
    }
}