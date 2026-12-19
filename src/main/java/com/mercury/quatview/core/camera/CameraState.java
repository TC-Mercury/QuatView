package com.mercury.quatview.core.camera;

import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Mutable snapshot of the resolved camera transform for the current render frame.
 *
 * World position uses double precision to prevent floating-point jitter at large
 * coordinates, while orientation is stored as a unit quaternion (OpenGL right-handed
 * convention: -Z forward, +Y up, +X right) to eliminate Euler gimbal lock completely.
 */
public final class CameraState {
    public final Vector3d position = new Vector3d();
    public final Quaternionf orientation = new Quaternionf();
    public float fov = 70.0f;
    public CameraMode mode = CameraMode.CHASE;

    /** Resets the camera back to world origin, identity rotation, and default FOV. */
    public void reset(){
        position.zero();
        orientation.identity();
        fov = 70.0f;
        mode = CameraMode.CHASE;
    }

    /** Deep-copies another state snapshot without allocating new math objects. */
    public void copyFrom(CameraState other){
        this.position.set(other.position);
        this.orientation.set(other.orientation);
        this.fov = other.fov;
        this.mode = other.mode;
    }

    /** Computes the world-space forward basis vector by rotating local -Z. */
    public Vector3f getForward(Vector3f out){
        return orientation.transform(out.set(0.0f, 0.0f, -1.0f));
    }

    /** Computes the world-space up basis vector by rotating local +Y. */
    public Vector3f getUp(Vector3f out){
        return orientation.transform(out.set(0.0f, 1.0f, 0.0f));
    }

    /** Computes the world-space right basis vector by rotating local +X. */
    public Vector3f getRight(Vector3f out){
        return orientation.transform(out.set(1.0f, 0.0f, 0.0f));
    }
}