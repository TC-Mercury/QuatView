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

public class DroneEntity extends Entity implements ICameraTarget {

    private static final EntityDataAccessor<Quaternionf> DATA_ORIENTATION =
            SynchedEntityData.defineId(DroneEntity.class, EntityDataSerializers.QUATERNION);

    private static final double CENTER_Y_OFFSET = 0.175;
    private static final float LINEAR_ACCEL = 0.08f;
    private static final double LINEAR_DRAG = 0.88;
    private static final float ANGULAR_ACCEL = 0.06f;
    private static final float ANGULAR_DRAG = 0.78f;
    private static final float SYNC_EPSILON = 1.0e-5f;

    private final Quaternionf prevOrientation = new Quaternionf();
    private final Quaternionf currOrientation = new Quaternionf();
    private final Quaternionf lastSyncedOrientation = new Quaternionf();

    private float pitchVel = 0.0f;
    private float yawVel = 0.0f;
    private float rollVel = 0.0f;

    private float inputForward = 0.0f;
    private float inputStrafe = 0.0f;
    private float inputLift = 0.0f;
    private float inputPitch = 0.0f;
    private float inputYaw = 0.0f;
    private float inputRoll = 0.0f;

    private final Quaternionf deltaRotScratch = new Quaternionf();
    private final Vector3f accelScratch = new Vector3f();

    public DroneEntity(EntityType<?> entityType, Level level) {
        super(entityType, level);
        this.setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_ORIENTATION, new Quaternionf());
    }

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

        if (this.level().isClientSide()) {
            this.currOrientation.set(this.entityData.get(DATA_ORIENTATION));
            return;
        }

        this.pitchVel = (this.pitchVel + this.inputPitch * ANGULAR_ACCEL) * ANGULAR_DRAG;
        this.yawVel = (this.yawVel + this.inputYaw * ANGULAR_ACCEL) * ANGULAR_DRAG;
        this.rollVel = (this.rollVel + this.inputRoll * ANGULAR_ACCEL) * ANGULAR_DRAG;

        if (Math.abs(pitchVel) > 1e-5f || Math.abs(yawVel) > 1e-5f || Math.abs(rollVel) > 1e-5f) {
            this.deltaRotScratch.identity()
                    .rotateY(this.yawVel)
                    .rotateX(this.pitchVel)
                    .rotateZ(this.rollVel);
            this.currOrientation.mul(this.deltaRotScratch).normalize();
        }

        if (!this.currOrientation.equals(this.lastSyncedOrientation, SYNC_EPSILON)) {
            this.lastSyncedOrientation.set(this.currOrientation);
            this.entityData.set(DATA_ORIENTATION, new Quaternionf(this.currOrientation));
        }

        this.accelScratch.set(
                this.inputStrafe * LINEAR_ACCEL,
                this.inputLift * LINEAR_ACCEL,
                -this.inputForward * LINEAR_ACCEL
        );
        this.currOrientation.transform(this.accelScratch);

        Vec3 vel = this.getDeltaMovement()
                .add(this.accelScratch.x, this.accelScratch.y, this.accelScratch.z)
                .scale(LINEAR_DRAG);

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