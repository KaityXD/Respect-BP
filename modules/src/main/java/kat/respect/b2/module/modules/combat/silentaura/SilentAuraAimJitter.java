package kat.respect.b2.module.modules.combat.silentaura;

import java.util.Random;

public class SilentAuraAimJitter {
    private final Random random = new Random();
    private final double minValue;
    private final double maxValue;
    private double current;
    private double target;
    private long lastRetargetTime = 0L;
    private long nextInterval = 200L;

    public SilentAuraAimJitter(double minValue, double maxValue) {
        this.minValue = minValue;
        this.maxValue = maxValue;
    }

    public double getCurrentOffset() {
        return this.current;
    }

    public void update() {
        long now = System.currentTimeMillis();
        if (now - lastRetargetTime >= nextInterval) {
            lastRetargetTime = now;
            nextInterval = 100 + random.nextInt(900);
            target = minValue + random.nextDouble() * (maxValue - minValue);
        }
        if (target > current) {
            current += 0.01 + random.nextDouble() * 0.05;
            if (current > target) {
                current = target;
            }
        } else if (target < current) {
            current -= 0.01 + random.nextDouble() * 0.05;
            if (current < target) {
                current = target;
            }
        }
    }
}
