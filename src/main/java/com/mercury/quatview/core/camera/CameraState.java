package com.mercury.quatview.core.camera;

import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

public final class CameraState {
    public final Vector3d position = new Vector3d();
    public final Quaternionf orientation = new Quaternionf();
    public float fov = 70.0f;
    public CameraMode mode = CameraMode.CHASE;

    public void reset(){
        position.zero();
        orientation.identity();
        fov = 70.0f;
        mode = CameraMode.CHASE;
    }

    public void copyFrom(CameraState other){
        this.position.set(other.position);
        this.orientation.set(other.orientation);
        this.fov = other.fov;
        this.mode = other.mode;
    }

    public Vector3f getForward(Vector3f out){
        return orientation.transform(out.set(0.0f, 0.0f, -1.0f));
    }
    public Vector3f getUp(Vector3f out){
        return orientation.transform(out.set(0.0f, 1.0f, 0.0f));
    }
    public Vector3f getRight(Vector3f out){
        return orientation.transform(out.set(1.0f, 0.0f, 0.0f));
    }
}
