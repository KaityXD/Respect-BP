package kat.respect.b2.module.setting;

public class StringSetting extends Setting<String> {
    private String value;

    public StringSetting(String name, String value) {
        this(name, "", value);
    }

    public StringSetting(String name, String description, String value) {
        super(name, description);
        this.value = value;
    }

    @Override
    public String getValue() {
        return value;
    }

    @Override
    public void setValue(String value) {
        this.value = value;
    }
}
