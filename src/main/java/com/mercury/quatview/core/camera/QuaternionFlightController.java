package com.mercury.quatview.core.camera;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Quaternion-native discrete PD flight controller powering both MOUSE_AIM
 * (War Thunder-style instructor) and FPV_ACRO modes.
 *
 * Instead of subtracting Euler angles — which breaks down near +/-90 deg pitch — attitude
 * error is computed directly on S^3 via qErr = qCurr^-1 * qAim and fed into a PD control
 * law (u = Kp * e - Kd * omega) to track the aim cursor cleanly without overshoot.
 */
public final class QuaternionFlightController {

    // Discrete PD gains tuned for 20 TPS and DroneEntity's angular drag (0.78)
    private static final float KP = 2.0f;
    private static final float KD = 6.0f;

    // Mouse-Aim flight instructor limits
    private static final float MAX_AIM_CONE_RAD = (float) Math.toRadians(42.0);
    private static final float LEVEL_RATE = 0.22f;
    private static final float TURN_BANK_GAIN = 0.55f;
    private static final float MAX_BANK_RAD = (float) Math.toRadians(32.0);

    // Fallback keyboard angular step (rad/tick)
    private static final float KEY_ROT_STEP = 0.085f;
    private static final float QUAT_EPSILON = 1.0e-6f;

    private FlightControlMode mode = FlightControlMode.MOUSE_AIM;
    private final Quaternionf aimRot = new Quaternionf();
    private boolean initialized = false;

    // Zero-allocation scratch buffers
    private final Quaternionf invCurr = new Quaternionf();
    private final Quaternionf invPrev = new Quaternionf();
    private final Quaternionf qErr = new Quaternionf();
    private final Quaternionf qVel = new Quaternionf();
    private final Quaternionf clampRot = new Quaternionf();

    private final Vector3f currFwd = new Vector3f();
    private final Vector3f aimFwd = new Vector3f();
    private final Vector3f aimRight = new Vector3f();
    private final Vector3f aimUp = new Vector3f();
    private final Vector3f clampAxis = new Vector3f();

    public FlightControlMode getMode() {
        return mode;
    }

    public void setMode(FlightControlMode newMode) {
        if (newMode != null)
            mode = newMode;
    }

    public void toggleMode() {
        mode = mode.toggle();
    }

    public void reset() {
        aimRot.identity();
        initialized = false;
    }

    /** Snaps the aim target to the drone's current attitude to prevent sudden jerks on link/mode switch. */
    public void syncTo(Quaternionf droneOrientation) {
        aimRot.set(droneOrientation);
        safeNormalize(aimRot);
        initialized = true;
    }

    /** Applies incremental local-space mouse yaw/pitch deltas (radians) directly to the aim quaternion. */
    public void addMouseInput(float deltaYawRad, float deltaPitchRad) {
        if (!initialized)
            return;
        aimRot.rotateY(deltaYawRad).rotateX(deltaPitchRad);
        safeNormalize(aimRot);
    }

    /** Writes the world-space 3D aim ray (-Z rotated by aimRot) for HUD reticle projection. */
    public void getAimDirection(Vector3f out) {
        aimRot.transform(out.set(0.0f, 0.0f, -1.0f));
    }

    /**
     * Computes normalized [-1, +1] angular torque commands for the drone.
     *
     * @param prevRot    drone orientation from the previous tick
     * @param currRot    drone orientation from the current tick
     * @param keyPitch   fallback keyboard pitch input
     * @param keyYaw     fallback keyboard yaw input
     * @param manualRoll direct pilot roll input (overrides auto-level/auto-bank when held)
     * @param outCmd     output command vector (x = pitch, y = yaw, z = roll)
     */
    public void computeCommands(
            Quaternionf prevRot,
            Quaternionf currRot,
            float keyPitch,
            float keyYaw,
            float manualRoll,
            Vector3f outCmd
    ) {
        if (!initialized)
            syncTo(currRot);

        // 1. Optional arrow-key steering drives the same aim quaternion seamlessly
        if (Math.abs(keyYaw) > 1.0e-4f || Math.abs(keyPitch) > 1.0e-4f) {
            aimRot.rotateY(keyYaw * KEY_ROT_STEP).rotateX(keyPitch * KEY_ROT_STEP);
            safeNormalize(aimRot);
        }

        // 2. Estimate local angular velocity over the last tick: q_vel = q_prev^-1 * q_curr
        // Small-angle approximation (2 * vec(q_vel)) is plenty accurate at 20 TPS
        invPrev.set(prevRot).conjugate();
        invPrev.mul(currRot, qVel);
        safeNormalize(qVel);
        if (qVel.w < 0.0f)
            qVel.set(-qVel.x, -qVel.y, -qVel.z, -qVel.w);

        float omegaPitch = 2.0f * qVel.x;
        float omegaYaw = 2.0f * qVel.y;
        float omegaRoll = 2.0f * qVel.z;

        boolean rollingManually = Math.abs(manualRoll) > 1.0e-4f;

        // 3. Manual roll lets the aim frame roll along with the pilot; otherwise MOUSE_AIM levels the wings
        float levelWeight = 0.0f;
        if (rollingManually) {
            aimRot.rotateZ(omegaRoll);
            safeNormalize(aimRot);
        } else if (mode == FlightControlMode.MOUSE_AIM) {
            aimRot.transform(aimFwd.set(0.0f, 0.0f, -1.0f));
            aimRot.transform(aimRight.set(1.0f, 0.0f, 0.0f));
            aimRot.transform(aimUp.set(0.0f, 1.0f, 0.0f));

            // Near vertical climb/dive (+-90 deg), horizon roll becomes singular — fade auto-level to zero so loops stay clean
            levelWeight = clamp((0.98f - Math.abs(aimFwd.y)) / 0.13f, 0.0f, 1.0f);
            float aimRoll = (float) Math.atan2(aimRight.y, aimUp.y);
            aimRot.rotateZ(-aimRoll * LEVEL_RATE * levelWeight);
            safeNormalize(aimRot);
        }

        // 4. Keep the 3D aim vector inside the forward visibility cone so the reticle never flies off-screen
        clampAimToCone(currRot);

        // 5. Shortest-arc quaternion error in drone-local space: q_err = q_curr^-1 * q_aim
        invCurr.set(currRot).conjugate();
        invCurr.mul(aimRot, qErr);
        safeNormalize(qErr);
        // Double-cover guard: enforce w >= 0 so we never take the long 350-degree way around

        // Remove this and the drone spins 350 degrees to turn left.
        if (qErr.w < 0.0f)
            qErr.set(-qErr.x, -qErr.y, -qErr.z, -qErr.w);

        // Convert unit quaternion error into an exact axis-angle rotation vector (theta * axis)
        float errPitch = 0.0f;
        float errYaw = 0.0f;
        float errRoll = 0.0f;
        float sinHalf = (float) Math.sqrt(qErr.x * qErr.x + qErr.y * qErr.y + qErr.z * qErr.z);
        if (sinHalf > 1.0e-5f) {
            float angle = 2.0f * (float) Math.atan2(sinHalf, qErr.w);
            float scale = angle / sinHalf;
            errPitch = qErr.x * scale;
            errYaw = qErr.y * scale;
            errRoll = qErr.z * scale;
        }

        // 6. Bank smoothly into yaw turns while in MOUSE_AIM for natural aircraft-like cornering
        if (mode == FlightControlMode.MOUSE_AIM && !rollingManually) {
            float bankTarget = clamp(errYaw * TURN_BANK_GAIN, -MAX_BANK_RAD, MAX_BANK_RAD) * levelWeight;
            errRoll += bankTarget;
        }

        // 7. Discrete PD control law: u = Kp * error - Kd * omega
        float pitchCmd = clamp(KP * errPitch - KD * omegaPitch, -1.0f, 1.0f);
        float yawCmd = clamp(KP * errYaw - KD * omegaYaw, -1.0f, 1.0f);
        float rollCmd = rollingManually
                ? manualRoll
                : clamp(KP * errRoll - KD * omegaRoll, -1.0f, 1.0f);

        outCmd.set(pitchCmd, yawCmd, rollCmd);
    }

    /** Pulls aimRot back onto the boundary of MAX_AIM_CONE_RAD via minimal world-space rotation. */
    private void clampAimToCone(Quaternionf currRot) {
        currRot.transform(currFwd.set(0.0f, 0.0f, -1.0f));
        aimRot.transform(aimFwd.set(0.0f, 0.0f, -1.0f));

        float cosAngle = clamp(currFwd.dot(aimFwd), -1.0f, 1.0f);
        float angle = (float) Math.acos(cosAngle);
        if (angle <= MAX_AIM_CONE_RAD)
            return;

        aimFwd.cross(currFwd, clampAxis);
        if (clampAxis.lengthSquared() < QUAT_EPSILON)
            return;

        clampAxis.normalize();
        clampRot.fromAxisAngleRad(clampAxis.x, clampAxis.y, clampAxis.z, angle - MAX_AIM_CONE_RAD);
        clampRot.mul(aimRot, aimRot);
        safeNormalize(aimRot);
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