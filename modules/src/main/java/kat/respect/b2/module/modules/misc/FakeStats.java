package kat.respect.b2.module.modules.misc;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.StringSetting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;

import java.util.Locale;

public class FakeStats extends Module {

    private final StringSetting balance = new StringSetting("Balance", "1,250,000$");
    private final StringSetting kills = new StringSetting("Kills", "1,337");
    private final StringSetting deaths = new StringSetting("Deaths", "0");
    private final StringSetting rank = new StringSetting("Rank", "VIP+");
    private final BooleanSetting interceptBalCmd = new BooleanSetting("Intercept /bal", "Respond to /bal command locally with fake balance", true);

    public FakeStats() {
        super("FakeStats", "Spoofs balance, kills, and stats in local chat and status queries", Category.MISC);
        addPublicSettings(balance, kills, deaths, rank, interceptBalCmd);
    }

    @EventHandler
    public void onPacket(PacketEvent event) {
        if (!isEnabled() || mc.player == null) return;
        if (event.getDirection() != PacketEvent.Direction.SEND) return;

        Packet<?> packet = event.getPacket();
        if (!interceptBalCmd.getValue()) return;

        if (packet instanceof ServerboundChatCommandPacket cmdPacket) {
            String cmd = cmdPacket.command().toLowerCase(Locale.ROOT).trim();
            if (cmd.equals("bal") || cmd.equals("balance") || cmd.equals("money")) {
                event.setCancelled(true);
                mc.player.sendSystemMessage(Component.literal("§6[Economy] §aYour current balance: §e" + balance.getValue()));
            } else if (cmd.equals("stats")) {
                event.setCancelled(true);
                mc.player.sendSystemMessage(Component.literal("§6[Stats] §7Rank: §b" + rank.getValue() + " §7| Kills: §a" + kills.getValue() + " §7| Deaths: §c" + deaths.getValue() + " §7| Bal: §e" + balance.getValue()));
            }
        } else if (packet instanceof ServerboundChatPacket chatPacket) {
            String msg = chatPacket.message().toLowerCase(Locale.ROOT).trim();
            if (msg.equals("/bal") || msg.equals("/balance") || msg.equals("/money")) {
                event.setCancelled(true);
                mc.player.sendSystemMessage(Component.literal("§6[Economy] §aYour current balance: §e" + balance.getValue()));
            } else if (msg.equals("/stats")) {
                event.setCancelled(true);
                mc.player.sendSystemMessage(Component.literal("§6[Stats] §7Rank: §b" + rank.getValue() + " §7| Kills: §a" + kills.getValue() + " §7| Deaths: §c" + deaths.getValue() + " §7| Bal: §e" + balance.getValue()));
            }
        }
    }
}
