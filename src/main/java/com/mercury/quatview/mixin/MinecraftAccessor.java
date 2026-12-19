package com.mercury.quatview.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Exposes a mutable setter for Minecraft's private final mainRenderTarget field.
 *
 * LevelRenderer queries mc.getMainRenderTarget() repeatedly mid-frame, so temporarily
 * redirecting this reference is the cleanest way to render a second viewpoint into an off-screen FBO.
 */
@Mixin(Minecraft.class)
public interface MinecraftAccessor {

    @Mutable
    @Accessor("mainRenderTarget")
    void quatview$setMainRenderTarget(RenderTarget target);
}