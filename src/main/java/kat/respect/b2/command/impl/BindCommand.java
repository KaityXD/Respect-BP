package kat.respect.b2.command.impl;

import kat.respect.b2.command.Command;
import kat.respect.b2.config.ConfigManager;
import kat.respect.b2.keybind.KeybindManager;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.util.ChatUtils;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.NotificationManager;
import org.lwjgl.glfw.GLFW;

public final class BindCommand extends Command {
    public BindCommand() {
        super("bind", "Bind a module to a key", ".bind <module> <key|none>", "b");
    }

    @Override
    public void execute(String[] args) {
        if (args.length < 3) {
            ChatUtils.warn("Usage: " + getSyntax());
            return;
        }

        String modName = args[1];
        Module module = ModuleManager.INSTANCE.getModuleByName(modName);
        if (module == null) {
            ChatUtils.error("Module not found: " + modName);
            return;
        }

        String keyStr = args[2].toUpperCase();
        if (keyStr.equals("NONE") || keyStr.equals("0") || keyStr.equals("-1")) {
            module.setKey(GLFW.GLFW_KEY_UNKNOWN);
            ConfigManager.getInstance().saveGui();
            NotificationManager.push("Keybind", "Unbound " + module.getName(), NotificationManager.Type.INFO);
            return;
        }

        int keyCode = KeyUtils.getKeyCode(keyStr);
        if (keyCode == GLFW.GLFW_KEY_UNKNOWN) {
            ChatUtils.error("Unknown key: " + args[2]);
            return;
        }

        module.setKey(keyCode);
        ConfigManager.getInstance().saveGui();
        NotificationManager.push("Keybind", "Bound " + module.getName() + " to " + KeyUtils.getKeyName(keyCode),
                NotificationManager.Type.SUCCESS);
    }
}
