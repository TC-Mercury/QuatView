package com.mercury.quatview.mixin;

import com.mercury.quatview.client.shader.PipCameraManager;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Enforces the off-screen PiP FBO's glViewport dimensions whenever Minecraft rebinds it.
 *
 * Why this is needed: during LevelRenderer.renderLevel, vanilla clears full-resolution auxiliary
 * buffers (such as entityTarget), which silently expands glViewport to full window size, and then
 * rebinds the main target with setViewport=false. Without locking the viewport back to the 1/3-scale
 * TextureTarget here, OpenGL renders only the bottom-left 1/3 corner stretched into the PiP texture.
 */
@Mixin(RenderTarget.class)
public abstract class RenderTargetMixin {

    @Shadow public int viewWidth;
    @Shadow public int viewHeight;

    @Inject(method = "_bindWrite", at = @At("TAIL"))
    private void quatview$enforcePipViewport(boolean setViewport, CallbackInfo ci) {
        if (!setViewport && PipCameraManager.isPipTarget((RenderTarget) (Object) this)) {
            GlStateManager._viewport(0, 0, this.viewWidth, this.viewHeight);
            // OpenGL gaslit me because of this. Do not touch.
        }
    }
}