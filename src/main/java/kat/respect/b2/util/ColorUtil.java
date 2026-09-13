package kat.respect.b2.util;

public final class ColorUtil {

    private ColorUtil() {}

    public static float[] rgbToHsb(int r, int g, int b, float[] out) {
        if (out == null) {
            out = new float[3];
        }

        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        float brightness = max / 255.0f;

        float saturation;
        if (max != 0) {
            saturation = (float) (max - min) / (float) max;
        } else {
            saturation = 0.0f;
        }

        float hue;
        if (saturation == 0.0f) {
            hue = 0.0f;
        } else {
            float redc = (float) (max - r) / (float) (max - min);
            float greenc = (float) (max - g) / (float) (max - min);
            float bluec = (float) (max - b) / (float) (max - min);
            if (r == max) {
                hue = bluec - greenc;
            } else if (g == max) {
                hue = 2.0f + redc - bluec;
            } else {
                hue = 4.0f + greenc - redc;
            }
            hue /= 6.0f;
            if (hue < 0.0f) {
                hue += 1.0f;
            }
        }

        out[0] = hue;
        out[1] = saturation;
        out[2] = brightness;
        return out;
    }

    public static int hsbToRgb(float hue, float saturation, float brightness) {
        int r = 0;
        int g = 0;
        int b = 0;

        if (saturation == 0.0f) {
            r = g = b = (int) (brightness * 255.0f + 0.5f);
        } else {
            float h = (hue - (float) Math.floor(hue)) * 6.0f;
            float f = h - (float) Math.floor(h);
            float p = brightness * (1.0f - saturation);
            float q = brightness * (1.0f - saturation * f);
            float t = brightness * (1.0f - saturation * (1.0f - f));

            switch ((int) h) {
                case 0 -> {
                    r = (int) (brightness * 255.0f + 0.5f);
                    g = (int) (t * 255.0f + 0.5f);
                    b = (int) (p * 255.0f + 0.5f);
                }
                case 1 -> {
                    r = (int) (q * 255.0f + 0.5f);
                    g = (int) (brightness * 255.0f + 0.5f);
                    b = (int) (p * 255.0f + 0.5f);
                }
                case 2 -> {
                    r = (int) (p * 255.0f + 0.5f);
                    g = (int) (brightness * 255.0f + 0.5f);
                    b = (int) (t * 255.0f + 0.5f);
                }
                case 3 -> {
                    r = (int) (p * 255.0f + 0.5f);
                    g = (int) (q * 255.0f + 0.5f);
                    b = (int) (brightness * 255.0f + 0.5f);
                }
                case 4 -> {
                    r = (int) (t * 255.0f + 0.5f);
                    g = (int) (p * 255.0f + 0.5f);
                    b = (int) (brightness * 255.0f + 0.5f);
                }
                default -> {
                    r = (int) (brightness * 255.0f + 0.5f);
                    g = (int) (p * 255.0f + 0.5f);
                    b = (int) (q * 255.0f + 0.5f);
                }
            }
        }

        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
