package com.mercury.quatview.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Central registry for all QuatView client key bindings exposed in Minecraft's Controls menu.
 */
public final class ModKeyMappings {

    private static final String CATEGORY = "key.categories.quatview";

    public static final KeyMapping TOGGLE_LINK = create("key.quatview.toggle_link", GLFW.GLFW_KEY_R);
    public static final KeyMapping CYCLE_MODE  = create("key.quatview.cycle_mode",  GLFW.GLFW_KEY_V);
    public static final KeyMapping PITCH_UP    = create("key.quatview.pitch_up",    GLFW.GLFW_KEY_UP);
    public static final KeyMapping PITCH_DOWN  = create("key.quatview.pitch_down",  GLFW.GLFW_KEY_DOWN);
    public static final KeyMapping YAW_LEFT    = create("key.quatview.yaw_left",    GLFW.GLFW_KEY_LEFT);
    public static final KeyMapping YAW_RIGHT   = create("key.quatview.yaw_right",   GLFW.GLFW_KEY_RIGHT);
    public static final KeyMapping ROLL_LEFT   = create("key.quatview.roll_left",   GLFW.GLFW_KEY_Z);
    public static final KeyMapping ROLL_RIGHT  = create("key.quatview.roll_right",  GLFW.GLFW_KEY_C);
    public static final KeyMapping TOGGLE_HUD = create("key.quatview.toggle_hud", GLFW.GLFW_KEY_H);
    public static final KeyMapping CYCLE_VISION = create("key.quatview.cycle_vision", GLFW.GLFW_KEY_G);
    public static final KeyMapping TOGGLE_FLIGHT_MODE = create("key.quatview.toggle_flight_mode", GLFW.GLFW_KEY_M);
    public static final KeyMapping TOGGLE_PIP = create("key.quatview.toggle_pip", GLFW.GLFW_KEY_P);
    public static final KeyMapping CYCLE_PIP_VISION = create("key.quatview.cycle_pip_vision", GLFW.GLFW_KEY_O);

    private ModKeyMappings() {
    }

    private static KeyMapping create(String name, int keyCode) {
        return new KeyMapping(name, InputConstants.Type.KEYSYM, keyCode, CATEGORY);
    }

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_LINK);
        event.register(CYCLE_MODE);
        event.register(PITCH_UP);
        event.register(PITCH_DOWN);
        event.register(YAW_LEFT);
        event.register(YAW_RIGHT);
        event.register(ROLL_LEFT);
        event.register(ROLL_RIGHT);
        event.register(TOGGLE_HUD);
        event.register(CYCLE_VISION);
        event.register(TOGGLE_FLIGHT_MODE);
        event.register(TOGGLE_PIP);
        event.register(CYCLE_PIP_VISION);
    }
}