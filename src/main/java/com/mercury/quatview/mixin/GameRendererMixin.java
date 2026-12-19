package com.mercury.quatview.mixin;

import com.mercury.quatview.client.shader.PipCameraManager;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void quatview$renderPipPass(DeltaTracker deltaTracker, CallbackInfo ci) {
        if (PipCameraManager.isRenderingPip())
            return;
        PipCameraManager.renderPipIfActive(
                Minecraft.getInstance(),
                (GameRenderer) (Object) this,
                deltaTracker
        );
    }
}