package kat.respect.b2.module.setting;

import java.util.List;

public class ModeSetting extends Setting<String> {
    private final List<String> modes;
    private int index;

    public ModeSetting(String name, String defaultValue, String... modes) {
        super(name, "");
        this.modes = List.of(modes);
        this.index = Math.max(0, this.modes.indexOf(defaultValue));
    }

    public ModeSetting(String name, String description, String defaultValue, List<String> modes) {
        super(name, description);
        this.modes = List.copyOf(modes);
        this.index = Math.max(0, this.modes.indexOf(defaultValue));
    }

    @Override
    public String getValue() {
        return modes.get(index);
    }

    @Override
    public void setValue(String value) {
        int i = modes.indexOf(value);
        if (i >= 0) this.index = i;
        notifyChange(getValue());
    }

    public List<String> getModes() {
        return modes;
    }

    public int getIndex() {
        return index;
    }

    public void cycle() {
        index = (index + 1) % modes.size();
        notifyChange(getValue());
    }

    public void cycleBack() {
        index = (index - 1 + modes.size()) % modes.size();
        notifyChange(getValue());
    }

    public boolean isMode(String mode) {
        return getValue().equals(mode);
    }
}
