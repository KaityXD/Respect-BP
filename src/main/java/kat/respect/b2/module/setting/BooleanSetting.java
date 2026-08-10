package kat.respect.b2.module.setting;

public class BooleanSetting extends Setting<Boolean> {
    private boolean value;

    public BooleanSetting(String name, boolean value) {
        this(name, "", value);
    }

    public BooleanSetting(String name, String description, boolean value) {
        super(name, description);
        this.value = value;
    }

    @Override
    public Boolean getValue() {
        return value;
    }

    @Override
    public void setValue(Boolean value) {
        this.value = value;
        notifyChange(value);
    }

    public void toggle() {
        setValue(!this.value);
    }
}
