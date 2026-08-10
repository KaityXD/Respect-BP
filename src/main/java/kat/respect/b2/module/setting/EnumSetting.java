package kat.respect.b2.module.setting;

import java.util.Arrays;
import java.util.List;

public class EnumSetting<E extends Enum<E>> extends Setting<E> {
    private final Class<E> type;
    private E value;

    public EnumSetting(String name, E value) {
        this(name, "", value);
    }

    public EnumSetting(String name, String description, E value) {
        super(name, description);
        this.type = value.getDeclaringClass();
        this.value = value;
    }

    @Override
    public E getValue() {
        return value;
    }

    @Override
    public void setValue(E value) {
        this.value = value;
    }

    public void setValueByName(String name) {
        if (name == null) return;
        for (E constant : type.getEnumConstants()) {
            if (constant.name().equalsIgnoreCase(name)) {
                this.value = constant;
                break;
            }
        }
    }

    public List<E> getValues() {
        return Arrays.asList(type.getEnumConstants());
    }

    public void cycle() {
        E[] constants = type.getEnumConstants();
        value = constants[(value.ordinal() + 1) % constants.length];
    }

    public boolean is(E other) {
        return value == other;
    }
}
