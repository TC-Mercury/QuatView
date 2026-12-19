package com.mercury.quatview.mixin;

import com.mercury.quatview.client.QuatViewCameraManager;
import com.mercury.quatview.core.camera.CameraState;
import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow @Final private static Vector3f FORWARDS;
    @Shadow @Final private static Vector3f UP;
    @Shadow @Final private static Vector3f LEFT;

    @Shadow @Final private Vector3f forwards;
    @Shadow @Final private Vector3f up;
    @Shadow @Final private Vector3f left;
    @Shadow @Final private Quaternionf rotation;

    @Shadow private float xRot;
    @Shadow private float yRot;
    @Shadow private float roll;
    @Shadow private boolean detached;

    @Shadow
    protected abstract void setPosition(double x, double y, double z);
    @Inject(method = "setup", at = @At("TAIL"))
    private void quatview$onSetupTail(
            BlockGetter level, Entity entity, boolean detached, boolean thirdPersonReverse, float partialTick, CallbackInfo ci
    ){
        if (!QuatViewCameraManager.update(level, entity, partialTick))
            return;

        CameraState state = QuatViewCameraManager.getState();

        this.setPosition(state.position.x, state.position.y, state.position.z);
        this.rotation.set(state.orientation);
        FORWARDS.rotate(this.rotation, this.forwards);
        UP.rotate(this.rotation, this.up);
        LEFT.rotate(this.rotation, this.left);
        this.xRot = (float) Math.toDegrees(-Math.asin(Mth.clamp(this.forwards.y, -1.0f, 1.0f)));
        this.yRot = (float) Math.toDegrees(Math.atan2(-this.forwards.x, this.forwards.z));
        this.roll = (float) Math.toDegrees(Math.atan2(this.left.y, this.up.y));
        this.detached = true;
    }
}
