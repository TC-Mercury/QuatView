package com.mercury.quatview.api;

import com.mercury.quatview.core.camera.CameraMode;
import org.joml.Quaternionf;
import org.joml.Vector3d;

public interface ICameraTarget {
    void getPrevPosition(Vector3d out);
    void getCurrentPosition(Vector3d out);
    void getPrevOrientation(Quaternionf out);
    void getCurrentOrientation(Quaternionf out);
    void getLocalCameraOffset(CameraMode mode, Vector3d out);
    boolean isCameraTargetValid();
}
