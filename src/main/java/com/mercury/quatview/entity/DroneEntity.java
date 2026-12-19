package com.mercury.quatview.entity;

import com.mercury.quatview.api.ICameraTarget;
import com.mercury.quatview.core.camera.CameraMode;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * 6-DoF quaternion-driven quadrotor entity serving as the primary testbed for QuatView.
 *
 * Physics runs authoritatively on the server at 20 TPS: pilot torque inputs integrate into
 * damped body-local angular velocities, which compose onto currOrientation via right-multiplication
 * (q_new = q_old * dq) so pitch, yaw, and roll always act along the drone's own frame without gimbal lock.
 * Clients smoothly interpolate synced positions (lerpTo) and orientations (SLERP).
 */
public class DroneEntity extends Entity implements ICameraTarget {

    // Synchronizes the full unit quaternion to tracking clients via NeoForge/vanilla entity data
    private static final EntityDataAccessor<Quaternionf> DATA_ORIENTATION =
            SynchedEntityData.defineId(DroneEntity.class, EntityDataSerializers.QUATERNION);

    // Vertical center of the drone chassis relative to entity feet position
    private static final double CENTER_Y_OFFSET = 0.175;
    private static final float LINEAR_ACCEL = 0.08f;
    private static final double LINEAR_DRAG = 0.88;
    private static final float ANGULAR_ACCEL = 0.06f;
    private static final float ANGULAR_DRAG = 0.78f;
    private static final float SYNC_EPSILON = 1.0e-5f;

    // Previous and current tick orientations used for sub-tick SLERP by DroneRenderer and CameraController
    private final Quaternionf prevOrientation = new Quaternionf();
    private final Quaternionf currOrientation = new Quaternionf();
    private final Quaternionf lastSyncedOrientation = new Quaternionf();

    // Body-local angular velocities (rad/tick)
    private float pitchVel = 0.0f;
    private float yawVel = 0.0f;
    private float rollVel = 0.0f;

    // Clamped [-1, +1] control inputs received from DroneInputPayload
    private float inputForward = 0.0f;
    private float inputStrafe = 0.0f;
    private float inputLift = 0.0f;
    private float inputPitch = 0.0f;
    private float inputYaw = 0.0f;
    private float inputRoll = 0.0f;

    // Zero-allocation scratch objects for server-side tick integration
    private final Quaternionf deltaRotScratch = new Quaternionf();
    private final Vector3f accelScratch = new Vector3f();

    // Client-side network smoothing parameters
    private static final float CLIENT_ROT_LERP = 0.5f;
    private static final double SNAP_DISTANCE_SQR = 64.0;

    private int posLerpSteps = 0;
    private double lerpX;
    private double lerpY;
    private double lerpZ;
    private boolean hasClientOrientation = false;

    /**
     * Smooths incoming server position packets over at most 3 ticks, snapping immediately
     * if the drone teleported farther than 8 blocks (SNAP_DISTANCE_SQR).
     */
    //I hate this
    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        if (this.distanceToSqr(x, y, z) > SNAP_DISTANCE_SQR || steps <= 0) {
            this.setPos(x, y, z);
            this.posLerpSteps = 0;
            return;
        }
        this.lerpX = x;
        this.lerpY = y;
        this.lerpZ = z;
        this.posLerpSteps = Math.min(steps, 3);
    }

    public DroneEntity(EntityType<?> entityType, Level level) {
        super(entityType, level);
        this.setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_ORIENTATION, new Quaternionf());
    }

    /** Stores normalized pilot control inputs sent by the server network handler. */
    public void setControlInputs(float forward, float strafe, float lift, float pitch, float yaw, float roll) {
        this.inputForward = clampUnit(forward);
        this.inputStrafe = clampUnit(strafe);
        this.inputLift = clampUnit(lift);
        this.inputPitch = clampUnit(pitch);
        this.inputYaw = clampUnit(yaw);
        this.inputRoll = clampUnit(roll);
    }

    @Override
    public void tick() {
        super.tick();
        this.prevOrientation.set(this.currOrientation);

        // Client branch: interpolate synced position and SLERP toward the latest server quaternion
        if (this.level().isClientSide()) {
            if (this.posLerpSteps > 0) {
                double nx = this.getX() + (this.lerpX - this.getX()) / (double) this.posLerpSteps;
                double ny = this.getY() + (this.lerpY - this.getY()) / (double) this.posLerpSteps;
                double nz = this.getZ() + (this.lerpZ - this.getZ()) / (double) this.posLerpSteps;
                --this.posLerpSteps;
                this.setPos(nx, ny, nz);
            }

            Quaternionf serverRot = this.entityData.get(DATA_ORIENTATION);
            if (!this.hasClientOrientation) {
                this.currOrientation.set(serverRot).normalize();
                this.prevOrientation.set(this.currOrientation);
                this.hasClientOrientation = true;
            } else {
                this.currOrientation.slerp(serverRot, CLIENT_ROT_LERP).normalize();
            }
            return;
        }

        // Server branch: integrate damped body-local angular velocities
        this.pitchVel = (this.pitchVel + this.inputPitch * ANGULAR_ACCEL) * ANGULAR_DRAG;
        this.yawVel = (this.yawVel + this.inputYaw * ANGULAR_ACCEL) * ANGULAR_DRAG;
        this.rollVel = (this.rollVel + this.inputRoll * ANGULAR_ACCEL) * ANGULAR_DRAG;

        // Apply incremental local rotation by right-multiplying onto currOrientation and re-normalizing
        if (Math.abs(pitchVel) > 1e-5f || Math.abs(yawVel) > 1e-5f || Math.abs(rollVel) > 1e-5f) {
            this.deltaRotScratch.identity()
                    .rotateY(this.yawVel)
                    .rotateX(this.pitchVel)
                    .rotateZ(this.rollVel);
            this.currOrientation.mul(this.deltaRotScratch).normalize();
        }

        // Only push a network update when orientation actually changed beyond SYNC_EPSILON
        if (!this.currOrientation.equals(this.lastSyncedOrientation, SYNC_EPSILON)) {
            this.lastSyncedOrientation.set(this.currOrientation);
            this.entityData.set(DATA_ORIENTATION, new Quaternionf(this.currOrientation));
        }

        // Transform local thrust vector (-Z forward, +Y lift, +X strafe) into world space
        this.accelScratch.set(
                this.inputStrafe * LINEAR_ACCEL,
                this.inputLift * LINEAR_ACCEL,
                -this.inputForward * LINEAR_ACCEL
        );
        this.currOrientation.transform(this.accelScratch);

        Vec3 vel = this.getDeltaMovement()
                .add(this.accelScratch.x, this.accelScratch.y, this.accelScratch.z)
                .scale(LINEAR_DRAG);

        // Zero out tiny floating-point creep so the drone comes to a clean hover
        if (vel.lengthSqr() < 1.0e-7)
            vel = Vec3.ZERO;

        this.setDeltaMovement(vel);
        this.move(MoverType.SELF, vel);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("RotW")) {
            this.currOrientation.set(
                    tag.getFloat("RotX"),
                    tag.getFloat("RotY"),
                    tag.getFloat("RotZ"),
                    tag.getFloat("RotW")
            ).normalize();
            this.prevOrientation.set(this.currOrientation);
            this.lastSyncedOrientation.set(this.currOrientation);
            this.entityData.set(DATA_ORIENTATION, new Quaternionf(this.currOrientation));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putFloat("RotX", this.currOrientation.x);
        tag.putFloat("RotY", this.currOrientation.y);
        tag.putFloat("RotZ", this.currOrientation.z);
        tag.putFloat("RotW", this.currOrientation.w);
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public void getPrevPosition(Vector3d out) {
        out.set(this.xo, this.yo + CENTER_Y_OFFSET, this.zo);
    }

    @Override
    public void getCurrentPosition(Vector3d out) {
        out.set(this.getX(), this.getY() + CENTER_Y_OFFSET, this.getZ());
    }

    @Override
    public void getPrevOrientation(Quaternionf out) {
        out.set(this.prevOrientation);
    }

    @Override
    public void getCurrentOrientation(Quaternionf out) {
        out.set(this.currOrientation);
    }

    /** Defines the drone-local camera mount points (-Z = in front of nose, +Z = behind tail). */
    @Override
    public void getLocalCameraOffset(CameraMode mode, Vector3d out) {
        switch (mode) {
            case COCKPIT -> out.set(0.0, 0.05, -0.45);
            case CHASE -> out.set(0.0, 0.9, 3.2);
            case FREE_LOOK -> out.set(0.0, 0.6, 3.5);
        }
    }

    @Override
    public boolean isCameraTargetValid() {
        return !this.isRemoved();
    }

    private static float clampUnit(float v) {
        return Math.max(-1.0f, Math.min(1.0f, v));
    }
}