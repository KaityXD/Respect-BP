package kat.respect.b2.module.modules.misc;

import kat.respect.b2.RespectB2;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.modules.misc.discordpresence.DiscordIpcClient;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.StringSetting;
import kat.respect.b2.util.NotificationManager;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.resources.Identifier;

public class DiscordPresence extends Module {

    private static final String DEFAULT_APPLICATION_ID = "1489992302700134421";

    private final StringSetting applicationId = new StringSetting("Application ID",
            "Discord application (client) ID used for Rich Presence", DEFAULT_APPLICATION_ID);
    private final StringSetting detailsTemplate = new StringSetting("Details",
            "Placeholders: {activity} {server} {dimension} {player} {version} {client}",
            "{activity}");
    private final StringSetting stateTemplate = new StringSetting("State",
            "Placeholders: {activity} {server} {dimension} {player} {version} {client}",
            "Respect {version}");
    private final StringSetting largeImage = new StringSetting("Large Image",
            "Asset key uploaded to your Discord application (blank = none)", "");
    private final StringSetting largeText = new StringSetting("Large Image Text",
            "Tooltip for the large image", "");
    private final StringSetting smallImage = new StringSetting("Small Image",
            "Asset key uploaded to your Discord application (blank = none)", "");
    private final StringSetting smallText = new StringSetting("Small Image Text",
            "Tooltip for the small image", "");
    private final BooleanSetting showServerIp = new BooleanSetting("Show Server IP",
            "Show the server address in placeholders", true);
    private final BooleanSetting showElapsedTime = new BooleanSetting("Show Elapsed Time",
            "Show a session timer on your Discord profile", true);

    private DiscordIpcClient rpc;
    private long startTimestamp;
    private long lastUpdate;
    private String activeClientId = "";

    public DiscordPresence() {
        super("DiscordRPC", "Shows what you are doing in Minecraft on Discord", Category.MISC);
        addSettings(applicationId, detailsTemplate, stateTemplate,
                largeImage, largeText, smallImage, smallText,
                showServerIp, showElapsedTime);
    }

    @Override
    protected void onEnable() {
        startTimestamp = System.currentTimeMillis();
        lastUpdate = 0L;
        activeClientId = "";
        rpc = new DiscordIpcClient();
        connect();
    }

    @Override
    protected void onDisable() {
        if (rpc != null) {
            rpc.stop();
            rpc = null;
        }
        activeClientId = "";
    }

    private void connect() {
        String id = applicationId.getValue() == null ? "" : applicationId.getValue().trim();
        if (id.isEmpty()) {
            NotificationManager.push("DiscordRPC", "Set an Application ID to enable Rich Presence",
                    NotificationManager.Type.WARNING);
            return;
        }
        activeClientId = id;
        rpc.start(id);
        updatePresence();
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (event.getPhase() != TickEvent.Phase.PRE) return;
        if (!isEnabled() || rpc == null) return;

        String id = applicationId.getValue() == null ? "" : applicationId.getValue().trim();
        if (!id.equals(activeClientId)) {
            connect();
            return;
        }

        long now = System.currentTimeMillis();
        if (now - lastUpdate < 1_000L) return;
        lastUpdate = now;
        updatePresence();
    }

    private void updatePresence() {
        if (rpc == null || activeClientId.isEmpty()) return;
        String details = applyPlaceholders(detailsTemplate.getValue());
        String state = applyPlaceholders(stateTemplate.getValue());
        rpc.setPresence(
                details,
                state,
                showElapsedTime.getValue() ? startTimestamp : -1L,
                largeImage.getValue(),
                largeText.getValue(),
                smallImage.getValue(),
                smallText.getValue()
        );
    }

    private String applyPlaceholders(String template) {
        if (template == null) return "";
        String activity = getPresenceDetails();
        String server = getServerName();
        return template
                .replace("{activity}", activity)
                .replace("{server}", server)
                .replace("{dimension}", getDimensionName())
                .replace("{player}", mc.player != null ? mc.player.getGameProfile().name() : "")
                .replace("{version}", RespectB2.VERSION)
                .replace("{client}", RespectB2.NAME);
    }

    private String getServerName() {
        if (mc.player != null && mc.getCurrentServer() != null) {
            return showServerIp.getValue() ? mc.getCurrentServer().ip : "Multiplayer";
        }
        if (mc.isSingleplayer()) return "Singleplayer";
        return "Main Menu";
    }

    private String getDimensionName() {
        if (mc.level == null) return "Menu";
        Identifier dimension = mc.level.dimension().identifier();
        String path = dimension.getPath();
        return switch (path) {
            case "overworld" -> "Overworld";
            case "the_nether" -> "Nether";
            case "the_end" -> "End";
            default -> {
                String cleaned = path.replace('_', ' ');
                StringBuilder sb = new StringBuilder(cleaned.length());
                boolean capitalize = true;
                for (char c : cleaned.toCharArray()) {
                    sb.append(capitalize ? Character.toUpperCase(c) : c);
                    capitalize = c == ' ';
                }
                yield sb.toString();
            }
        };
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
