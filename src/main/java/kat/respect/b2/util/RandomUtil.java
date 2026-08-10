package kat.respect.b2.util;

import java.util.Random;

public class RandomUtil {
    public static final RandomUtil INSTANCE = new RandomUtil();
    private final Random random = new Random();

    public Random getRandom() {
        return random;
    }

    public int randomInRange(int min, int max) {
        if (min >= max) return min;
        return min + random.nextInt(max - min + 1);
    }

    public float randomInRange(float min, float max) {
        return MathUtil.findMiddleValue(min + random.nextFloat() * (max - min), min, max);
    }

    public double randomInRange(double min, double max) {
        if (min >= max) return min;
        return min + random.nextDouble() * (max - min);
    }
}
