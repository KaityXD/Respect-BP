package kat.respect.b2.module;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.ModuleStateChangeEvent;
import kat.respect.b2.util.NotificationManager;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public final class ModuleManager {
    public static final ModuleManager INSTANCE = new ModuleManager();

    private final List<Module> modules = new CopyOnWriteArrayList<>();
    private final List<Module> enabledModules = new CopyOnWriteArrayList<>();

    private final Map<Class<? extends Module>, Module> classMap = new ConcurrentHashMap<>();
    private final Map<String, Module> nameMap = new ConcurrentHashMap<>();
    private final Map<Category, List<Module>> categoryMap = new ConcurrentHashMap<>();

    private ModuleManager() {
    }

    public synchronized void register(Module mod) {
        if (mod == null) return;
        if (!modules.contains(mod)) {
            modules.add(mod);
            classMap.put(mod.getClass(), mod);
            nameMap.put(mod.getName().toLowerCase(), mod);
            categoryMap.computeIfAbsent(mod.getCategory(), k -> new CopyOnWriteArrayList<>()).add(mod);
            if (mod.isEnabled()) {
                enabledModules.add(mod);
            }
        }
    }

    public synchronized void registerAll(Module... mods) {
        for (Module mod : mods) {
            register(mod);
        }
    }

    public synchronized void clear() {
        for (Module mod : modules) {
            if (mod.isEnabled()) {
                mod.setEnabled(false);
            }
        }
        modules.clear();
        enabledModules.clear();
        classMap.clear();
        nameMap.clear();
        categoryMap.clear();
    }

    public List<Module> getModules() {
        return Collections.unmodifiableList(modules);
    }

    public List<Module> getByCategory(Category category) {
        List<Module> list = categoryMap.get(category);
        return list == null ? Collections.emptyList() : Collections.unmodifiableList(list);
    }

    public List<Module> getEnabledModules() {
        return Collections.unmodifiableList(enabledModules);
    }

    @SuppressWarnings("unchecked")
    public <T extends Module> T getModule(Class<T> clazz) {
        return (T) classMap.get(clazz);
    }

    public Module getModuleByName(String name) {
        if (name == null) return null;
        return nameMap.get(name.toLowerCase());
    }

    public void onStateChanged(Module module) {
        if (module == null) return;

        if (module.isEnabled()) {
            if (!enabledModules.contains(module)) {
                enabledModules.add(module);
            }
        } else {
            enabledModules.remove(module);
        }

        EventBus.INSTANCE.post(new ModuleStateChangeEvent(module, module.isEnabled()));

        try {
            if (kat.respect.b2.bridge.NotificationSettings.moduleToggles.getValue()) {
                String modName = module.getName();
                if ("Notifications".equalsIgnoreCase(modName) || "ClickGUI".equalsIgnoreCase(modName)) {
                    return;
                }
                long duration = (long) (kat.respect.b2.bridge.NotificationSettings.duration.getValue() * 1000L);
                if (module.isEnabled()) {
                    NotificationManager.push(modName, "Module enabled", NotificationManager.Type.SUCCESS, duration);
                } else {
                    NotificationManager.push(modName, "Module disabled", NotificationManager.Type.ERROR, duration);
                }
            }
        } catch (Throwable ignored) {}
    }
}
