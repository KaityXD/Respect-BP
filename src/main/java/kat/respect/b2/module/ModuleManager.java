package kat.respect.b2.module;

import kat.respect.b2.module.modules.client.*;
import kat.respect.b2.module.modules.combat.*;
import kat.respect.b2.module.modules.misc.*;
import kat.respect.b2.module.modules.movement.*;
import kat.respect.b2.module.modules.render.*;

import java.util.ArrayList;
import java.util.List;

public final class ModuleManager {
    public static final ModuleManager INSTANCE = new ModuleManager();

    private final List<Module> modules = new ArrayList<>();
    private List<Module> enabledModules = new ArrayList<>();

    private ModuleManager() {
        registerAll(
                // Client & Interface
                new ClickGUI(),
                new DiscordPresence(),

                // Combat
                new KillAura(),
                new AimAssist(),
                new AntiBot(),
                new TriggerBot(),
                new Crystal(),
                new CrystalOptimizer(),
                new Dtap(),
                new ShieldStun(),
                new Anchor(),
                new SafeAnchor(),
                new KeyAnchor(),
                new MaceSwap(),
                new LungeAssist(),
                new AutoMace(),
                new WTap(),
                new Reach(),
                new Hitbox(),
                new HitFlick(),
                new AutoPot(),
                new AutoPotRefill(),
                new AutoCart(),

                // Movement
                new MovementFix(),
                new DiveBomb(),
                new KeyPearlMacro(),
                new PearlCatch(),
                new JumpReset(),

                // Misc
                new Teams(),
                new Friends(),
                new AutoInventoryTotem(),
                new HoverTotem(),
                new TotemOffhand(),

                // Render
                new FreeLook()
        );
    }

    private void registerAll(Module... mods) {
        for (Module mod : mods) {
            modules.add(mod);
        }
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
