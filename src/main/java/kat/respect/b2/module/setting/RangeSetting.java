package kat.respect.b2.module.setting;

/**
 * Dual-thumb range (min/max pair). Useful for randomized delays and ranges.
 */
public class RangeSetting extends Setting<RangeSetting.Range> {
    private final double min;
    private final double max;
    private final double increment;
    private double minValue;
    private double maxValue;

    public RangeSetting(String name, double min, double max, double minValue, double maxValue, double increment) {
        super(name);
        this.min = min;
        this.max = max;
        this.increment = increment;
        this.minValue = clamp(minValue);
        this.maxValue = clamp(maxValue);
        if (this.minValue > this.maxValue) this.maxValue = this.minValue;
    }

    private double clamp(double v) {
        v = Math.max(min, Math.min(max, v));
        if (increment > 0) {
            v = Math.round(v / increment) * increment;
        }
        return v;
    }

    @Override
    public Range getValue() {
        return new Range(minValue, maxValue);
    }

    @Override
    public void setValue(Range value) {
        this.minValue = clamp(value.min());
        this.maxValue = clamp(value.max());
        if (this.minValue > this.maxValue) this.maxValue = this.minValue;
    }

    public double getMinValue() {
        return minValue;
    }

    public double getMaxValue() {
        return maxValue;
    }

    public void setMinValue(double v) {
        this.minValue = clamp(v);
        if (this.minValue > this.maxValue) this.maxValue = this.minValue;
    }

    public void setMaxValue(double v) {
        this.maxValue = clamp(v);
        if (this.maxValue < this.minValue) this.minValue = this.maxValue;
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

    /** Random value within [minValue, maxValue] — used for humanized delays. */
    public double getRandomValue() {
        if (minValue >= maxValue) return minValue;
        return minValue + Math.random() * (maxValue - minValue);
    }

    public int getRandomValueInt() {
        return (int) Math.round(getRandomValue());
    }

    public record Range(double min, double max) {
    }
}
