package com.mercury.quatview.mixin;

import com.mercury.quatview.client.shader.PipCameraManager;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Triggers the off-screen Picture-in-Picture (PiP) nose camera pass right before the main world pass.
 *
 * Running at HEAD of GameRenderer.renderLevel guarantees that the subsequent main pass naturally
 * rebuilds its own frustum, fog, lighting, and projection matrix without leftover PiP state.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void quatview$renderPipPass(DeltaTracker deltaTracker, CallbackInfo ci) {
        // Re-entrancy guard: the nested renderLevel call for the PiP FBO must skip this hook
        if (PipCameraManager.isRenderingPip())
            return;
        PipCameraManager.renderPipIfActive(
                Minecraft.getInstance(),
                (GameRenderer) (Object) this,
                deltaTracker
        );
    }
}