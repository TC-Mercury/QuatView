package com.mercury.quatview.core.camera;

/**
 * Post-processing optical sensor modes shared between the main screen and the PiP nose camera.
 * shaderId is uploaded directly to the VisionMode uniform in optics.fsh.
 */
public enum VisionMode {
    OFF(0.0f),
    FLIR_WHOT(1.0f),
    FLIR_IRON(2.0f),
    DEPTH(3.0f),
    SOBEL(4.0f);

    private static final VisionMode[] VALUES = values();
    private final float shaderId;

    VisionMode(float shaderId) {
        this.shaderId = shaderId;
    }

    public float getShaderId() {
        return shaderId;
    }

    public VisionMode next() {
        return VALUES[(ordinal() + 1) % VALUES.length];
    }
}