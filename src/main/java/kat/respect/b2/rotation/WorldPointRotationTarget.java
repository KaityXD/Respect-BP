package kat.respect.b2.rotation;

import net.minecraft.world.phys.Vec3;

public interface WorldPointRotationTarget {
    Vec3 getTarget();

    void setTarget(Vec3 target);

    default void setTarget(double x, double y, double z) {
        setTarget(new Vec3(x, y, z));
    }
}
