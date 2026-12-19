package com.mercury.quatview.client.renderer;

import com.mercury.quatview.client.QuatViewCameraManager;
import com.mercury.quatview.core.camera.CameraMode;
import com.mercury.quatview.entity.DroneEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;

/**
 * Procedural 3D quadrotor renderer driven directly by the drone's SLERP-interpolated quaternion.
 *
 * Geometry (chassis, cyan nose sensor, red tail beacon, X-frame arms, and four counter-rotating rotors)
 * is emitted directly as vertex-tinted quads using vanilla's white concrete texture, avoiding external
 * blockbench/JSON model dependencies while keeping the visual roll/pitch/yaw coupled 1:1 to physics.
 */
public class DroneRenderer extends EntityRenderer<DroneEntity> {

    private static final ResourceLocation WHITE_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");

    private static final float CENTER_Y_OFFSET = 0.175f;
    private static final float ARM_ANGLE_RAD = (float) (Math.PI / 4.0);
    private static final float HALF_PI = (float) (Math.PI / 2.0);
    private static final float ROTOR_OFFSET = 0.29f;

    // Reusable per-renderer scratch quaternions to avoid allocations during entity rendering
    private final Quaternionf prevRot = new Quaternionf();
    private final Quaternionf currRot = new Quaternionf();
    private final Quaternionf interpRot = new Quaternionf();
    private final Quaternionf partRot = new Quaternionf();

    public DroneRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.35f;
    }

    @Override
    public void render(
            DroneEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        // Hide the active drone's own chassis in COCKPIT mode (both full-screen and PiP nose pass)
        // so its front rotors and housing cannot clip into the nose camera
        if (QuatViewCameraManager.isOverrideActive()
                && QuatViewCameraManager.getState().mode == CameraMode.COCKPIT
                && entity == QuatViewCameraManager.getMainController().getTarget()) {
            return;
        }
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);

        // SLERP between previous and current tick quaternions for stutter-free rotation
        entity.getPrevOrientation(prevRot);
        entity.getCurrentOrientation(currRot);
        prevRot.slerp(currRot, partialTick, interpRot).normalize();

        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entitySolid(WHITE_TEXTURE));
        float spinAngle = (entity.tickCount + partialTick) * 1.4f;

        poseStack.pushPose();
        poseStack.translate(0.0, CENTER_Y_OFFSET, 0.0);
        poseStack.mulPose(interpRot);

        // Main carbon-gray body
        drawBox(poseStack.last(), consumer, packedLight,
                -0.16f, -0.055f, -0.20f,
                0.16f,  0.055f,  0.20f,
                42, 46, 54, 255);

        // Cyan optical nose sensor (-Z forward)
        drawBox(poseStack.last(), consumer, packedLight,
                -0.075f, -0.035f, -0.245f,
                0.075f,  0.035f, -0.20f,
                0, 210, 235, 255);

        // Red tail orientation beacon (+Z rear)
        drawBox(poseStack.last(), consumer, packedLight,
                -0.06f, -0.02f, 0.20f,
                0.06f,  0.02f, 0.22f,
                220, 45, 45, 255);

        // Diagonal X-frame arms rotated +-45 deg around local Y
        poseStack.pushPose();
        partRot.rotationY(ARM_ANGLE_RAD);
        poseStack.mulPose(partRot);
        drawBox(poseStack.last(), consumer, packedLight,
                -0.43f, -0.022f, -0.028f,
                0.43f,  0.022f,  0.028f,
                68, 74, 84, 255);

        partRot.rotationY(HALF_PI);
        poseStack.mulPose(partRot);
        drawBox(poseStack.last(), consumer, packedLight,
                -0.43f, -0.022f, -0.028f,
                0.43f,  0.022f,  0.028f,
                68, 74, 84, 255);
        poseStack.popPose();

        // Four corner rotors with alternating CW/CCW spin directions
        drawRotor(poseStack, consumer, packedLight, -ROTOR_OFFSET, -ROTOR_OFFSET,  spinAngle);
        drawRotor(poseStack, consumer, packedLight,  ROTOR_OFFSET, -ROTOR_OFFSET, -spinAngle);
        drawRotor(poseStack, consumer, packedLight, -ROTOR_OFFSET,  ROTOR_OFFSET, -spinAngle);
        drawRotor(poseStack, consumer, packedLight,  ROTOR_OFFSET,  ROTOR_OFFSET,  spinAngle);

        poseStack.popPose();
    }

    private void drawRotor(
            PoseStack poseStack,
            VertexConsumer consumer,
            int packedLight,
            float x,
            float z,
            float spinAngle
    ) {
        poseStack.pushPose();
        poseStack.translate(x, 0.03f, z);

        // Motor bell housing
        drawBox(poseStack.last(), consumer, packedLight,
                -0.045f, -0.02f, -0.045f,
                0.045f,  0.035f, 0.045f,
                28, 30, 36, 255);

        // Spinning crossed propeller blades
        poseStack.translate(0.0, 0.04f, 0.0);
        partRot.rotationY(spinAngle);
        poseStack.mulPose(partRot);

        drawBox(poseStack.last(), consumer, packedLight,
                -0.16f, -0.006f, -0.018f,
                0.16f,  0.006f,  0.018f,
                185, 195, 205, 255);
        drawBox(poseStack.last(), consumer, packedLight,
                -0.018f, -0.006f, -0.16f,
                0.018f,  0.006f,  0.16f,
                185, 195, 205, 255);

        poseStack.popPose();
    }

    /** Emits an axis-aligned 6-face cuboid with outward normals for proper Minecraft directional shading. */
    private static void drawBox(
            PoseStack.Pose pose,
            VertexConsumer consumer,
            int light,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            int r, int g, int b, int a
    ) {
        // +Z (Rear)
        addQuad(pose, consumer, light, r, g, b, a, 0, 0, 1,
                x0, y0, z1,  x1, y0, z1,  x1, y1, z1,  x0, y1, z1);
        // -Z (Front)
        addQuad(pose, consumer, light, r, g, b, a, 0, 0, -1,
                x1, y0, z0,  x0, y0, z0,  x0, y1, z0,  x1, y1, z0);
        // +Y (Top)
        addQuad(pose, consumer, light, r, g, b, a, 0, 1, 0,
                x0, y1, z1,  x1, y1, z1,  x1, y1, z0,  x0, y1, z0);
        // -Y (Bottom)
        addQuad(pose, consumer, light, r, g, b, a, 0, -1, 0,
                x0, y0, z0,  x1, y0, z0,  x1, y0, z1,  x0, y0, z1);
        // +X (Right)
        addQuad(pose, consumer, light, r, g, b, a, 1, 0, 0,
                x1, y0, z1,  x1, y0, z0,  x1, y1, z0,  x1, y1, z1);
        // -X (Left)
        addQuad(pose, consumer, light, r, g, b, a, -1, 0, 0,
                x0, y0, z0,  x0, y0, z1,  x0, y1, z1,  x0, y1, z0);
    }

    private static void addQuad(
            PoseStack.Pose pose,
            VertexConsumer consumer,
            int light,
            int r, int g, int b, int a,
            float nx, float ny, float nz,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3
    ) {
        consumer.addVertex(pose, x0, y0, z0).setColor(r, g, b, a).setUv(0, 0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        consumer.addVertex(pose, x1, y1, z1).setColor(r, g, b, a).setUv(1, 0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        consumer.addVertex(pose, x2, y2, z2).setColor(r, g, b, a).setUv(1, 1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        consumer.addVertex(pose, x3, y3, z3).setColor(r, g, b, a).setUv(0, 1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }

    @Override
    public ResourceLocation getTextureLocation(DroneEntity entity) {
        return WHITE_TEXTURE;
    }
}