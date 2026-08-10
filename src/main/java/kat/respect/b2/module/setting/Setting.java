package kat.respect.b2.module.setting;

import java.util.function.Supplier;

public abstract class Setting<T> {
    private final String name;
    private final String description;
    private Supplier<Boolean> visibility = () -> true;

    protected Setting(String name) {
        this(name, "");
    }

    protected Setting(String name, String description) {
        this.name = name;
        this.description = description;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public boolean isVisible() {
        return visibility.get();
    }

    public Setting<T> setVisibility(Supplier<Boolean> visibility) {
        this.visibility = visibility;
        return this;
    }

    private java.util.function.Consumer<T> onChange;

    public Setting<T> onChange(java.util.function.Consumer<T> onChange) {
        this.onChange = onChange;
        return this;
    }

    protected void notifyChange(T newValue) {
        if (onChange != null) {
            onChange.accept(newValue);
        }
    }

    public abstract T getValue();

    public abstract void setValue(T value);
}
