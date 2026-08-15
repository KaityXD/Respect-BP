package kat.respect.b2.module;

import java.util.ArrayList;
import java.util.List;

/**
 * Registry of loaded modules. Module implementations are delivered encrypted
 * from the auth server and instantiated reflectively by
 * {@code RemoteModuleManager} — this class holds no compile-time reference to
 * them.
 */
public final class ModuleManager {
    public static final ModuleManager INSTANCE = new ModuleManager();

    private final List<Module> modules = new ArrayList<>();
    private List<Module> enabledModules = new ArrayList<>();

    private ModuleManager() {
    }

    public void register(Module mod) {
        if (mod == null) return;
        modules.add(mod);
        rebuildSnapshots();
    }

    public void registerAll(Module... mods) {
        for (Module mod : mods) {
            modules.add(mod);
        }
        rebuildSnapshots();
    }

    public void clear() {
        for (Module mod : modules) {
            if (mod.isEnabled()) mod.setEnabled(false);
        }
        modules.clear();
        rebuildSnapshots();
    }

    public List<Module> getModules() {
        return modules;
    }

    public List<Module> getByCategory(Category category) {
        List<Module> result = new ArrayList<>();
        for (Module mod : modules) {
            if (mod.getCategory() == category) result.add(mod);
        }
        return result;
    }

    public List<Module> getEnabledModules() {
        return enabledModules;
    }

    @SuppressWarnings("unchecked")
    public <T extends Module> T getModule(Class<T> clazz) {
        for (Module mod : modules) {
            if (mod.getClass() == clazz) return (T) mod;
        }
        return null;
    }

    public Module getModuleByName(String name) {
        for (Module mod : modules) {
            if (mod.getName().equalsIgnoreCase(name)) return mod;
        }
        return null;
    }

    public void onStateChanged(Module module) {
        rebuildSnapshots();
    }

    private void rebuildSnapshots() {
        List<Module> enabled = new ArrayList<>();
        for (Module mod : modules) {
            if (mod.isEnabled()) enabled.add(mod);
        }
        this.enabledModules = enabled;
    }
}
