package com.mercury.quatview.core.camera;

import com.mercury.quatview.api.ICameraTarget;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

public final class CameraController {
    private static final float MAX_FREE_LOOK_PITCH = (float)Math.toRadians(85.0);
    private static final float QUAT_EPSILON = 1.0e-6f;

    private ICameraTarget target;
    private CameraMode mode = CameraMode.CHASE;
    private final CameraState state = new CameraState();

    //Free look degrees (radian)
    private float freeLookYaw = 0.0f;
    private float freeLookPitch = 0.0f;

    private final Vector3d prevPos = new Vector3d();
    private final Vector3d currPos = new Vector3d();
    private final Vector3d interpPos = new Vector3d();
    private final Vector3d localOffsetD = new Vector3d();
    private final Vector3f offsetScratch = new Vector3f();

    private final Quaternionf prevRot = new Quaternionf();
    private final Quaternionf currRot = new Quaternionf();
    private final Quaternionf interpRot = new Quaternionf();
    private final Quaternionf freeLookRot = new Quaternionf();

    public void setTarget(ICameraTarget target){
        this.target = target;
        resetFreeLook();
        if(target == null) state.reset();
    }

    public ICameraTarget getTarget(){
        return target;
    }

    public boolean hasActiveTarget(){
        return target != null && target.isCameraTargetValid();
    }

    public CameraMode getMode() {
        return mode;
    }

    public void setMode(CameraMode mode){
        if(mode == null)  return;
        this.mode = mode;
        this.state.mode = mode;
        if(mode != CameraMode.FREE_LOOK)  resetFreeLook();
    }

    public void cycleMode(){
        setMode(mode.next());
    }

    public void addFreeLookInput(float deltaYawRad, float deltaPitchRad){
        if(mode != CameraMode.FREE_LOOK)  return;
        freeLookYaw += deltaYawRad;
        freeLookPitch = clamp(freeLookPitch + deltaPitchRad, -MAX_FREE_LOOK_PITCH, MAX_FREE_LOOK_PITCH);
    }

    public void resetFreeLook(){
        freeLookYaw = 0.0f;
        freeLookPitch = 0.0f;
    }

    public CameraState getState(){
        return state;
    }

    public boolean update(float partialTick){
        if(!hasActiveTarget())  return false;
        float t = clamp(partialTick, 0.0f, 1.0f);

        target.getPrevPosition(prevPos);
        target.getCurrentPosition(currPos);
        target.getPrevOrientation(prevRot);
        target.getCurrentOrientation(currRot);
        target.getLocalCameraOffset(mode, localOffsetD);

        safeNormalize(prevRot);
        safeNormalize(currRot);

        prevPos.lerp(currPos, t, interpPos);
        prevRot.slerp(currRot, t, interpRot);

        if (mode == CameraMode.FREE_LOOK) {
            freeLookRot.identity().rotateY(freeLookYaw).rotateX(freeLookPitch);
            interpRot.mul(freeLookRot, state.orientation);
        } else {
            state.orientation.set(interpRot);
        }
        safeNormalize(state.orientation);

        offsetScratch.set((float) localOffsetD.x, (float) localOffsetD.y, (float) localOffsetD.z);
        state.orientation.transform(offsetScratch);

        state.position.set(
                interpPos.x + offsetScratch.x,
                interpPos.y + offsetScratch.y,
                interpPos.z + offsetScratch.z
        );
        state.mode = mode;

        return true;
    }

    private static void safeNormalize(Quaternionf q){
        if (q.lengthSquared() < QUAT_EPSILON)  q.identity();
        else q.normalize();
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
