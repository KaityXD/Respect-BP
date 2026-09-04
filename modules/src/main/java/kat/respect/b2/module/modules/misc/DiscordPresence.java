package kat.respect.b2.module.modules.misc;

import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import net.minecraft.client.multiplayer.ServerData;

public class DiscordPresence extends Module {
    private final BooleanSetting showServerIp = new BooleanSetting("Show Server IP", true);
    private final BooleanSetting showElapsedTime = new BooleanSetting("Show Elapsed Time", true);

    private long startTimestamp;

    public DiscordPresence() {
        super("DiscordRPC", "Broadcasts real-time client status, server endpoint telemetry, and elapsed in-game combat session timestamps through Discord Rich Presence IPC pipes", Category.MISC);
        addSettings(showServerIp, showElapsedTime);
    }

    @Override
    protected void onEnable() {
        this.startTimestamp = System.currentTimeMillis();
    }

    @Override
    protected void onDisable() {
    }

    public String getPresenceDetails() {
        if (mc.player != null && mc.getCurrentServer() != null) {
            ServerData serverInfo = mc.getCurrentServer();
            return showServerIp.getValue() ? "Playing on " + serverInfo.ip : "Playing Multiplayer";
        } else if (mc.player != null && mc.isSingleplayer()) {
            return "Playing Singleplayer";
        } else {
            return "In Main Menu";
        }
    }

    public long getStartTimestamp() {
        return startTimestamp;
    }
}
