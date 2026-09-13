package kat.respect.b2.module.modules.misc;

import kat.respect.b2.bridge.NameProtectBridge;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.StringSetting;

public class NameProtect extends Module {

    private final StringSetting alias = new StringSetting("Alias",
            "Text rendered instead of your username", "Respect");

    private final NameProtectBridge.Hook hook = new NameProtectBridge.Hook() {
        @Override
        public boolean isEnabled() {
            return NameProtect.this.isEnabled();
        }

        @Override
        public String getTarget() {
            return mc.player != null ? mc.player.getGameProfile().name() : "";
        }

        @Override
        public String getReplacement() {
            return alias.getValue() == null ? "" : alias.getValue();
        }
    };

    public NameProtect() {
        super("NameProtect", "Hides your username in chat, tab list, and nametags", Category.MISC);
        addSettings(alias);
    }

    @Override
    protected void onEnable() {
        NameProtectBridge.register(hook);
    }

    @Override
    protected void onDisable() {
        NameProtectBridge.unregister(hook);
    }
}
