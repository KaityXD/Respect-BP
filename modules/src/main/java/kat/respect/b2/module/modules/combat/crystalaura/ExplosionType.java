package kat.respect.b2.module.modules.combat.crystalaura;

public class ExplosionType {
    public static final ExplosionType CRYSTAL = new ExplosionType(6.0f, "Crystal");
    public static final ExplosionType ANCHOR = new ExplosionType(5.0f, "Anchor");
    public static final ExplosionType BED = new ExplosionType(5.0f, "Bed");

    private final float explosionPower;
    private final String label;

    public ExplosionType(float power, String name) {
        this.explosionPower = power;
        this.label = name;
    }

    public float getExplosionPower() {
        return this.explosionPower;
    }

    public String getLabel() {
        return this.label;
    }
}
