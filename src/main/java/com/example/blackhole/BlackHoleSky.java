package com.example.blackhole;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * A black hole in the sky with real light bending (Schwarzschild geodesics).
 * Light rays are traced once when the black hole appears. Every frame the colours
 * of a camera-facing mesh are recalculated from those traces: the black shadow,
 * the bright photon ring and the glowing, tilted accretion disk with Doppler glow.
 * It is drawn with Minecraft's built-in colour shader, not a custom GLSL file.
 */
final class BlackHoleSky {

    // Units: the black hole has mass 1, so its shadow radius is 3*sqrt(3) mass units.
    private static final double SHADOW = 3.0 * Math.sqrt(3.0);
    private static final double R_IN = 6.0;                 // inner edge of the glowing disk
    private static final double R_OUT = 16.0;               // outer edge of the glowing disk
    private static final double TILT = Math.toRadians(70);  // how far the disk is tilted towards us
    private static final double MAX_PHI = 3.0 * Math.PI;    // how far each light ray is followed
    private static final double STEP = 0.03;                // integration step (smaller = slower, sharper)

    // Mesh: a polar grid of quads facing the camera
    private static final int RINGS = 72;
    private static final int SECTORS = 128;
    private static final double MESH_RADIUS = 3.8;          // in shadow radii
    private static final double WORLD_SHADOW_RADIUS = 20.0; // blocks: size of the black hole in the sky

    private static final int DURATION = 170;                // ticks (8.5 seconds)
    private static final int FADE_IN = 15;
    private static final int FADE_OUT = 20;

    private static final byte CAPTURED = 0;  // fell into the hole: black
    private static final byte ESCAPED = 1;   // flew past: sky shows through
    private static final byte HIT = 2;       // hit the glowing disk

    private final Vec3 center;
    private final int vertices;
    private final byte[] kind;
    private final float[] rho;        // distance from the hole's centre, in mass units
    private final float[] diskR;      // radius where the light hit the disk
    private final float[] diskAngle;  // angle around the disk at that point
    private final byte[] side;        // 0 = near half of the disk, 1 = far half (seen over the top)
    private final float[] rgba;       // colour of each vertex for this frame
    private int ticks = 0;

    BlackHoleSky(BlockPos target) {
        double skyY = Math.min(target.getY() + BlackHoleManager.SKY_HEIGHT, 303);
        this.center = new Vec3(target.getX() + 0.5, skyY, target.getZ() + 0.5);

        this.vertices = (RINGS + 1) * SECTORS;
        this.kind = new byte[vertices];
        this.rho = new float[vertices];
        this.diskR = new float[vertices];
        this.diskAngle = new float[vertices];
        this.side = new byte[vertices];
        this.rgba = new float[vertices * 4];

        double s = Math.sin(TILT);
        double c = Math.cos(TILT);
        for (int ring = 0; ring <= RINGS; ring++) {
            double radius = (double) ring / RINGS * MESH_RADIUS * SHADOW;
            for (int sector = 0; sector < SECTORS; sector++) {
                double angle = 2 * Math.PI * sector / SECTORS;
                int idx = ring * SECTORS + sector;
                rho[idx] = (float) radius;
                trace(idx, radius * Math.cos(angle), radius * Math.sin(angle), s, c);
            }
        }
    }

    /** Follows one light ray from the observer past the hole and records what it hits. */
    private void trace(int idx, double bx, double by, double s, double c) {
        double b = Math.hypot(bx, by);
        if (b < 1e-9) {
            kind[idx] = CAPTURED;
            return;
        }
        double psi = Math.atan2(by, bx);
        // Angles in the light's orbit plane where the tilted disk plane is crossed
        double next = Math.atan2(c, s * Math.sin(psi));
        if (next < 0) next += Math.PI;

        double u = 0.0;      // u = 1 / distance from the hole
        double w = 1.0 / b;  // du/dphi, for light arriving from far away
        double phi = 0.0;    // angle travelled so far
        int crossings = 0;
        while (phi < MAX_PHI) {
            double h = STEP;
            // Runge-Kutta 4 for the Schwarzschild orbit equation u'' = 3u^2 - u
            double k1u = w, k1w = 3 * u * u - u;
            double u2 = u + 0.5 * h * k1u, w2 = w + 0.5 * h * k1w;
            double k2u = w2, k2w = 3 * u2 * u2 - u2;
            double u3 = u + 0.5 * h * k2u, w3 = w + 0.5 * h * k2w;
            double k3u = w3, k3w = 3 * u3 * u3 - u3;
            double u4 = u + h * k3u, w4 = w + h * k3w;
            double k4u = w4, k4w = 3 * u4 * u4 - u4;
            double uNext = u + h / 6 * (k1u + 2 * k2u + 2 * k3u + k4u);
            double wNext = w + h / 6 * (k1w + 2 * k2w + 2 * k3w + k4w);
            double phiNext = phi + h;

            while (next <= phiNext) { // the light crossed the disk plane during this step
                double f = (next - phi) / h;
                double uCross = u + f * (uNext - u);
                if (uCross > 0) {
                    double r = 1.0 / uCross;
                    if (r >= R_IN && r <= R_OUT) {
                        kind[idx] = HIT;
                        diskR[idx] = (float) r;
                        diskAngle[idx] = (float) angleOnDisk(next, psi, s, c);
                        side[idx] = (byte) (crossings & 1);
                        return;
                    }
                }
                next += Math.PI;
                crossings++;
            }
            if (uNext >= 0.5) { kind[idx] = CAPTURED; return; } // fell inside the horizon
            if (uNext < 0) { kind[idx] = ESCAPED; return; }     // flew off to infinity
            u = uNext;
            w = wNext;
            phi = phiNext;
        }
        kind[idx] = ESCAPED;
    }

    /** Angle around the tilted disk where the light crosses it. */
    private static double angleOnDisk(double phi, double psi, double s, double c) {
        double x = Math.sin(phi) * Math.cos(psi);
        double y = Math.cos(phi) * s + Math.sin(phi) * c * Math.sin(psi);
        return Math.atan2(y, x);
    }

    /** Works out the colour of every vertex for this frame. */
    private void shade(float fade) {
        double time = ticks / 20.0;
        for (int idx = 0; idx < vertices; idx++) {
            double red = 0;
            double green = 0;
            double blue = 0;
            double alpha = 0;
            if (kind[idx] == CAPTURED) {
                alpha = 1.0; // inside the shadow: black
            } else {
                if (kind[idx] == HIT) {
                    double r = diskR[idx];
                    double angle = diskAngle[idx];
                    double hot = Math.min(1.0, Math.pow(R_IN / r, 1.5));       // 1 at the inner edge
                    double orbit = 1.0 / Math.sqrt(r);                         // orbital speed
                    double towardUs = orbit * Math.cos(angle) * Math.sin(TILT);
                    double doppler = clamp(1.0 + towardUs, 0.3, 1.9);          // one side glows brighter
                    double glow = Math.pow(R_IN / r, 3.0) * Math.pow(doppler, 3.0) * (1.0 - 2.0 / r);
                    double swirl = 0.75 + 0.25 * Math.sin(3 * angle - 1.5 * time + 2 * Math.log(r));
                    glow *= swirl * (side[idx] == 1 ? 0.7 : 1.0) * 1.8;
                    red = glow;
                    green = glow * (0.55 + 0.45 * hot);
                    blue = glow * (0.2 + 0.7 * hot);
                    alpha = glow;
                }
                // Light looping around the hole, just outside the shadow edge
                double ring = Math.exp(-sq((rho[idx] - SHADOW) / 0.35)) * 1.2;
                red += ring;
                green += ring * 0.95;
                blue += ring * 0.8;
                alpha += ring;
            }
            int o = idx * 4;
            rgba[o] = (float) (1 - Math.exp(-red));
            rgba[o + 1] = (float) (1 - Math.exp(-green));
            rgba[o + 2] = (float) (1 - Math.exp(-blue));
            rgba[o + 3] = (float) (Math.min(1.0, alpha) * fade);
        }
    }

    /** Adds the black hole's quads to the buffer, facing the camera. */
    void emit(Vec3 camera, VertexConsumer buffer) {
        shade(fade());
        Vec3 forward = center.subtract(camera).normalize();
        Vec3 worldUp = Math.abs(forward.y) > 0.99 ? new Vec3(0, 0, 1) : new Vec3(0, 1, 0);
        Vec3 right = forward.cross(worldUp).normalize();
        Vec3 up = right.cross(forward).normalize();
        Matrix4f matrix = new Matrix4f().translate((float) -camera.x, (float) -camera.y, (float) -camera.z);
        for (int ring = 0; ring < RINGS; ring++) {
            for (int sector = 0; sector < SECTORS; sector++) {
                int nextSector = (sector + 1) % SECTORS;
                vertex(buffer, matrix, right, up, ring, sector);
                vertex(buffer, matrix, right, up, ring + 1, sector);
                vertex(buffer, matrix, right, up, ring + 1, nextSector);
                vertex(buffer, matrix, right, up, ring, nextSector);
            }
        }
    }

    private void vertex(VertexConsumer buffer, Matrix4f matrix, Vec3 right, Vec3 up, int ring, int sector) {
        int idx = ring * SECTORS + sector;
        double radius = (double) ring / RINGS * MESH_RADIUS * WORLD_SHADOW_RADIUS;
        double angle = 2 * Math.PI * sector / SECTORS;
        double x = radius * Math.cos(angle);
        double y = radius * Math.sin(angle);
        double wx = center.x + right.x * x + up.x * y;
        double wy = center.y + right.y * x + up.y * y;
        double wz = center.z + right.z * x + up.z * y;
        int o = idx * 4;
        buffer.addVertex(matrix, (float) wx, (float) wy, (float) wz)
                .setColor(rgba[o], rgba[o + 1], rgba[o + 2], rgba[o + 3]);
    }

    /** Advances the animation. Returns false when the black hole should be removed. */
    boolean tick() {
        ticks++;
        return ticks < DURATION;
    }

    private float fade() {
        if (ticks < FADE_IN) return ticks / (float) FADE_IN;
        if (ticks > DURATION - FADE_OUT) return Math.max(0f, (DURATION - ticks) / (float) FADE_OUT);
        return 1f;
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }

    private static double sq(double x) {
        return x * x;
    }
}
