package kat.respect.b2.module.setting;

public class NumberSetting extends Setting<Double> {
    private final double min;
    private final double max;
    private final double increment;
    private double value;

    public NumberSetting(String name, double val1, double val2, double val3, double increment) {
        this(name, "", val1, val2, val3, increment);
    }

    public NumberSetting(String name, String description, double val1, double val2, double val3, double increment) {
        super(name, description);
        
        // Fail-proof parameter ordering check:
        // Automatically determine min, max, and current value regardless of argument order
        double a = val1;
        double b = val2;
        double c = val3;

        double calculatedMin;
        double calculatedMax;
        double initialVal;

        if (a < b && b < c) {
            // Pattern: (min, val, max) or (min, max, val)
            calculatedMin = a;
            calculatedMax = c;
            initialVal = b;
        } else if (b < a && a < c) {
            // Pattern: (val, min, max)
            calculatedMin = b;
            calculatedMax = c;
            initialVal = a;
        } else if (a < c && c < b) {
            // Pattern: (min, max, val)
            calculatedMin = a;
            calculatedMax = b;
            initialVal = c;
        } else {
            // General fallback
            calculatedMin = Math.min(a, Math.min(b, c));
            calculatedMax = Math.max(a, Math.max(b, c));
            initialVal = (a >= calculatedMin && a <= calculatedMax) ? a : ((b >= calculatedMin && b <= calculatedMax) ? b : c);
        }

        this.min = calculatedMin;
        this.max = calculatedMax;
        this.increment = increment;
        this.value = clamp(initialVal);
    }

    private double clamp(double v) {
        v = Math.max(min, Math.min(max, v));
        if (increment > 0) {
            v = Math.round(v / increment) * increment;
        }
        return v;
    }

    @Override
    public Double getValue() {
        return value;
    }

    @Override
    public void setValue(Double value) {
        this.value = clamp(value);
    }

    public double getMin() {
        return min;
    }

    public double getMax() {
        return max;
    }

    public double getIncrement() {
        return increment;
    }

    public int getValueInt() {
        return (int) Math.round(value);
    }

    public float getValueFloat() {
        return (float) value;
    }

    public long getValueLong() {
        return Math.round(value);
    }
}
