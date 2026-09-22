package kat.respect.b2.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.*;

public final class ConfigSerializer {
    private ConfigSerializer() {}

    public static JsonObject serializeModule(Module module) {
        JsonObject obj = new JsonObject();
        obj.addProperty("enabled", module.isEnabled());
        obj.addProperty("key", module.getKey());

        JsonObject settingsObj = new JsonObject();
        for (Setting<?> setting : module.getSettings()) {
            serializeSetting(setting, settingsObj);
        }
        obj.add("settings", settingsObj);
        return obj;
    }

    public static void deserializeModule(Module module, JsonObject moduleObj) {
        if (moduleObj == null) return;

        if (moduleObj.has("key")) {
            module.setKey(moduleObj.get("key").getAsInt());
        }

        if (moduleObj.has("settings") && moduleObj.get("settings").isJsonObject()) {
            JsonObject settingsObj = moduleObj.getAsJsonObject("settings");
            for (Setting<?> setting : module.getSettings()) {
                if (settingsObj.has(setting.getName())) {
                    deserializeSetting(setting, settingsObj.get(setting.getName()));
                }
            }
        }

        if (moduleObj.has("enabled")) {
            module.setEnabled(moduleObj.get("enabled").getAsBoolean());
        }
    }

    public static void serializeSetting(Setting<?> setting, JsonObject out) {
        if (setting instanceof BooleanSetting bs) {
            out.addProperty(bs.getName(), bs.getValue());
        } else if (setting instanceof NumberSetting ns) {
            out.addProperty(ns.getName(), ns.getValue());
        } else if (setting instanceof RangeSetting rs) {
            JsonObject rangeObj = new JsonObject();
            rangeObj.addProperty("min", rs.getMinValue());
            rangeObj.addProperty("max", rs.getMaxValue());
            out.add(rs.getName(), rangeObj);
        } else if (setting instanceof ModeSetting ms) {
            out.addProperty(ms.getName(), ms.getValue());
        } else if (setting instanceof EnumSetting<?> es) {
            out.addProperty(es.getName(), es.getValue().name());
        } else if (setting instanceof KeySetting ks) {
            out.addProperty(ks.getName(), ks.getValue());
        } else if (setting instanceof ColorSetting cs) {
            out.addProperty(cs.getName(), cs.getValue());
        } else if (setting instanceof StringSetting ss) {
            out.addProperty(ss.getName(), ss.getValue());
        }
    }

    @SuppressWarnings("unchecked")
    public static void deserializeSetting(Setting<?> setting, JsonElement el) {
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
        } catch (Throwable ignored) {}
    }
}
