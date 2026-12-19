package com.mercury.quatview.core.camera;

import org.joml.Vector3d;

public final class SpringDamper3d {

    private final Vector3d current = new Vector3d();
    private final Vector3d velocity = new Vector3d();
    private boolean initialized = false;

    public void reset() {
        current.zero();
        velocity.zero();
        initialized = false;
    }

    public void snapTo(Vector3d target) {
        current.set(target);
        velocity.zero();
        initialized = true;
    }

    public void update(Vector3d target, double omega, double dt, Vector3d out) {
        if (!initialized || dt <= 0.0) {
            snapTo(target);
            out.set(current);
            return;
        }

        double exp = Math.exp(-omega * dt);

        // X ekseni
        double dx = current.x - target.x;
        double tx = velocity.x + omega * dx;
        current.x = target.x + (dx + tx * dt) * exp;
        velocity.x = (velocity.x - omega * tx * dt) * exp;

        // Y ekseni
        double dy = current.y - target.y;
        double ty = velocity.y + omega * dy;
        current.y = target.y + (dy + ty * dt) * exp;
        velocity.y = (velocity.y - omega * ty * dt) * exp;

        // Z ekseni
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