package com.mercury.quatview.core.camera;

/**
 * Available camera rig attachments for an active ICameraTarget:
 * - COCKPIT: rigid first-person nose mount with zero orientation lag.
 * - CHASE: smoothed third-person follow camera with G-force kick and wall avoidance.
 * - FREE_LOOK: 360-degree user-controlled orbit composed on top of the target's attitude.
 */
public enum CameraMode {
    COCKPIT,
    CHASE,
    FREE_LOOK;

    private static final CameraMode[] VALUES = values();

    public CameraMode next(){
        return VALUES[(ordinal() + 1) % VALUES.length];
    }
}