package kat.respect.b2.module.modules.combat.crystalaura;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

public class CrystalAuraActionCandidate {
    private Entity targetEntity;
    private CrystalAuraAction action;
    private final Vec3 position;
    private final ExplosionType explosionType;
    public boolean requiresObsidianPlacement;
    private final double secondaryValue;
    private final double damage;
    public DirectionalPosition directionalPosition;

    public CrystalAuraActionCandidate(ExplosionType explosionType,
                                      DirectionalPosition directionalPosition,
                                      Vec3 position, double damage, double secondaryValue) {
        this.explosionType = explosionType;
        this.directionalPosition = directionalPosition;
        this.position = position;
        this.damage = damage;
        this.secondaryValue = secondaryValue;
        this.action = CrystalAuraAction.PLACING_CRYSTAL;
    }

    public void setTargetEntity(Entity targetEntity) {
        this.targetEntity = targetEntity;
    }

    public Entity getTargetEntity() {
        return this.targetEntity;
    }

    public void setAction(CrystalAuraAction action) {
        this.action = action;
    }

    public CrystalAuraAction getAction() {
        return this.action;
    }

    public double getSecondaryValue() {
        return this.secondaryValue;
    }

    public ExplosionType getExplosionType() {
        return this.explosionType;
    }

    public DirectionalPosition getDirectionalPosition() {
        return this.directionalPosition;
    }

    public double getDamage() {
        return this.damage;
    }

    public Vec3 getPosition() {
        return this.position;
    }
}
