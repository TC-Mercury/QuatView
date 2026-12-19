package com.mercury.quatview.api;

import org.joml.Vector3d;

/**
 * Decouples collision solving in core.camera from Minecraft's world/level classes.
 * Any voxel or geometry raycaster can plug into CameraController via this single hook.
 */
@FunctionalInterface
public interface ICameraRaycaster {

    /**
     * Traces a segment from start to end and returns the hit distance
     * as a normalized fraction in [0.0, 1.0] (1.0 = unobstructed path).
     */
    double traceFraction(Vector3d from, Vector3d to);
}