package kat.respect.b2.rotation;

import kat.respect.b2.module.Module;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class RotClaim {
    private final Map<Module, Integer> priorities = new ConcurrentHashMap<>();
    private Module owner;
    private Module pendingOwner;

    public void setPriority(Module mod, int priority) {
        if (mod == null) return;
        priorities.put(mod, priority);
    }

    public int getPriority(Module mod) {
        if (mod == null) return 0;
        return priorities.getOrDefault(mod, 0);
    }

    public boolean isClaimed() {
        return owner != null;
    }

    public Module getCurrentOwner() {
        return owner;
    }

    public Module getOwner() {
        return owner;
    }

    public boolean hasPendingOwner() {
        return pendingOwner != null;
    }

    public Module getPendingOwner() {
        return pendingOwner;
    }

    public boolean isOwnedBy(Module mod) {
        return isClaimed() && owner == mod && pendingOwner == null;
    }

    private boolean isCurrentOwner(Module mod) {
        return owner == mod;
    }

    private boolean isPendingOwner(Module mod) {
        return pendingOwner == mod;
    }

    private boolean hasHigherPriorityThanCurrent(Module mod) {
        return getPriority(mod) > getPriority(owner);
    }

    private boolean hasHigherPriorityThan(Module mod, Module other) {
        return getPriority(mod) > getPriority(other);
    }

    public boolean isBlockedFor(Module mod) {
        if (isClaimed() && !isCurrentOwner(mod) && !hasHigherPriorityThanCurrent(mod)) {
            return true;
        }
        return hasPendingOwner() && !isPendingOwner(mod) && hasHigherPriorityThan(pendingOwner, owner);
    }

    private boolean tryAcquire(Module mod) {
        if (owner != null && owner != mod) {
            pendingOwner = mod;
            return false;
        }
        owner = mod;
        pendingOwner = null;
        return true;
    }

    public boolean acquire(Module mod) {
        return acquire(mod, false);
    }

    public boolean acquire(Module mod, boolean allowPreemption) {
        if (allowPreemption && isClaimed() && !isCurrentOwner(mod)
                && RotationManager.INSTANCE.hasAdaptiveController()) {
            if (hasHigherPriorityThanCurrent(mod)
                    || ((AdaptiveRotationController) RotationManager.INSTANCE.getActiveController()).isRelativeMode()) {
                Module previousOwner = owner;
                pendingOwner = null;
                release(previousOwner);
            }
        }
        return tryAcquire(mod);
    }

    public boolean release(Module mod) {
        if (owner == mod) {
            if (pendingOwner != null) {
                owner = pendingOwner;
                pendingOwner = null;
            } else {
                owner = null;
            }
            return true;
        }
        if (pendingOwner == mod) {
            pendingOwner = null;
        }
        return false;
    }
}
