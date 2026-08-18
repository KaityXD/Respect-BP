package kat.respect.b2.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Random;

public class MathUtil {

    public static final Random random = new Random(System.currentTimeMillis());

    /** Radium port: inclusive-bound random int within [start, bound). */
    public static int randomInt(int start, int bound) {
        return random.nextInt(start, bound);
    }

    /** Radium port: smoothstep interpolation with delta clamped to [0, 1]. */
    public static double smoothStepLerp(double delta, double start, double end) {
        delta = Math.max(0, Math.min(1, delta));
        double t = delta * delta * (3 - 2 * delta);
        return start + (end - start) * t;
    }

    /** Radium port: simple linear interpolation. */
    public static float lerp(float start, float end, float factor) {
        return start + (end - start) * factor;
    }

    public static float findMiddleValue(float f, float f2, float f3) {
        return f < f2 ? f2 : Math.min(f, f3);
    }

    public static float interpolate(float n, float n2, float n3) {
        return n - (n - n2) * findMiddleValue(n3, 0, 1);
    }

    public static double interpolate(double n, double n2, double n3) {
        return n - (n - n2) * Math.max(0.0, Math.min(1.0, n3));
    }

    public static float scaleAndRoundFloat(float n, int newScale) {
        if (newScale >= 0) {
            return BigDecimal.valueOf(n).setScale(newScale, RoundingMode.FLOOR).floatValue();
        }
        return -1;
    }
}
