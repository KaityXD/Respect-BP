package kat.respect.b2.config;

import com.google.gson.*;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.gui.CategoryPanel;
import kat.respect.b2.gui.ClickGuiScreen;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import net.minecraft.client.Minecraft;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ConfigManager {
    private static ConfigManager instance;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Respect-Config-IO");
        t.setDaemon(true);
        return t;
    });

    private Path configDir;
    private String activeConfig = "default";

    private ConfigManager() {
        initDir();
    }

    public static synchronized ConfigManager getInstance() {
        if (instance == null) {
            instance = new ConfigManager();
        }
        return instance;
    }

    private void initDir() {
        try {
            Minecraft mc = Minecraft.getInstance();
            File gameDir = (mc != null) ? mc.gameDirectory : null;
            if (gameDir != null) {
                configDir = gameDir.toPath().resolve("respect").resolve("configs");
            } else {
                configDir = Path.of("respect", "configs");
            }
            Files.createDirectories(configDir);
        } catch (Throwable ignored) {
            configDir = Path.of("respect", "configs");
            try {
                Files.createDirectories(configDir);
            } catch (Throwable ignored2) {}
        }
    }

    public Path getConfigDir() {
        if (configDir == null) initDir();
        if (configDir == null) configDir = Path.of("respect", "configs");
        return configDir;
    }

    public Path getGuiConfigFile() {
        try {
            Minecraft mc = Minecraft.getInstance();
            File gameDir = (mc != null) ? mc.gameDirectory : null;
            Path base = gameDir != null ? gameDir.toPath().resolve("respect") : Path.of("respect");
            Files.createDirectories(base);
            return base.resolve("gui.json");
        } catch (Throwable e) {
            return Path.of("respect", "gui.json");
        }
    }

    public String getActiveConfig() {
        return activeConfig;
    }

    public void setActiveConfig(String name) {
        if (name != null && !name.isBlank()) {
            this.activeConfig = sanitizeName(name);
        }
    }

    private boolean isGuiModule(Module module) {
        if (module == null) return false;
        String name = module.getName();
        return "ClickGUI".equalsIgnoreCase(name) || "Click GUI".equalsIgnoreCase(name)
                || "ArrayLists".equalsIgnoreCase(name) || "ArrayList".equalsIgnoreCase(name)
                || module.getCategory() == kat.respect.b2.module.Category.INTERFACE
                || module.getCategory() == kat.respect.b2.module.Category.HUD;
    }

    public synchronized void saveConfig(String name) {
        if (name == null || name.isBlank()) name = "default";
        name = sanitizeName(name);
        this.activeConfig = name;

        List<Module> allModules = ModuleManager.INSTANCE.getModules();
        if (allModules.isEmpty()) return;

        try {
            Path dir = getConfigDir();
            Files.createDirectories(dir);

            JsonObject root = new JsonObject();
            root.addProperty("format_version", 2);
            root.addProperty("profile", name);

            JsonObject modulesObj = new JsonObject();
            for (Module module : allModules) {
                if (isGuiModule(module)) continue;
                modulesObj.add(module.getName(), ConfigSerializer.serializeModule(module));
            }
            root.add("modules", modulesObj);

            atomicWrite(dir.resolve(name + ".json"), GSON.toJson(root));
        } catch (Throwable t) {
            System.err.println("[respect] Failed to save config '" + name + "': " + t);
        }
    }

    public synchronized boolean loadConfig(String name) {
        if (name == null || name.isBlank()) name = "default";
        name = sanitizeName(name);

        File file = getConfigDir().resolve(name + ".json").toFile();
        if (!file.exists()) return false;

        try (FileReader reader = new FileReader(file)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            if (root.has("modules") && root.get("modules").isJsonObject()) {
                JsonObject modulesObj = root.getAsJsonObject("modules");
                for (Module module : ModuleManager.INSTANCE.getModules()) {
                    if (isGuiModule(module)) continue;
                    if (modulesObj.has(module.getName())) {
                        ConfigSerializer.deserializeModule(module, modulesObj.getAsJsonObject(module.getName()));
                    }
                }
            }
            this.activeConfig = name;
            return true;
        } catch (Throwable t) {
            System.err.println("[respect] Failed to load config '" + name + "': " + t);
            return false;
        }
    }

    public synchronized void saveGui() {
        try {
            Path file = getGuiConfigFile();
            JsonObject root = new JsonObject();

            for (Module module : ModuleManager.INSTANCE.getModules()) {
                if (isGuiModule(module)) {
                    JsonObject moduleObj = ConfigSerializer.serializeModule(module);
                    root.add(module.getName(), moduleObj);
                }
            }

            ClickGuiScreen screen = ClickGuiScreen.getInstance();
            if (screen != null) {
                if (screen.getPanels() != null) {
                    JsonObject panelsObj = new JsonObject();
                    for (CategoryPanel panel : screen.getPanels()) {
                        JsonObject pObj = new JsonObject();
                        pObj.addProperty("x", panel.getX());
                        pObj.addProperty("y", panel.getY());
                        pObj.addProperty("collapsed", panel.isCollapsed());
                        panelsObj.add(panel.getCategory().name(), pObj);
                    }
                    root.add("panels", panelsObj);
                }

                if (screen.getConfigPanel() != null) {
                    JsonObject cpObj = new JsonObject();
                    cpObj.addProperty("x", screen.getConfigPanel().getX());
                    cpObj.addProperty("y", screen.getConfigPanel().getY());
                    cpObj.addProperty("collapsed", screen.getConfigPanel().isCollapsed());
                    root.add("configPanel", cpObj);
                }

                if (screen.getPanelMode() != null) {
                    JsonObject pmObj = new JsonObject();
                    pmObj.addProperty("x", screen.getPanelMode().getX());
                    pmObj.addProperty("y", screen.getPanelMode().getY());
                    root.add("panelMode", pmObj);
                }
            }

            JsonArray friendsArray = new JsonArray();
            for (String friend : FriendManager.INSTANCE.getFriends()) {
                friendsArray.add(friend);
            }
            root.add("friends", friendsArray);

            atomicWrite(file, GSON.toJson(root));
        } catch (Throwable t) {
            System.err.println("[respect] Failed to save gui state: " + t);
        }
    }

    public synchronized void loadGui() {
        try {
            File file = getGuiConfigFile().toFile();
            if (!file.exists()) return;

            try (FileReader reader = new FileReader(file)) {
                JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();

                for (Module module : ModuleManager.INSTANCE.getModules()) {
                    if (isGuiModule(module) && root.has(module.getName())) {
                        ConfigSerializer.deserializeModule(module, root.getAsJsonObject(module.getName()));
                    }
                }

                try {
                    ClickGuiScreen screen = ClickGuiScreen.getInstance();
                    if (screen != null) {
                        if (root.has("panels") && root.get("panels").isJsonObject() && screen.getPanels() != null) {
                            JsonObject panelsObj = root.getAsJsonObject("panels");
                            for (CategoryPanel panel : screen.getPanels()) {
                                String catName = panel.getCategory().name();
                                if (panelsObj.has(catName)) {
                                    JsonObject pObj = panelsObj.getAsJsonObject(catName);
                                    if (pObj.has("x")) panel.setX(pObj.get("x").getAsInt());
                                    if (pObj.has("y")) panel.setY(pObj.get("y").getAsInt());
                                    if (pObj.has("collapsed")) panel.setCollapsed(pObj.get("collapsed").getAsBoolean());
                                }
                            }
                        }

                        if (root.has("configPanel") && root.get("configPanel").isJsonObject() && screen.getConfigPanel() != null) {
                            JsonObject cpObj = root.getAsJsonObject("configPanel");
                            if (cpObj.has("x")) screen.getConfigPanel().setX(cpObj.get("x").getAsInt());
                            if (cpObj.has("y")) screen.getConfigPanel().setY(cpObj.get("y").getAsInt());
                            if (cpObj.has("collapsed")) screen.getConfigPanel().setCollapsed(cpObj.get("collapsed").getAsBoolean());
                        }

                        if (root.has("panelMode") && root.get("panelMode").isJsonObject() && screen.getPanelMode() != null) {
                            JsonObject pmObj = root.getAsJsonObject("panelMode");
                            int px = pmObj.has("x") ? pmObj.get("x").getAsInt() : screen.getPanelMode().getX();
                            int py = pmObj.has("y") ? pmObj.get("y").getAsInt() : screen.getPanelMode().getY();
                            screen.getPanelMode().setPosition(px, py);
                        }
                    }
                } catch (Throwable ignored) {}

                if (root.has("friends") && root.get("friends").isJsonArray()) {
                    FriendManager.INSTANCE.clear();
                    for (JsonElement el : root.getAsJsonArray("friends")) {
                        if (el.isJsonPrimitive()) {
                            FriendManager.INSTANCE.addFriend(el.getAsString());
                        }
                    }
                }
            }
        } catch (Throwable t) {
            System.err.println("[respect] Failed to load gui state: " + t);
        }
    }

    public void saveDefault() {
        saveConfig("default");
        saveGui();
    }

    public void loadDefault() {
        loadGui();
        if (!loadConfig("default")) {
            saveDefault();
        }
    }

    public List<String> listConfigs() {
        List<String> list = new ArrayList<>();
        File dir = getConfigDir().toFile();
        if (dir.exists() && dir.isDirectory()) {
            File[] files = dir.listFiles((d, fName) -> fName.endsWith(".json"));
            if (files != null) {
                for (File f : files) {
                    String fname = f.getName();
                    list.add(fname.substring(0, fname.length() - 5));
                }
            }
        }
        return list;
    }

    public boolean deleteConfig(String name) {
        if (name == null || name.isBlank()) return false;
        name = sanitizeName(name);
        File file = getConfigDir().resolve(name + ".json").toFile();
        return file.exists() && file.delete();
    }

    public String exportConfig(String name) {
        if (name == null || name.isBlank()) return null;
        name = sanitizeName(name);
        File file = getConfigDir().resolve(name + ".json").toFile();
        if (!file.exists()) return null;
        try {
            return Files.readString(file.toPath());
        } catch (Throwable ignored) {
            return null;
        }
    }

    public boolean writeConfig(String name, String content) {
        if (name == null || name.isBlank() || content == null) return false;
        name = sanitizeName(name);
        try {
            Path dir = getConfigDir();
            Files.createDirectories(dir);
            atomicWrite(dir.resolve(name + ".json"), content);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void atomicWrite(Path target, String content) throws Exception {
        Path parent = target.getParent();
        if (parent != null) Files.createDirectories(parent);
        Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
        Files.writeString(tmp, content);
        Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private String sanitizeName(String name) {
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
