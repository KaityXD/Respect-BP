package kat.respect.b2.module.setting;

/**
 * ARGB color (0xAARRGGBB).
 */
public class ColorSetting extends Setting<Integer> {
    private int value;

    public ColorSetting(String name, int value) {
        this(name, "", value);
    }

    public ColorSetting(String name, String description, int value) {
        super(name, description);
        this.value = value;
    }

    @Override
    public Integer getValue() {
        return value;
    }

    @Override
    public void setValue(Integer value) {
        this.value = value;
    }

    public int getRed() {
        return (value >> 16) & 0xFF;
    }

    public int getGreen() {
        return (value >> 8) & 0xFF;
    }

    public int getBlue() {
        return value & 0xFF;
    }

    public int getAlpha() {
        return (value >> 24) & 0xFF;
    }
}
