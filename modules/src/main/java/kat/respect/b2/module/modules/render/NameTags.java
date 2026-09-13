package kat.respect.b2.module.modules.render;

import kat.respect.b2.bridge.NameTagsBridge;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;

public class NameTags extends Module implements NameTagsBridge.Hook {

    private final BooleanSetting showSelf = new BooleanSetting("Show Own", "Show your own nametag", false);
    private final BooleanSetting showHealth = new BooleanSetting("Health", "Show health on the tag", true);
    private final BooleanSetting showPing = new BooleanSetting("Ping", "Show latency on the tag", false);
    private final BooleanSetting showScoreboard = new BooleanSetting("Scoreboard",
            "Keep the vanilla scoreboard line below the name", true);
    private final BooleanSetting highlightFriends = new BooleanSetting("Friends",
            "Color friends differently", true);

    public NameTags() {
        super("NameTags", "Custom player nametags with health and ping", Category.RENDER);
        addSettings(showSelf, showHealth, showPing, showScoreboard, highlightFriends);
    }

    @Override
    protected void onEnable() {
        NameTagsBridge.register(this);
    }

    @Override
    protected void onDisable() {
        NameTagsBridge.unregister(this);
    }

    @Override
    public boolean shouldRender(Player player, boolean self) {
        return !self || showSelf.getValue();
    }

    @Override
    public List<NameTagsBridge.Line> buildLines(Player player, Component nameTag, Component scoreText) {
        List<NameTagsBridge.Line> lines = new ArrayList<>();

        MutableComponent nameLine = nameTag != null ? nameTag.copy() : Component.literal("player");
        if (highlightFriends.getValue() && FriendManager.INSTANCE.isFriend(player.getGameProfile().name())) {
            nameLine.withStyle(ChatFormatting.AQUA);
        }
        lines.add(new NameTagsBridge.Line(nameLine, 0));

        int y = 10;
        if (showScoreboard.getValue() && scoreText != null) {
            lines.add(new NameTagsBridge.Line(scoreText.copy(), y));
            y += 10;
        }

        if (showHealth.getValue() || showPing.getValue()) {
            MutableComponent info = Component.empty();
            boolean hasInfo = false;

            if (showHealth.getValue()) {
                float health = player.getHealth();
                ChatFormatting color = health > 15.0f ? ChatFormatting.GREEN
                        : health > 8.0f ? ChatFormatting.YELLOW : ChatFormatting.RED;
                info.append(Component.literal(format(health)).withStyle(color));
                info.append(Component.literal(" HP").withStyle(ChatFormatting.DARK_GRAY));
                hasInfo = true;

                float absorption = player.getAbsorptionAmount();
                if (absorption > 0.0f) {
                    info.append(Component.literal(" +" + format(absorption)).withStyle(ChatFormatting.GOLD));
                }
            }

            if (showPing.getValue()) {
                PlayerInfo playerInfo = mc.getConnection() != null ? mc.getConnection().getPlayerInfo(player.getUUID()) : null;
                if (playerInfo != null) {
                    if (hasInfo) info.append(Component.literal(" "));
                    info.append(Component.literal(playerInfo.getLatency() + "ms").withStyle(ChatFormatting.GRAY));
                    hasInfo = true;
                }
            }

            if (hasInfo) {
                lines.add(new NameTagsBridge.Line(info, y));
            }
        }

        return lines;
    }

    private static String format(float value) {
        return value == Math.round(value) ? String.valueOf((int) value) : String.format("%.1f", value);
    }
}
