package com.mercury.quatview.api;

import com.mercury.quatview.core.camera.CameraMode;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/**
 * Engine-agnostic contract for any 6-DoF entity that QuatView can attach to.
 *
 * All getters write into caller-supplied buffers instead of returning new instances
 * so the camera pipeline stays strictly zero-allocation inside the render loop.
 */
public interface ICameraTarget {

    /** Writes the target's world position from the previous physics tick (20 TPS). */
    void getPrevPosition(Vector3d out);

    /** Writes the target's world position from the current physics tick. */
    void getCurrentPosition(Vector3d out);

    /** Writes the target's unit quaternion orientation from the previous tick. */
    void getPrevOrientation(Quaternionf out);

    /** Writes the target's unit quaternion orientation from the current tick. */
    void getCurrentOrientation(Quaternionf out);

    /**
     * Writes the desired camera offset in the target's local space
     * (-Z forward, +Y up, +X right) for the active camera mode.
     */
    void getLocalCameraOffset(CameraMode mode, Vector3d out);

    /** Returns false once the target is removed, dead, or unloaded. */
    boolean isCameraTargetValid();
}