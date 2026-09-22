package kat.respect.b2.command.impl;

import kat.respect.b2.command.Command;
import kat.respect.b2.util.ChatUtils;
import net.minecraft.client.Minecraft;

public final class HwidCommand extends Command {
    public HwidCommand() {
        super("hwid", "View and copy your HWID to clipboard", ".hwid");
    }

    @Override
    public void execute(String[] args) {
        String hwid = kat.respect.b2.auth.Hwid.get();
        ChatUtils.info("Your HWID: " + hwid);
        try {
            Minecraft.getInstance().keyboardHandler.setClipboard(hwid);
            ChatUtils.info("Copied HWID to clipboard!");
        } catch (Exception ignored) {}
    }
}
