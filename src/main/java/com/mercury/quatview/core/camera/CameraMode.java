package com.mercury.quatview.core.camera;

public enum CameraMode {
    COCKPIT,
    CHASE,
    FREE_LOOK;

    private static final CameraMode[] VALUES = values();
    public CameraMode next(){
        return VALUES[(ordinal() + 1) % VALUES.length];
    }
}
