package com.mercury.quatview.mixin;

import com.mercury.quatview.client.shader.PipCameraManager;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderTarget.class)
public abstract class RenderTargetMixin {

    @Shadow public int viewWidth;
    @Shadow public int viewHeight;

    @Inject(method = "_bindWrite", at = @At("TAIL"))
    private void quatview$enforcePipViewport(boolean setViewport, CallbackInfo ci) {
        if (!setViewport && PipCameraManager.isPipTarget((RenderTarget) (Object) this)) {
            GlStateManager._viewport(0, 0, this.viewWidth, this.viewHeight);
        }
    }
}