package com.mercury.quatview.client;

import com.mercury.quatview.client.shader.OpticsShaderManager;
import com.mercury.quatview.client.shader.PipCameraManager;
import com.mercury.quatview.core.camera.CameraMode;
import com.mercury.quatview.core.camera.FlightControlMode;
import com.mercury.quatview.core.camera.QuaternionFlightController;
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
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Comparator;
import java.util.List;

/**
 * Client-side input router bridging keyboard, mouse (via EntityTurnMixin), hotkeys,
 * and QuaternionFlightController to the server-side DroneEntity.
 *
 * While linked to a drone, player movement impulses are captured and zeroed out so the
 * pilot stays stationary on the ground while WASD/Space/Shift and mouse steer the drone.
 */
public final class DroneControlHandler {

    private static final double LINK_SEARCH_RADIUS = 64.0;
    private static final float FREE_LOOK_KEY_SPEED = 0.08f;
    // Vanilla Entity.turn converts mouse delta into degrees at 0.15 deg per unit
    private static final float MOUSE_RAD_PER_UNIT = (float) Math.toRadians(0.15);
    private static final float MOUSE_AIM_SENSITIVITY = 0.35f;
    private static final float FPV_ACRO_SENSITIVITY = 0.55f;

    private static final QuaternionFlightController FLIGHT_CONTROLLER = new QuaternionFlightController();
    private static final Quaternionf PREV_ROT = new Quaternionf();
    private static final Quaternionf CURR_ROT = new Quaternionf();
    private static final Vector3f PD_CMD = new Vector3f();

    private static float cachedForward = 0.0f;
    private static float cachedStrafe = 0.0f;
    private static float cachedLift = 0.0f;

    private DroneControlHandler() {
    }

    public static FlightControlMode getFlightMode() {
        return FLIGHT_CONTROLLER.getMode();
    }

    /** Exposes the 3D world-space aim direction for TacticalHudOverlay's reticle projection. */
    public static void getAimDirection(Vector3f out) {
        FLIGHT_CONTROLLER.getAimDirection(out);
    }

    /**
     * Receives raw mouse deltas intercepted by EntityTurnMixin.
     * Routes them to the 360-deg camera orbit in FREE_LOOK or to the flight controller otherwise.
     */
    public static void onMouseDelta(double yRot, double xRot) {
        if (QuatViewCameraManager.getMode() == CameraMode.FREE_LOOK) {
            float deltaYawRad = (float) (-yRot * MOUSE_RAD_PER_UNIT);
            float deltaPitchRad = (float) (-xRot * MOUSE_RAD_PER_UNIT);
            QuatViewCameraManager.getMainController().addFreeLookInput(deltaYawRad, deltaPitchRad);
            return;
        }

        float scale = (FLIGHT_CONTROLLER.getMode() == FlightControlMode.MOUSE_AIM)
                ? MOUSE_AIM_SENSITIVITY
                : FPV_ACRO_SENSITIVITY;
        float deltaYawRad = (float) (-yRot * MOUSE_RAD_PER_UNIT * scale);
        float deltaPitchRad = (float) (-xRot * MOUSE_RAD_PER_UNIT * scale);
        FLIGHT_CONTROLLER.addMouseInput(deltaYawRad, deltaPitchRad);
    }

    /**
     * Hijacks vanilla player movement input each tick while drone control is active
     * so the player body does not walk off a cliff while flying remotely.
     */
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

    /** Processes hotkeys, computes PD attitude commands, and sends DroneInputPayload at 20 TPS. */
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;

        if (mc.level == null || player == null) {
            QuatViewCameraManager.clearTarget();
            OpticsShaderManager.reset();
            FLIGHT_CONTROLLER.reset();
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

        while (ModKeyMappings.TOGGLE_FLIGHT_MODE.consumeClick()) {
            if (QuatViewCameraManager.isOverrideActive()) {
                FLIGHT_CONTROLLER.toggleMode();
                if (QuatViewCameraManager.getMainController().getTarget() instanceof DroneEntity d) {
                    d.getCurrentOrientation(CURR_ROT);
                    FLIGHT_CONTROLLER.syncTo(CURR_ROT);
                }
                player.displayClientMessage(
                        Component.literal("QuatView Control: " + FLIGHT_CONTROLLER.getMode()), true);
            }
        }

        while (ModKeyMappings.TOGGLE_HUD.consumeClick()) {
            DebugHudOverlay.toggle();
        }

        while (ModKeyMappings.TOGGLE_PIP.consumeClick()) {
            if (QuatViewCameraManager.isOverrideActive()) {
                PipCameraManager.toggle();
                player.displayClientMessage(
                        Component.literal("QuatView PiP: " + (PipCameraManager.isEnabled() ? "ON" : "OFF")), true);
            }
        }

        while (ModKeyMappings.CYCLE_PIP_VISION.consumeClick()) {
            if (QuatViewCameraManager.isOverrideActive() && PipCameraManager.isEnabled()) {
                PipCameraManager.cycleVisionMode();
                player.displayClientMessage(
                        Component.literal("QuatView PiP Optics: " + PipCameraManager.getVisionMode()), true);
            }
        }

        if (!(QuatViewCameraManager.getMainController().getTarget() instanceof DroneEntity drone))
            return;

        if (!drone.isCameraTargetValid()) {
            QuatViewCameraManager.clearTarget();
            OpticsShaderManager.reset();
            FLIGHT_CONTROLLER.reset();
            return;
        }

        drone.getPrevOrientation(PREV_ROT);
        drone.getCurrentOrientation(CURR_ROT);

        // Hold hover and resync aim whenever a GUI screen (pause, chat, inventory) is open
        if (mc.screen != null) {
            FLIGHT_CONTROLLER.syncTo(CURR_ROT);
            PacketDistributor.sendToServer(new DroneInputPayload(drone.getId(), 0, 0, 0, 0, 0, 0));
            return;
        }

        float keyPitch = axis(ModKeyMappings.PITCH_UP.isDown(), ModKeyMappings.PITCH_DOWN.isDown());
        float keyYaw = axis(ModKeyMappings.YAW_LEFT.isDown(), ModKeyMappings.YAW_RIGHT.isDown());
        float manualRoll = axis(ModKeyMappings.ROLL_LEFT.isDown(), ModKeyMappings.ROLL_RIGHT.isDown());

        if (QuatViewCameraManager.getMode() == CameraMode.FREE_LOOK) {
            QuatViewCameraManager.getMainController()
                    .addFreeLookInput(keyYaw * FREE_LOOK_KEY_SPEED, keyPitch * FREE_LOOK_KEY_SPEED);
            keyPitch = 0.0f;
            keyYaw = 0.0f;
        }

        FLIGHT_CONTROLLER.computeCommands(PREV_ROT, CURR_ROT, keyPitch, keyYaw, manualRoll, PD_CMD);

        PacketDistributor.sendToServer(new DroneInputPayload(
                drone.getId(),
                cachedForward,
                cachedStrafe,
                cachedLift,
                PD_CMD.x,
                PD_CMD.y,
                PD_CMD.z
        ));
    }

    /** Links to the closest DroneEntity within LINK_SEARCH_RADIUS, or cleanly disconnects if already linked. */
    private static void toggleDroneLink(LocalPlayer player) {
        if (QuatViewCameraManager.getMainController().getTarget() instanceof DroneEntity active) {
            PacketDistributor.sendToServer(new DroneInputPayload(active.getId(), 0, 0, 0, 0, 0, 0));
            QuatViewCameraManager.clearTarget();
            OpticsShaderManager.reset();
            FLIGHT_CONTROLLER.reset();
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
                            nearest.getCurrentOrientation(CURR_ROT);
                            FLIGHT_CONTROLLER.syncTo(CURR_ROT);
                            player.displayClientMessage(
                                    Component.literal("QuatView: Linked (" + FLIGHT_CONTROLLER.getMode() + ")"),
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