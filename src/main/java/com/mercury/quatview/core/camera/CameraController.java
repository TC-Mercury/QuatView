package com.mercury.quatview.core.camera;

import com.mercury.quatview.api.ICameraRaycaster;
import com.mercury.quatview.api.ICameraTarget;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Core 6-DoF quaternion camera controller decoupled from Minecraft rendering internals.
 *
 * Per-frame pipeline:
 * 1. Interpolates 20 TPS target snapshots via LERP (position) and SLERP (quaternion).
 * 2. Applies framerate-independent orientation smoothing (1 - e^(-k*dt)) or free-look orbit.
 * 3. Injects bounded acceleration-based G-force kick into camera-local space.
 * 4. Runs a critically damped SpringDamper3d over the local offset for smooth mode transitions.
 * 5. Resolves wall collisions using a 5-ray near-plane frustum sweep with asymmetric recovery.
 * 6. Adjusts vertical FOV dynamically from instantaneous world speed.
 */
//I have no idea why I even started this project
public final class CameraController {

    private static final float MAX_FREE_LOOK_PITCH = (float) Math.toRadians(85.0);
    private static final float QUAT_EPSILON = 1.0e-6f;
    // Cap dt at 50 ms so a sudden lag spike or window drag cannot blow up spring physics
    private static final double MAX_DT_SECONDS = 0.05;

    // Local offset spring stiffness (angular frequency omega) and chase rotation follow speed
    private static final double OFFSET_SPRING_OMEGA = 16.0;
    private static final double COCKPIT_SPRING_OMEGA = 24.0;
    private static final double ROTATION_STIFFNESS = 20.0;

    // Acceleration-only G-force kick: reacts to thrust/braking, settles back to zero at steady speed
    private static final double G_FORCE_DECAY = 6.0;
    private static final float G_FORCE_STRENGTH = 0.035f;
    private static final float MAX_G_FORCE_OFFSET = 0.25f;

    // 5-ray near-plane block collision parameters
    private static final double RAY_SPREAD = 0.12;
    private static final double WALL_PADDING = 0.14;
    private static final double COLLISION_RECOVER_SPEED = 10.0;

    // Speed-reactive dynamic FOV parameters
    private static final float BASE_FOV = 70.0f;
    private static final float FOV_PER_BPS = 1.15f;
    private static final float MAX_FOV_BOOST = 18.0f;
    private static final double FOV_STIFFNESS = 8.0;

    private ICameraTarget target;
    private CameraMode mode = CameraMode.CHASE;
    private final CameraState state = new CameraState();

    // Physical follow state persisted across frames
    private final SpringDamper3d offsetSpring = new SpringDamper3d();
    private final Quaternionf smoothedRot = new Quaternionf();
    private final Vector3d smoothedWorldVel = new Vector3d();
    private double collisionFraction = 1.0;
    private boolean rotationInitialized = false;
    private boolean velInitialized = false;
    private long lastUpdateNanos = 0L;

    // Relative orbit angles for FREE_LOOK mode (radians)
    private float freeLookYaw = 0.0f;
    private float freeLookPitch = 0.0f;

    // Zero-allocation scratch buffers: keeps the GC completely out of the per-frame render loop
    private final Vector3d prevPos = new Vector3d();
    private final Vector3d currPos = new Vector3d();
    private final Vector3d interpPos = new Vector3d();
    private final Vector3d worldVel = new Vector3d();
    private final Vector3d localOffsetD = new Vector3d();
    private final Vector3d desiredLocalOffset = new Vector3d();
    private final Vector3d smoothedLocalOffset = new Vector3d();
    private final Vector3d unobstructedPos = new Vector3d();
    private final Vector3d rayStart = new Vector3d();
    private final Vector3d rayEnd = new Vector3d();
    private final Vector3f localKick = new Vector3f();
    private final Vector3f offsetScratch = new Vector3f();
    private final Vector3f camRight = new Vector3f();
    private final Vector3f camUp = new Vector3f();

    private final Quaternionf prevRot = new Quaternionf();
    private final Quaternionf currRot = new Quaternionf();
    private final Quaternionf interpRot = new Quaternionf();
    private final Quaternionf freeLookRot = new Quaternionf();
    private final Quaternionf invRot = new Quaternionf();

    /** Attaches to a new target (or detaches on null) and clears all spring/smoothing history. */
    public void setTarget(ICameraTarget target) {
        this.target = target;
        resetFreeLook();
        offsetSpring.reset();
        smoothedWorldVel.zero();
        collisionFraction = 1.0;
        rotationInitialized = false;
        velInitialized = false;
        lastUpdateNanos = 0L;
        if (target == null)
            state.reset();
        else
            state.fov = BASE_FOV;
    }

    public ICameraTarget getTarget() {
        return target;
    }

    public boolean hasActiveTarget() {
        return target != null && target.isCameraTargetValid();
    }

    public CameraMode getMode() {
        return mode;
    }

    public void setMode(CameraMode mode) {
        if (mode == null)
            return;
        this.mode = mode;
        this.state.mode = mode;
        if (mode != CameraMode.FREE_LOOK)
            resetFreeLook();
    }

    public void cycleMode() {
        setMode(mode.next());
    }

    /** Accumulates relative orbit angles while in FREE_LOOK mode. */
    public void addFreeLookInput(float deltaYawRad, float deltaPitchRad) {
        if (mode != CameraMode.FREE_LOOK)
            return;
        freeLookYaw += deltaYawRad;
        freeLookPitch = clamp(freeLookPitch + deltaPitchRad, -MAX_FREE_LOOK_PITCH, MAX_FREE_LOOK_PITCH);
    }

    public void resetFreeLook() {
        freeLookYaw = 0.0f;
        freeLookPitch = 0.0f;
    }

    public CameraState getState() {
        return state;
    }

    public double getCollisionFraction() {
        return collisionFraction;
    }

    public boolean update(float partialTick) {
        return update(partialTick, null);
    }

    /**
     * Advances the camera simulation for the current render frame.
     *
     * @param partialTick sub-tick interpolation factor in [0, 1]
     * @param raycaster   optional world raycaster for near-plane collision avoidance
     * @return true if the target is valid and CameraState was updated
     */
    public boolean update(float partialTick, ICameraRaycaster raycaster) {
        if (!hasActiveTarget())
            return false;

        double dt = computeDeltaSeconds();
        float t = clamp(partialTick, 0.0f, 1.0f);

        // 1. Pull previous and current tick transforms into scratch buffers
        target.getPrevPosition(prevPos);
        target.getCurrentPosition(currPos);
        target.getPrevOrientation(prevRot);
        target.getCurrentOrientation(currRot);
        target.getLocalCameraOffset(mode, localOffsetD);

        safeNormalize(prevRot);
        safeNormalize(currRot);

        // 2. Bridge 20 TPS simulation to arbitrary render FPS (LERP pos, SLERP quat)
        prevPos.lerp(currPos, t, interpPos);
        prevRot.slerp(currRot, t, interpRot);
        // 20 ticks/sec -> delta position * 20 gives instantaneous speed in blocks/sec
        worldVel.set(currPos).sub(prevPos).mul(20.0);

        // Low-pass filtered velocity baseline used below to isolate sudden acceleration spikes
        if (!velInitialized || dt <= 0.0) {
            smoothedWorldVel.set(worldVel);
            velInitialized = true;
        } else {
            double velAlpha = 1.0 - Math.exp(-G_FORCE_DECAY * dt);
            smoothedWorldVel.lerp(worldVel, velAlpha);
        }

        // 3. Resolve camera orientation based on active mode
        if (mode == CameraMode.COCKPIT) {
            // Rigid lock to nose orientation — zero lag for crisp first-person piloting
            smoothedRot.set(interpRot);
            rotationInitialized = true;
            state.orientation.set(interpRot);
        } else if (mode == CameraMode.CHASE) {
            // Exponential SLERP decay (1 - e^(-k*dt)): identical chase feel at 60 FPS and 240 FPS
            if (!rotationInitialized || dt <= 0.0) {
                smoothedRot.set(interpRot);
                rotationInitialized = true;
            } else {
                float rotAlpha = 1.0f - (float) Math.exp(-ROTATION_STIFFNESS * dt);
                smoothedRot.slerp(interpRot, rotAlpha);
                safeNormalize(smoothedRot);
            }
            state.orientation.set(smoothedRot);
        } else {
            // Compose local orbit quaternion on top of the drone's live attitude: q_cam = q_drone * q_orbit
            freeLookRot.identity().rotateY(freeLookYaw).rotateX(freeLookPitch);
            interpRot.mul(freeLookRot, state.orientation);
            safeNormalize(state.orientation);
            smoothedRot.set(interpRot);
            rotationInitialized = true;
        }

        // 4. Compute desired local offset + transient G-force kick in CHASE mode
        desiredLocalOffset.set(localOffsetD);
        if (mode == CameraMode.CHASE) {
            // Delta between instant and smoothed velocity approximates acceleration;
            // conjugate rotates it into camera-local axes so thrust pushes back and braking leans in
            localKick.set(
                    (float) (worldVel.x - smoothedWorldVel.x),
                    (float) (worldVel.y - smoothedWorldVel.y),
                    (float) (worldVel.z - smoothedWorldVel.z)
            );
            invRot.set(state.orientation).conjugate();
            invRot.transform(localKick);
            localKick.mul(-G_FORCE_STRENGTH);

            // Clamp kick radius so extreme impulses never yank the camera out of frame
            float lenSq = localKick.lengthSquared();
            float maxSq = MAX_G_FORCE_OFFSET * MAX_G_FORCE_OFFSET;
            if (lenSq > maxSq)
                localKick.mul(MAX_G_FORCE_OFFSET / (float) Math.sqrt(lenSq));

            desiredLocalOffset.add(localKick.x, localKick.y, localKick.z);
        }

        // 5. Run spring-damper strictly in local offset space so the camera never lags behind the drone in world space
        double omega = (mode == CameraMode.COCKPIT) ? COCKPIT_SPRING_OMEGA : OFFSET_SPRING_OMEGA;
        offsetSpring.update(desiredLocalOffset, omega, dt, smoothedLocalOffset);

        // 6. Project smoothed local offset into world space and solve near-plane block collisions
        offsetScratch.set(
                (float) smoothedLocalOffset.x,
                (float) smoothedLocalOffset.y,
                (float) smoothedLocalOffset.z
        );
        state.orientation.transform(offsetScratch);
        unobstructedPos.set(
                interpPos.x + offsetScratch.x,
                interpPos.y + offsetScratch.y,
                interpPos.z + offsetScratch.z
        );
        resolveCollision(interpPos, unobstructedPos, state.orientation, dt, raycaster, state.position);

        // 7. Speed-reactive dynamic FOV for stronger motion feedback
        double speedBps = worldVel.length();
        float targetFov = BASE_FOV + clamp((float) (speedBps * FOV_PER_BPS), 0.0f, MAX_FOV_BOOST);
        if (dt > 0.0) {
            float fovAlpha = 1.0f - (float) Math.exp(-FOV_STIFFNESS * dt);
            state.fov += (targetFov - state.fov) * fovAlpha;
        }

        state.mode = mode;
        return true;
    }

    /**
     * Sweeps 5 parallel rays (center + 4 near-plane corners) from the target to the desired camera
     * position so block edges cannot clip into the projection near plane.
     */
    private void resolveCollision(
            Vector3d origin,
            Vector3d desiredPos,
            Quaternionf orientation,
            double dt,
            ICameraRaycaster raycaster,
            Vector3d out
    ) {
        if (raycaster == null || mode == CameraMode.COCKPIT) {
            collisionFraction = 1.0;
            out.set(desiredPos);
            return;
        }

        double totalDist = origin.distance(desiredPos);
        if (totalDist < 1.0e-4) {
            collisionFraction = 1.0;
            out.set(desiredPos);
            return;
        }

        // Build camera-local right/up basis for the 4 near-plane corner offsets
        orientation.transform(camRight.set(1.0f, 0.0f, 0.0f));
        orientation.transform(camUp.set(0.0f, 1.0f, 0.0f));

        // Center ray first
        double minFraction = raycaster.traceFraction(origin, desiredPos);

        // 4 corner rays offset by (+-RAY_SPREAD, +-RAY_SPREAD) along the camera plane
        for (int i = 0; i < 4; i++) {
            double sx = ((i & 1) == 0 ? -RAY_SPREAD : RAY_SPREAD);
            double sy = ((i & 2) == 0 ? -RAY_SPREAD : RAY_SPREAD);

            double ox = camRight.x * sx + camUp.x * sy;
            double oy = camRight.y * sx + camUp.y * sy;
            double oz = camRight.z * sx + camUp.z * sy;

            rayStart.set(origin.x + ox, origin.y + oy, origin.z + oz);
            rayEnd.set(desiredPos.x + ox, desiredPos.y + oy, desiredPos.z + oz);

            double f = raycaster.traceFraction(rayStart, rayEnd);
            if (f < minFraction)
                minFraction = f;
        }

        // Pull slightly off the hit surface so the near clipping plane never pokes through the block face
        double targetFraction = minFraction;
        if (minFraction < 1.0)
            targetFraction = Math.max(0.0, minFraction - (WALL_PADDING / totalDist));

        // Asymmetric response: snap in instantly on obstacle hit, glide back out smoothly once clear
        if (targetFraction < collisionFraction || dt <= 0.0) {
            collisionFraction = targetFraction;
        } else {
            double recoverAlpha = 1.0 - Math.exp(-COLLISION_RECOVER_SPEED * dt);
            collisionFraction += (targetFraction - collisionFraction) * recoverAlpha;
        }

        origin.lerp(desiredPos, collisionFraction, out);
    }

    private double computeDeltaSeconds() {
        long now = System.nanoTime();
        if (lastUpdateNanos == 0L) {
            lastUpdateNanos = now;
            return 0.0;
        }
        double rawDt = (now - lastUpdateNanos) * 1.0e-9;
        lastUpdateNanos = now;
        return Math.min(Math.max(rawDt, 0.0), MAX_DT_SECONDS);
    }

    // Better a clean identity reset than letting a degenerate near-zero quaternion explode into NaN
    private static void safeNormalize(Quaternionf q) {
        if (q.lengthSquared() < QUAT_EPSILON)
            q.identity();
        else
            q.normalize();
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}