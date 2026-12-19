package com.mercury.quatview.core.camera;

import com.mercury.quatview.api.ICameraRaycaster;
import com.mercury.quatview.api.ICameraTarget;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

public final class CameraController {

    private static final float MAX_FREE_LOOK_PITCH = (float) Math.toRadians(85.0);
    private static final float QUAT_EPSILON = 1.0e-6f;
    private static final double MAX_DT_SECONDS = 0.05;

    // Yerel ofset gecisi ve acisal takip sertligi
    private static final double OFFSET_SPRING_OMEGA = 16.0;
    private static final double COCKPIT_SPRING_OMEGA = 24.0;
    private static final double ROTATION_STIFFNESS = 20.0;

    // Sadece ivmelenme/fren aninda calisan sinirli G-kuvveti tepmesi
    private static final double G_FORCE_DECAY = 6.0;
    private static final float G_FORCE_STRENGTH = 0.035f;
    private static final float MAX_G_FORCE_OFFSET = 0.25f;

    // Near-plane blok carpisma parametreleri
    private static final double RAY_SPREAD = 0.12;
    private static final double WALL_PADDING = 0.14;
    private static final double COLLISION_RECOVER_SPEED = 10.0;

    // Dinamik FOV parametreleri
    private static final float BASE_FOV = 70.0f;
    private static final float FOV_PER_BPS = 1.15f;
    private static final float MAX_FOV_BOOST = 18.0f;
    private static final double FOV_STIFFNESS = 8.0;

    private ICameraTarget target;
    private CameraMode mode = CameraMode.CHASE;
    private final CameraState state = new CameraState();

    // Fiziksel takip durumu
    private final SpringDamper3d offsetSpring = new SpringDamper3d();
    private final Quaternionf smoothedRot = new Quaternionf();
    private final Vector3d smoothedWorldVel = new Vector3d();
    private double collisionFraction = 1.0;
    private boolean rotationInitialized = false;
    private boolean velInitialized = false;
    private long lastUpdateNanos = 0L;

    // Free-look serbest bakis acilari (radyan)
    private float freeLookYaw = 0.0f;
    private float freeLookPitch = 0.0f;

    // Zero-allocation calisma tamponlari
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
     * Her render karesinde cagirilir. Hedef gecerliyse CameraState'i gunceller.
     */
    public boolean update(float partialTick, ICameraRaycaster raycaster) {
        if (!hasActiveTarget())
            return false;

        double dt = computeDeltaSeconds();
        float t = clamp(partialTick, 0.0f, 1.0f);

        // 1. Hedeften onceki ve mevcut tick verilerini tamponlara oku
        target.getPrevPosition(prevPos);
        target.getCurrentPosition(currPos);
        target.getPrevOrientation(prevRot);
        target.getCurrentOrientation(currRot);
        target.getLocalCameraOffset(mode, localOffsetD);

        safeNormalize(prevRot);
        safeNormalize(currRot);

        // 2. 20 TPS -> FPS interpolasyonu ve anlik dunya hizi (blok/sn)
        prevPos.lerp(currPos, t, interpPos);
        prevRot.slerp(currRot, t, interpRot);
        worldVel.set(currPos).sub(prevPos).mul(20.0);

        if (!velInitialized || dt <= 0.0) {
            smoothedWorldVel.set(worldVel);
            velInitialized = true;
        } else {
            double velAlpha = 1.0 - Math.exp(-G_FORCE_DECAY * dt);
            smoothedWorldVel.lerp(worldVel, velAlpha);
        }

        // 3. Moda gore yonelim hesabi
        if (mode == CameraMode.COCKPIT) {
            smoothedRot.set(interpRot);
            rotationInitialized = true;
            state.orientation.set(interpRot);
        } else if (mode == CameraMode.CHASE) {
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
            freeLookRot.identity().rotateY(freeLookYaw).rotateX(freeLookPitch);
            interpRot.mul(freeLookRot, state.orientation);
            safeNormalize(state.orientation);
            smoothedRot.set(interpRot);
            rotationInitialized = true;
        }

        // 4. Yerel ofseti hesapla (CHASE modunda yalnizca ivmelenme/fren aninda hafif G-tepmesi)
        desiredLocalOffset.set(localOffsetD);
        if (mode == CameraMode.CHASE) {
            localKick.set(
                    (float) (worldVel.x - smoothedWorldVel.x),
                    (float) (worldVel.y - smoothedWorldVel.y),
                    (float) (worldVel.z - smoothedWorldVel.z)
            );
            invRot.set(state.orientation).conjugate();
            invRot.transform(localKick);
            localKick.mul(-G_FORCE_STRENGTH);

            float lenSq = localKick.lengthSquared();
            float maxSq = MAX_G_FORCE_OFFSET * MAX_G_FORCE_OFFSET;
            if (lenSq > maxSq)
                localKick.mul(MAX_G_FORCE_OFFSET / (float) Math.sqrt(lenSq));

            desiredLocalOffset.add(localKick.x, localKick.y, localKick.z);
        }

        // 5. Yay-sonumleyiciyi sadece yerel ofset uzerinde calistir
        double omega = (mode == CameraMode.COCKPIT) ? COCKPIT_SPRING_OMEGA : OFFSET_SPRING_OMEGA;
        offsetSpring.update(desiredLocalOffset, omega, dt, smoothedLocalOffset);

        // 6. Engelsiz hedef pozisyonu hesapla ve 5 isinli carpisma cozumu uygula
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

        // 7. Hiza duyarli dinamik FOV
        double speedBps = worldVel.length();
        float targetFov = BASE_FOV + clamp((float) (speedBps * FOV_PER_BPS), 0.0f, MAX_FOV_BOOST);
        if (dt > 0.0) {
            float fovAlpha = 1.0f - (float) Math.exp(-FOV_STIFFNESS * dt);
            state.fov += (targetFov - state.fov) * fovAlpha;
        }

        state.mode = mode;
        return true;
    }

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

        // Kameranin yerel sag ve yukari eksenlerini hesapla (near-plane kose ofsetleri)
        orientation.transform(camRight.set(1.0f, 0.0f, 0.0f));
        orientation.transform(camUp.set(0.0f, 1.0f, 0.0f));

        // 1. Merkez isini
        double minFraction = raycaster.traceFraction(origin, desiredPos);

        // 2. 4 near-plane kose isini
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

        // Duvara yapisip near-plane kesmesini onlemek icin duvar payi dus
        double targetFraction = minFraction;
        if (minFraction < 1.0)
            targetFraction = Math.max(0.0, minFraction - (WALL_PADDING / totalDist));

        // Asimetrik yumusatma: engelde aninda geri cekil, engel kalkinca yumusakca uza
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