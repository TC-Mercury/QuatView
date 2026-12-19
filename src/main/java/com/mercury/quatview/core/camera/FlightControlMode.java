package com.mercury.quatview.core.camera;

public enum FlightControlMode {
    MOUSE_AIM,
    FPV_ACRO;

    public FlightControlMode toggle() {
        return this == MOUSE_AIM ? FPV_ACRO : MOUSE_AIM;
    }
}