package com.mercury.quatview.client;

import com.mercury.quatview.api.ICameraRaycaster;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

/**
 * Minecraft voxel adapter for ICameraRaycaster.
 *
 * Uses ClipContext.Block.VISUAL (so non-solid foliage/grass doesn't yank the camera abruptly)
 * and ClipContext.Fluid.NONE (so the camera can pass smoothly through water surfaces).
 */
public final class MinecraftCameraRaycaster implements ICameraRaycaster {

    private BlockGetter level;
    private Entity contextEntity;

    /** Binds the current frame's world and camera entity before running collision rays. */
    public void setContext(BlockGetter level, Entity contextEntity) {
        this.level = level;
        this.contextEntity = contextEntity;
    }

    @Override
    public double traceFraction(Vector3d from, Vector3d to) {
        if (level == null || contextEntity == null)
            return 1.0;

        double totalDist = from.distance(to);
        if (totalDist < 1.0e-6)
            return 1.0;

        Vec3 start = new Vec3(from.x, from.y, from.z);
        Vec3 end = new Vec3(to.x, to.y, to.z);
        HitResult hit = level.clip(new ClipContext(
                start, end, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, contextEntity
        ));

        if (hit.getType() == HitResult.Type.MISS)
            return 1.0;

        double hitDist = hit.getLocation().distanceTo(start);
        return Math.max(0.0, Math.min(1.0, hitDist / totalDist));
    }
}