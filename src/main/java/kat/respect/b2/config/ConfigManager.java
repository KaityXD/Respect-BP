package kat.respect.b2.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.gui.CategoryPanel;
import kat.respect.b2.gui.ClickGuiScreen;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.*;
import net.minecraft.client.Minecraft;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class ConfigManager {
    private static ConfigManager instance;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private Path configDir;

    private ConfigManager() {
        initDir();
    }

    public static ConfigManager getInstance() {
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
        } catch (Exception ignored) {
            configDir = Path.of("respect", "configs");
            try {
                Files.createDirectories(configDir);
            } catch (Exception ignored2) {}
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
        } catch (Exception e) {
            return Path.of("respect", "gui.json");
        }
    }

    private boolean isClickGuiModule(Module module) {
        if (module == null) return false;
        String name = module.getName();
        return "ClickGUI".equalsIgnoreCase(name) || "Click GUI".equalsIgnoreCase(name);
    }

    private boolean isArrayListModule(Module module) {
        if (module == null) return false;
        String name = module.getName();
        return "ArrayLists".equalsIgnoreCase(name) || "ArrayList".equalsIgnoreCase(name);
    }

    private boolean isGuiModule(Module module) {
        if (module == null) return false;
        if (module.getCategory() == kat.respect.b2.module.Category.INTERFACE || module.getCategory() == kat.respect.b2.module.Category.HUD) return true;
        return isClickGuiModule(module) || isArrayListModule(module);
    }

    public void saveConfig(String name) {
        if (name == null || name.isBlank()) name = "default";
        name = sanitizeName(name);

        List<Module> allModules = ModuleManager.INSTANCE.getModules();
        if (allModules.isEmpty()) {
            return;
        }

        try {
            Path dir = getConfigDir();
            Files.createDirectories(dir);
            File file = dir.resolve(name + ".json").toFile();

            JsonObject root = new JsonObject();

            JsonObject modulesObj = new JsonObject();
            for (Module module : allModules) {
                if (isGuiModule(module)) continue;

                JsonObject moduleObj = new JsonObject();
                moduleObj.addProperty("enabled", module.isEnabled());
                moduleObj.addProperty("key", module.getKey());

                JsonObject settingsObj = new JsonObject();
                serializeSettings(module, settingsObj);
                moduleObj.add("settings", settingsObj);
                modulesObj.add(module.getName(), moduleObj);
            }
            root.add("modules", modulesObj);

            try (FileWriter writer = new FileWriter(file)) {
                GSON.toJson(root, writer);
            }
        } catch (Exception ignored) {
        }
    }

    public boolean loadConfig(String name) {
        if (name == null || name.isBlank()) name = "default";
        name = sanitizeName(name);

        File file = getConfigDir().resolve(name + ".json").toFile();
        if (!file.exists()) {
            return false;
        }

        try (FileReader reader = new FileReader(file)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();

            if (root.has("modules") && root.get("modules").isJsonObject()) {
                JsonObject modulesObj = root.getAsJsonObject("modules");
                for (Module module : ModuleManager.INSTANCE.getModules()) {
                    if (isGuiModule(module)) continue;

                    if (modulesObj.has(module.getName())) {
                        JsonObject moduleObj = modulesObj.getAsJsonObject(module.getName());
                        if (moduleObj.has("key")) {
                            module.setKey(moduleObj.get("key").getAsInt());
                        }
                        if (moduleObj.has("settings") && moduleObj.get("settings").isJsonObject()) {
                            deserializeSettings(module, moduleObj.getAsJsonObject("settings"));
                        }
                        if (moduleObj.has("enabled")) {
                            module.setEnabled(moduleObj.get("enabled").getAsBoolean());
                        }
                    }
                }
            }

            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public void saveGui() {
        try {
            Path file = getGuiConfigFile();
            JsonObject root = new JsonObject();

            for (Module module : ModuleManager.INSTANCE.getModules()) {
                if (isClickGuiModule(module)) {
                    JsonObject moduleObj = new JsonObject();
                    moduleObj.addProperty("key", module.getKey());
                    JsonObject settingsObj = new JsonObject();
                    serializeSettings(module, settingsObj);
                    moduleObj.add("settings", settingsObj);
                    root.add("clickGui", moduleObj);
                } else if (isArrayListModule(module)) {
                    JsonObject moduleObj = new JsonObject();
                    moduleObj.addProperty("enabled", module.isEnabled());
                    moduleObj.addProperty("key", module.getKey());
                    JsonObject settingsObj = new JsonObject();
                    serializeSettings(module, settingsObj);
                    moduleObj.add("settings", settingsObj);
                    root.add("arrayList", moduleObj);
                }
            }

            JsonObject panelsObj = new JsonObject();
            try {
                ClickGuiScreen screen = ClickGuiScreen.getInstance();
                if (screen != null && screen.getPanels() != null) {
                    for (CategoryPanel panel : screen.getPanels()) {
                        JsonObject panelObj = new JsonObject();
                        panelObj.addProperty("x", panel.getX());
                        panelObj.addProperty("y", panel.getY());
                        panelObj.addProperty("collapsed", panel.isCollapsed());
                        panelsObj.add(panel.getCategory().name(), panelObj);
                    }
                }
                root.add("panels", panelsObj);

                if (screen != null && screen.getConfigPanel() != null) {
                    JsonObject configPanelObj = new JsonObject();
                    configPanelObj.addProperty("x", screen.getConfigPanel().getSavedX());
                    configPanelObj.addProperty("y", screen.getConfigPanel().getSavedY());
                    configPanelObj.addProperty("collapsed", screen.getConfigPanel().isCollapsed());
                    root.add("configPanel", configPanelObj);
                }

                if (screen != null && screen.getPanelMode() != null) {
                    JsonObject panelModeObj = new JsonObject();
                    panelModeObj.addProperty("x", screen.getPanelMode().getX());
                    panelModeObj.addProperty("y", screen.getPanelMode().getY());
                    root.add("panelMode", panelModeObj);
                }
            } catch (Throwable ignored) {
            }

            JsonArray friendsArr = new JsonArray();
            for (String friend : FriendManager.INSTANCE.getFriends()) {
                friendsArr.add(friend);
            }
            root.add("friends", friendsArr);

            try (FileWriter writer = new FileWriter(file.toFile())) {
                GSON.toJson(root, writer);
            }
        } catch (Exception e) {
            System.err.println("[respect] Failed to save gui: " + e);
        }
    }

    public void loadGui() {
        try {
            File file = getGuiConfigFile().toFile();
            if (!file.exists()) return;

            try (FileReader reader = new FileReader(file)) {
                JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();

                if (root.has("clickGui") && root.get("clickGui").isJsonObject()) {
                    JsonObject moduleObj = root.getAsJsonObject("clickGui");
                    for (Module module : ModuleManager.INSTANCE.getModules()) {
                        if (isClickGuiModule(module)) {
                            if (moduleObj.has("key")) {
                                module.setKey(moduleObj.get("key").getAsInt());
                            }
                            if (moduleObj.has("settings") && moduleObj.get("settings").isJsonObject()) {
                                deserializeSettings(module, moduleObj.getAsJsonObject("settings"));
                            }
                            break;
                        }
                    }
                }

                if (root.has("arrayList") && root.get("arrayList").isJsonObject()) {
                    JsonObject moduleObj = root.getAsJsonObject("arrayList");
                    for (Module module : ModuleManager.INSTANCE.getModules()) {
                        if (isArrayListModule(module)) {
                            if (moduleObj.has("enabled")) {
                                module.setEnabled(moduleObj.get("enabled").getAsBoolean());
                            }
                            if (moduleObj.has("key")) {
                                module.setKey(moduleObj.get("key").getAsInt());
                            }
                            if (moduleObj.has("settings") && moduleObj.get("settings").isJsonObject()) {
                                deserializeSettings(module, moduleObj.getAsJsonObject("settings"));
                            }
                            break;
                        }
                    }
                }

                try {
                    if (root.has("panels") && root.get("panels").isJsonObject()) {
                        JsonObject panelsObj = root.getAsJsonObject("panels");
                        ClickGuiScreen screen = ClickGuiScreen.getInstance();
                        if (screen != null && screen.getPanels() != null) {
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
                    }

                    if (root.has("configPanel") && root.get("configPanel").isJsonObject()) {
                        JsonObject cpObj = root.getAsJsonObject("configPanel");
                        ClickGuiScreen screen = ClickGuiScreen.getInstance();
                        if (screen != null && screen.getConfigPanel() != null) {
                            if (cpObj.has("x")) screen.getConfigPanel().setX(cpObj.get("x").getAsInt());
                            if (cpObj.has("y")) screen.getConfigPanel().setY(cpObj.get("y").getAsInt());
                            if (cpObj.has("collapsed")) screen.getConfigPanel().setCollapsed(cpObj.get("collapsed").getAsBoolean());
                        }
                    }

                    if (root.has("panelMode") && root.get("panelMode").isJsonObject()) {
                        JsonObject pmObj = root.getAsJsonObject("panelMode");
                        ClickGuiScreen screen = ClickGuiScreen.getInstance();
                        if (screen != null && screen.getPanelMode() != null) {
                            int px = pmObj.has("x") ? pmObj.get("x").getAsInt() : screen.getPanelMode().getX();
                            int py = pmObj.has("y") ? pmObj.get("y").getAsInt() : screen.getPanelMode().getY();
                            screen.getPanelMode().setPosition(px, py);
                        }
                    }
                } catch (Throwable ignored) {
                }

                if (root.has("friends") && root.get("friends").isJsonArray()) {
                    FriendManager.INSTANCE.clear();
                    for (JsonElement el : root.getAsJsonArray("friends")) {
                        if (el.isJsonPrimitive()) {
                            FriendManager.INSTANCE.addFriend(el.getAsString());
                        }
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[respect] Failed to load gui: " + e);
        }
    }

    private void serializeSettings(Module module, JsonObject settingsObj) {
        for (Setting<?> setting : module.getSettings()) {
            if (setting instanceof BooleanSetting bs) {
                settingsObj.addProperty(bs.getName(), bs.getValue());
            } else if (setting instanceof NumberSetting ns) {
                settingsObj.addProperty(ns.getName(), ns.getValue());
            } else if (setting instanceof RangeSetting rs) {
                JsonObject rangeObj = new JsonObject();
                rangeObj.addProperty("min", rs.getMinValue());
                rangeObj.addProperty("max", rs.getMaxValue());
                settingsObj.add(rs.getName(), rangeObj);
            } else if (setting instanceof ModeSetting ms) {
                settingsObj.addProperty(ms.getName(), ms.getValue());
            } else if (setting instanceof EnumSetting<?> es) {
                settingsObj.addProperty(es.getName(), es.getValue().name());
            } else if (setting instanceof KeySetting ks) {
                settingsObj.addProperty(ks.getName(), ks.getValue());
            } else if (setting instanceof ColorSetting cs) {
                settingsObj.addProperty(cs.getName(), cs.getValue());
            } else if (setting instanceof StringSetting ss) {
                settingsObj.addProperty(ss.getName(), ss.getValue());
            }
        }
    }

    private void deserializeSettings(Module module, JsonObject settingsObj) {
        for (Setting<?> setting : module.getSettings()) {
            if (!settingsObj.has(setting.getName())) continue;
            JsonElement el = settingsObj.get(setting.getName());
            try {
                if (setting instanceof BooleanSetting bs && el.isJsonPrimitive()) {
                    bs.setValue(el.getAsBoolean());
                } else if (setting instanceof NumberSetting ns && el.isJsonPrimitive()) {
                    ns.setValue(el.getAsDouble());
                } else if (setting instanceof RangeSetting rs && el.isJsonObject()) {
                    JsonObject rObj = el.getAsJsonObject();
                    if (rObj.has("min")) rs.setMinValue(rObj.get("min").getAsDouble());
                    if (rObj.has("max")) rs.setMaxValue(rObj.get("max").getAsDouble());
                } else if (setting instanceof ModeSetting ms && el.isJsonPrimitive()) {
                    ms.setValue(el.getAsString());
                } else if (setting instanceof EnumSetting<?> es && el.isJsonPrimitive()) {
                    es.setValueByName(el.getAsString());
                } else if (setting instanceof KeySetting ks && el.isJsonPrimitive()) {
                    ks.setValue(el.getAsInt());
                } else if (setting instanceof ColorSetting cs && el.isJsonPrimitive()) {
                    cs.setValue(el.getAsInt());
                } else if (setting instanceof StringSetting ss && el.isJsonPrimitive()) {
                    ss.setValue(el.getAsString());
                }
            } catch (Exception ignored) {
            }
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
        if (file.exists()) {
            return file.delete();
        }
        return false;
    }

    public String exportConfig(String name) {
        if (name == null || name.isBlank()) return null;
        name = sanitizeName(name);
        File file = getConfigDir().resolve(name + ".json").toFile();
        if (!file.exists()) return null;
        try {
            return Files.readString(file.toPath());
        } catch (Exception ignored) {
            return null;
        }
    }

    public boolean writeConfig(String name, String content) {
        if (name == null || name.isBlank() || content == null) return false;
        name = sanitizeName(name);
        try {
            Path dir = getConfigDir();
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(name + ".json"), content);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private String sanitizeName(String name) {
        return name.replaceAll("[^a-zA-Z0-9_-]", "");
    }
}
