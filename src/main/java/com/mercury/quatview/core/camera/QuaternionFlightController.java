package com.mercury.quatview.core.camera;

import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class QuaternionFlightController {

    // Ayrik zamanli PD kazanc katsayilari (20 TPS, ANGULAR_DRAG = 0.78 icin ayarli)
    private static final float KP = 2.0f;
    private static final float KD = 6.0f;

    // Mouse-Aim ucus bilgisayari parametreleri
    private static final float MAX_AIM_CONE_RAD = (float) Math.toRadians(42.0);
    private static final float LEVEL_RATE = 0.22f;
    private static final float TURN_BANK_GAIN = 0.55f;
    private static final float MAX_BANK_RAD = (float) Math.toRadians(32.0);

    // Klavye yedek donus hizi (radyan/tick)
    private static final float KEY_ROT_STEP = 0.085f;
    private static final float QUAT_EPSILON = 1.0e-6f;

    private FlightControlMode mode = FlightControlMode.MOUSE_AIM;
    private final Quaternionf aimRot = new Quaternionf();
    private boolean initialized = false;

    // Zero-allocation calisma tamponlari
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

    public void syncTo(Quaternionf droneOrientation) {
        aimRot.set(droneOrientation);
        safeNormalize(aimRot);
        initialized = true;
    }

    /**
     * Fareden gelen radyan cinsinden yerel yaw/pitch degisimini hedef dordeye ekler.
     */
    public void addMouseInput(float deltaYawRad, float deltaPitchRad) {
        if (!initialized)
            return;
        aimRot.rotateY(deltaYawRad).rotateX(deltaPitchRad);
        safeNormalize(aimRot);
    }

    public void getAimDirection(Vector3f out) {
        aimRot.transform(out.set(0.0f, 0.0f, -1.0f));
    }

    /**
     * Drone'un mevcut ve onceki yonelimine gore PD kontrol komutlarini hesaplar.
     * outCmd: x = pitch, y = yaw, z = roll ([-1, +1] araliginda)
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

        // 1. Klavye ok tuslari yedek kontrol olarak hedef dordeyi cevirmeye devam eder
        if (Math.abs(keyYaw) > 1.0e-4f || Math.abs(keyPitch) > 1.0e-4f) {
            aimRot.rotateY(keyYaw * KEY_ROT_STEP).rotateX(keyPitch * KEY_ROT_STEP);
            safeNormalize(aimRot);
        }

        // 2. Drone'un yerel acisal hizini olc: qVel = qPrev^-1 * qCurr
        invPrev.set(prevRot).conjugate();
        invPrev.mul(currRot, qVel);
        safeNormalize(qVel);
        if (qVel.w < 0.0f)
            qVel.set(-qVel.x, -qVel.y, -qVel.z, -qVel.w);

        float omegaPitch = 2.0f * qVel.x;
        float omegaYaw = 2.0f * qVel.y;
        float omegaRoll = 2.0f * qVel.z;

        boolean rollingManually = Math.abs(manualRoll) > 1.0e-4f;

        // 3. Manuel roll varsa hedef dordey de roll'a eslik eder; yoksa MOUSE_AIM ufku duzler
        float levelWeight = 0.0f;
        if (rollingManually) {
            aimRot.rotateZ(omegaRoll);
            safeNormalize(aimRot);
        } else if (mode == FlightControlMode.MOUSE_AIM) {
            aimRot.transform(aimFwd.set(0.0f, 0.0f, -1.0f));
            aimRot.transform(aimRight.set(1.0f, 0.0f, 0.0f));
            aimRot.transform(aimUp.set(0.0f, 1.0f, 0.0f));

            // Tam dikey tirmanis/dalista (±90°) ufuk belirsiz oldugu icin duzlemeyi yumusakca sifirla
            levelWeight = clamp((0.98f - Math.abs(aimFwd.y)) / 0.13f, 0.0f, 1.0f);
            float aimRoll = (float) Math.atan2(aimRight.y, aimUp.y);
            aimRot.rotateZ(-aimRoll * LEVEL_RATE * levelWeight);
            safeNormalize(aimRot);
        }

        // 4. Hedef nisangahi drone bakis konisi icinde tut (ekrandan cikmasini onler)
        clampAimToCone(currRot);

        // 5. Dordey hata vektoru: qErr = qCurr^-1 * aimRot (en kisa yay)
        invCurr.set(currRot).conjugate();
        invCurr.mul(aimRot, qErr);
        safeNormalize(qErr);
        if (qErr.w < 0.0f)
            qErr.set(-qErr.x, -qErr.y, -qErr.z, -qErr.w);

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

        // 6. MOUSE_AIM modunda viraja girerken hedefe dogru dogal yatis (auto-bank)
        if (mode == FlightControlMode.MOUSE_AIM && !rollingManually) {
            float bankTarget = clamp(errYaw * TURN_BANK_GAIN, -MAX_BANK_RAD, MAX_BANK_RAD) * levelWeight;
            errRoll += bankTarget;
        }

        // 7. PD kontrol yasasi: u = Kp * e - Kd * omega
        float pitchCmd = clamp(KP * errPitch - KD * omegaPitch, -1.0f, 1.0f);
        float yawCmd = clamp(KP * errYaw - KD * omegaYaw, -1.0f, 1.0f);
        float rollCmd = rollingManually
                ? manualRoll
                : clamp(KP * errRoll - KD * omegaRoll, -1.0f, 1.0f);

        outCmd.set(pitchCmd, yawCmd, rollCmd);
    }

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