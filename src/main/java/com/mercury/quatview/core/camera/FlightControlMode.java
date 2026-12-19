package com.mercury.quatview.core.camera;

/**
 * Pilot steering schemes for QuaternionFlightController:
 * - MOUSE_AIM: assisted instructor with auto-leveling and turn banking.
 * - FPV_ACRO: raw 6-DoF mouse steering with full aerobatic freedom.
 */
public enum FlightControlMode {
    MOUSE_AIM,
    FPV_ACRO;

    public FlightControlMode toggle() {
        return this == MOUSE_AIM ? FPV_ACRO : MOUSE_AIM;
    }
}