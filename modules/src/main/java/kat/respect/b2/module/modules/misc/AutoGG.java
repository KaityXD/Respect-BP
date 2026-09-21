package kat.respect.b2.module.modules.misc;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.StringSetting;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;

import java.util.List;
import java.util.Locale;

public class AutoGG extends Module {

    private final ModeSetting message = new ModeSetting("Message", "gg", "gg", "Good game!", "Respect Client on top!", "gg wp", "Custom");
    private final StringSetting customText = new StringSetting("Custom Text", "gg");
    private final NumberSetting delay = new NumberSetting("Delay", 0.0, 5000.0, 1000.0, 100.0);

    private long triggerTime = -1L;

    public AutoGG() {
        super("Auto GG", "Automatically says GG in chat when the match ends", Category.MISC);
        addPublicSettings(message, customText, delay);
        customText.setVisibility(() -> message.isMode("Custom"));
    }

    @Override
    protected void onDisable() {
        triggerTime = -1L;
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!isEnabled() || mc.player == null) return;

        if (triggerTime > 0 && System.currentTimeMillis() - triggerTime >= delay.getValueLong()) {
            triggerTime = -1L;
            sendGG();
        }
    }

    @EventHandler
    public void onPacket(PacketEvent event) {
        if (!isEnabled() || mc.player == null) return;
        if (event.getDirection() != PacketEvent.Direction.RECEIVE) return;

        Packet<?> packet = event.getPacket();
        if (packet instanceof ClientboundSystemChatPacket chatPacket) {
            String text = chatPacket.content().getString().toLowerCase(Locale.ROOT);
            if (isGameOver(text)) {
                if (triggerTime <= 0) {
                    triggerTime = System.currentTimeMillis();
                }
            }
        }
    }

    private boolean isGameOver(String text) {
        return text.contains("winner")
                || text.contains("won the game")
                || text.contains("victory")
                || text.contains("1st place")
                || text.contains("game over")
                || text.contains("has won")
                || text.contains("you won")
                || text.contains("bedwars");
    }

    private void sendGG() {
        if (mc.player == null || mc.getConnection() == null) return;
        String text = message.isMode("Custom") ? customText.getValue() : message.getValue();
        try {
            mc.player.connection.sendChat(text);
        } catch (Throwable ignored) {}
    }
}
