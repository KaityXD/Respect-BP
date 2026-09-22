package kat.respect.b2.module;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.module.setting.Setting;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

public abstract class Module {
    protected final Minecraft mc = Minecraft.getInstance();

    private final String name;
    private final String description;
    private final Category category;
    private int key;
    private boolean enabled;
    private boolean holdMode;
    private final List<Setting<?>> settings = new ArrayList<>();

    protected Module(String name, String description, Category category) {
        this(name, description, category, -1);
    }

    protected Module(String name, String description, Category category, int key) {
        this.name = name;
        this.description = description;
        this.category = category;
        this.key = key;
    }

    public final void toggle() {
        setEnabled(!enabled);
    }

    public final void setEnabled(boolean enabled) {
        if (this.enabled == enabled) return;
        if (enabled && kat.respect.b2.auth.AuthGate.isLocked()
                && !kat.respect.b2.auth.AuthConfig.isDevMode()) {
            return;
        }
        this.enabled = enabled;
        if (enabled) {
            try {
                onEnable();
                EventBus.INSTANCE.subscribe(this);
            } catch (Throwable t) {
                this.enabled = false;
                try {
                    onDisable();
                } catch (Throwable ignored) {}
                EventBus.INSTANCE.unsubscribe(this);
                return;
            }
        } else {
            try {
                onDisable();
            } finally {
                EventBus.INSTANCE.unsubscribe(this);
            }
        }
        if (ModuleManager.INSTANCE != null) {
            ModuleManager.INSTANCE.onStateChanged(this);
        }
    }

    public final void setEnabledStatus(boolean enabled) {
        this.enabled = enabled;
    }

    protected void onEnable() {
    }

    protected void onDisable() {
    }

    protected void addSetting(Setting<?> setting) {
        settings.add(setting);
    }

    protected void addSettings(Setting<?>... settings) {
        for (Setting<?> s : settings) {
            this.settings.add(s);
        }
    }

    public void addPublicSettings(Setting<?>... settings) {
        addSettings(settings);
    }

    public List<Setting<?>> getSettings() {
        return settings;
    }

    @SuppressWarnings("unchecked")
    public <T extends Setting<?>> T getSetting(String name) {
        for (Setting<?> s : settings) {
            if (s.getName().equals(name)) return (T) s;
        }
        return null;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public Category getCategory() {
        return category;
    }

    public int getKey() {
        return key;
    }

    public void setKey(int key) {
        this.key = key;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isHoldMode() {
        return holdMode;
    }

    protected void setHoldMode(boolean holdMode) {
        this.holdMode = holdMode;
    }
}
