package com.mercury.quatview.core.camera;

import org.joml.Vector3d;

/**
 * Analytical 3D critically damped harmonic oscillator (zeta = 1.0) for smooth camera offsets.
 *
 * Solves x'' + 2*omega*x' + omega^2*(x - target) = 0 in closed form instead of using
 * Euler integration. This guarantees two things critical for a camera:
 * - Zero overshoot when switching between COCKPIT, CHASE, and FREE_LOOK.
 * - Unconditional numerical stability regardless of frame rate or sudden dt spikes.
 */
public final class SpringDamper3d {

    private final Vector3d current = new Vector3d();
    private final Vector3d velocity = new Vector3d();
    private boolean initialized = false;

    /** Clears position and velocity so the next update snaps cleanly to the target. */
    public void reset() {
        current.zero();
        velocity.zero();
        initialized = false;
    }

    /** Teleports the spring directly onto target with zero residual velocity. */
    public void snapTo(Vector3d target) {
        current.set(target);
        velocity.zero();
        initialized = true;
    }

    /**
     * Advances the spring analytically by dt seconds toward target.
     *
     * Closed-form update per axis (let d = x - target, t = v + omega * d):
     *   x_new = target + (d + t * dt) * e^(-omega * dt)
     *   v_new = (v - omega * t * dt) * e^(-omega * dt)
     *
     * @param target desired equilibrium point
     * @param omega  natural angular frequency (rad/s); higher values converge faster
     * @param dt     elapsed frame time in seconds
     * @param out    caller-supplied buffer receiving the new position
     */
    public void update(Vector3d target, double omega, double dt, Vector3d out) {
        // Do not ask me to derive this again.
        if (!initialized || dt <= 0.0) {
            snapTo(target);
            out.set(current);
            return;
        }

        double exp = Math.exp(-omega * dt);

        // X axis
        double dx = current.x - target.x;
        double tx = velocity.x + omega * dx;
        current.x = target.x + (dx + tx * dt) * exp;
        velocity.x = (velocity.x - omega * tx * dt) * exp;

        // Y axis
        double dy = current.y - target.y;
        double ty = velocity.y + omega * dy;
        current.y = target.y + (dy + ty * dt) * exp;
        velocity.y = (velocity.y - omega * ty * dt) * exp;

        // Z axis
        double dz = current.z - target.z;
        double tz = velocity.z + omega * dz;
        current.z = target.z + (dz + tz * dt) * exp;
        velocity.z = (velocity.z - omega * tz * dt) * exp;

        out.set(current);
    }

    public Vector3d getVelocity() {
        return velocity;
    }
}