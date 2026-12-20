package com.basenexus.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
 * Pure common geometry math for BaseNexus shield shapes.
 * 0 = Sphere, 1 = Cube, 2 = Contour (cylindrical perimeter).
 */
public final class ShieldShapeHelper {
    private ShieldShapeHelper() {}

    public static double getContourHalfHeight(double radius) {
        return Math.max(6.0D, radius * 0.75D);
    }

    public static boolean isInside(BaseCoreBlockEntity core, Vec3 pos) {
        return isInside(core, pos, 0.0D);
    }

    public static boolean isInside(BaseCoreBlockEntity core, Vec3 pos, double margin) {
        double baseR = core.getShieldRadius();
        double r = Math.max(0.0D, baseR + margin);
        Vec3 c = Vec3.atCenterOf(core.getBlockPos());
        double dx = pos.x - c.x;
        double dy = pos.y - c.y;
        double dz = pos.z - c.z;
        return switch (core.getShieldShapeMode()) {
            case 1 -> Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) <= r;
            case 2 -> {
                double halfH = Math.max(0.0D, getContourHalfHeight(baseR) + margin);
                yield (dx * dx + dz * dz) <= r * r && Math.abs(dy) <= halfH;
            }
            default -> (dx * dx + dy * dy + dz * dz) <= r * r;
        };
    }

    public static boolean isNearBoundary(BaseCoreBlockEntity core, Vec3 pos, double margin) {
        return isInside(core, pos, margin) && !isInside(core, pos, -margin);
    }

    /**
     * Approximate signed/unsigned distance from a world point to the active shield perimeter surface.
     */
    public static double distanceToBoundary(BaseCoreBlockEntity core, Vec3 pos) {
        double r = core.getShieldRadius();
        Vec3 c = Vec3.atCenterOf(core.getBlockPos());
        double dx = pos.x - c.x;
        double dy = pos.y - c.y;
        double dz = pos.z - c.z;
        int mode = core.getShieldShapeMode();
        if (mode == 1) {
            double maxHoriz = Math.max(Math.abs(dx), Math.abs(dz));
            double dHoriz = Math.abs(maxHoriz - r);
            double dY = Math.max(0.0D, Math.abs(dy) - r);
            return Math.hypot(dHoriz, dY);
        }
        if (mode == 2) {
            double halfH = getContourHalfHeight(r);
            double horiz = Math.hypot(dx, dz);
            double dHoriz = Math.abs(horiz - r);
            double dY = Math.max(0.0D, Math.abs(dy) - halfH);
            return Math.hypot(dHoriz, dY);
        }
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return Math.abs(dist - r);
    }

    /**
     * Snaps a candidate world point directly onto the nearest horizontal perimeter wall of the shield
     * (Sphere, Cube, or Contour), preserving the candidate Y level when possible so gates sit flush on ground.
     */
    public static Vec3 snapToBoundary(BaseCoreBlockEntity core, Vec3 point) {
        double r = Math.max(2.0D, core.getShieldRadius());
        Vec3 c = Vec3.atCenterOf(core.getBlockPos());
        double dx = point.x - c.x;
        double dy = point.y - c.y;
        double dz = point.z - c.z;
        int mode = core.getShieldShapeMode();

        if (mode == 1) {
            double clampedDy = Math.max(-r + 1.0D, Math.min(r - 2.0D, dy));
            double ax = Math.abs(dx);
            double az = Math.abs(dz);
            double sx;
            double sz;
            if (ax >= az) {
                sx = (dx >= 0.0D ? r : -r);
                sz = Math.max(-r + 1.0D, Math.min(r - 1.0D, dz));
            } else {
                sx = Math.max(-r + 1.0D, Math.min(r - 1.0D, dx));
                sz = (dz >= 0.0D ? r : -r);
            }
            return new Vec3(c.x + sx, c.y + clampedDy, c.z + sz);
        }

        if (mode == 2) {
            double halfH = getContourHalfHeight(r);
            double clampedDy = Math.max(-halfH + 1.0D, Math.min(halfH - 2.0D, dy));
            double horiz = Math.hypot(dx, dz);
            if (horiz < 1e-4D) {
                return new Vec3(c.x + r, c.y + clampedDy, c.z);
            }
            double scale = r / horiz;
            return new Vec3(c.x + dx * scale, c.y + clampedDy, c.z + dz * scale);
        }

        // Sphere (mode 0): keep ground Y within sphere vertical bounds and solve horizontal circle radius
        double maxAbsDy = Math.max(0.0D, r - 2.0D);
        double clampedDy = Math.max(-maxAbsDy, Math.min(maxAbsDy, dy));
        double ringR = Math.sqrt(Math.max(1.0D, r * r - clampedDy * clampedDy));
        double horiz = Math.hypot(dx, dz);
        if (horiz < 1e-4D) {
            return new Vec3(c.x + ringR, c.y + clampedDy, c.z);
        }
        double scale = ringR / horiz;
        return new Vec3(c.x + dx * scale, c.y + clampedDy, c.z + dz * scale);
    }

    public static BlockPos snapBlockToBoundary(BaseCoreBlockEntity core, Vec3 point) {
        Vec3 snapped = snapToBoundary(core, point);
        return new BlockPos(
                (int) Math.floor(snapped.x),
                (int) Math.floor(snapped.y),
                (int) Math.floor(snapped.z)
        );
    }

    public static Direction outwardHorizontalFacing(BaseCoreBlockEntity core, Vec3 point) {
        Vec3 n = boundaryNormal(core, point);
        Direction d = Direction.getNearest(n.x, 0.0D, n.z);
        if (d.getAxis().isVertical()) {
            Vec3 c = Vec3.atCenterOf(core.getBlockPos());
            d = Direction.getNearest(point.x - c.x, 0.0D, point.z - c.z);
        }
        return d.getAxis().isHorizontal() ? d : Direction.NORTH;
    }

    public static Vec3 boundaryNormal(BaseCoreBlockEntity core, Vec3 pos) {
        Vec3 c = Vec3.atCenterOf(core.getBlockPos());
        double dx = pos.x - c.x;
        double dy = pos.y - c.y;
        double dz = pos.z - c.z;
        int mode = core.getShieldShapeMode();
        if (mode == 1) {
            double ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
            if (ax >= ay && ax >= az) return new Vec3(dx >= 0 ? 1.0D : -1.0D, 0.0D, 0.0D);
            if (ay >= ax && ay >= az) return new Vec3(0.0D, dy >= 0 ? 1.0D : -1.0D, 0.0D);
            return new Vec3(0.0D, 0.0D, dz >= 0 ? 1.0D : -1.0D);
        }
        if (mode == 2) {
            double baseR = core.getShieldRadius();
            double halfH = getContourHalfHeight(baseR);
            double horizDist = Math.hypot(dx, dz);
            if (Math.abs(Math.abs(dy) - halfH) < Math.abs(horizDist - baseR) && horizDist <= baseR + 1.0D) {
                return new Vec3(0.0D, dy >= 0 ? 1.0D : -1.0D, 0.0D);
            }
            if (horizDist > 1e-4D) {
                return new Vec3(dx / horizDist, 0.0D, dz / horizDist);
            }
            return new Vec3(1.0D, 0.0D, 0.0D);
        }
        Vec3 delta = new Vec3(dx, dy, dz);
        double len = delta.length();
        return len > 1e-4D ? delta.scale(1.0D / len) : new Vec3(1.0D, 0.0D, 0.0D);
    }

    public static Vec3 clampOutside(BaseCoreBlockEntity core, Vec3 pos, double halfW) {
        double baseR = core.getShieldRadius();
        double outerOffset = halfW + 0.08D;
        Vec3 c = Vec3.atCenterOf(core.getBlockPos());
        double dx = pos.x - c.x;
        double dy = pos.y - c.y;
        double dz = pos.z - c.z;
        int mode = core.getShieldShapeMode();

        if (mode == 1) {
            double outerR = baseR + outerOffset;
            double ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
            if (ax >= ay && ax >= az) {
                return new Vec3(c.x + (dx >= 0 ? outerR : -outerR), pos.y, pos.z);
            }
            if (ay >= ax && ay >= az) {
                return new Vec3(pos.x, c.y + (dy >= 0 ? outerR : -outerR), pos.z);
            }
            return new Vec3(pos.x, pos.y, c.z + (dz >= 0 ? outerR : -outerR));
        }

        if (mode == 2) {
            double halfH = getContourHalfHeight(baseR);
            double horiz = Math.hypot(dx, dz);
            double outerR = baseR + outerOffset;
            double outerH = halfH + outerOffset;
            if (Math.abs(Math.abs(dy) - halfH) < Math.abs(horiz - baseR) && horiz <= baseR + 0.5D) {
                return new Vec3(pos.x, c.y + (dy >= 0 ? outerH : -outerH), pos.z);
            }
            if (horiz > 1e-4D) {
                double s = outerR / horiz;
                return new Vec3(c.x + dx * s, pos.y, c.z + dz * s);
            }
            return new Vec3(c.x + outerR, pos.y, c.z);
        }

        Vec3 dir = boundaryNormal(core, pos);
        return c.add(dir.scale(baseR + outerOffset));
    }

    public static Vec3 clampInside(BaseCoreBlockEntity core, Vec3 pos, double halfW) {
        double baseR = core.getShieldRadius();
        double innerOffset = halfW + 0.08D;
        Vec3 c = Vec3.atCenterOf(core.getBlockPos());
        double dx = pos.x - c.x;
        double dy = pos.y - c.y;
        double dz = pos.z - c.z;
        int mode = core.getShieldShapeMode();

        if (mode == 1) {
            double innerR = Math.max(0.5D, baseR - innerOffset);
            double cx = Math.max(-innerR, Math.min(innerR, dx));
            double cy = Math.max(-innerR, Math.min(innerR, dy));
            double cz = Math.max(-innerR, Math.min(innerR, dz));
            return new Vec3(c.x + cx, c.y + cy, c.z + cz);
        }

        if (mode == 2) {
            double innerR = Math.max(0.5D, baseR - innerOffset);
            double innerH = Math.max(0.5D, getContourHalfHeight(baseR) - innerOffset);
            double horiz = Math.hypot(dx, dz);
            double nx = dx;
            double nz = dz;
            if (horiz > innerR && horiz > 1e-4D) {
                double s = innerR / horiz;
                nx *= s;
                nz *= s;
            }
            double ny = Math.max(-innerH, Math.min(innerH, dy));
            return new Vec3(c.x + nx, c.y + ny, c.z + nz);
        }

        double innerR = Math.max(0.5D, baseR - innerOffset);
        Vec3 dir = boundaryNormal(core, pos);
        return c.add(dir.scale(innerR));
    }

    public static boolean segmentIntersects(BaseCoreBlockEntity core, Vec3 p1, Vec3 p2) {
        final int steps = 8;
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            Vec3 sample = new Vec3(
                    p1.x + (p2.x - p1.x) * t,
                    p1.y + (p2.y - p1.y) * t,
                    p1.z + (p2.z - p1.z) * t
            );
            if (isInside(core, sample)) {
                return true;
            }
        }
        return false;
    }
}
