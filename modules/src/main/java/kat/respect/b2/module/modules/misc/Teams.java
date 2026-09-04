package kat.respect.b2.module.modules.misc;

import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

public class Teams extends Module {
    private final BooleanSetting scoreboardTeam = new BooleanSetting("Scoreboard Team", "Check Minecraft scoreboard team", true);
    private final BooleanSetting nameColor = new BooleanSetting("Name Color", "Check player name color", true);
    private final BooleanSetting prefix = new BooleanSetting("Prefix", "Check team prefix in display name", false);
    private final BooleanSetting armorColor = new BooleanSetting("Armor Color", "Check leather armor helmet color", true);

    public Teams() {
        super("Teams", "Filters friendly entities from all automated combat targeting pipelines via scoreboard alliances, nameplate text formatting, and armor-color heuristics", Category.MISC);
        addSettings(scoreboardTeam, nameColor, prefix, armorColor);
    }

    public boolean isTeammate(LivingEntity target) {
        if (!isEnabled() || target == null || mc.player == null) return false;
        if (!(target instanceof Player playerTarget)) return false;

        // 1. Scoreboard Team
        if (scoreboardTeam.getValue() && mc.player.isAlliedTo(playerTarget)) {
            return true;
        }

        // 2. Name Color
        if (nameColor.getValue()) {
            var ownColor = mc.player.getDisplayName().getStyle().getColor();
            var targetColor = playerTarget.getDisplayName().getStyle().getColor();
            if (ownColor != null && targetColor != null && ownColor.equals(targetColor)) {
                return true;
            }
        }

        // 3. Prefix Check
        if (prefix.getValue()) {
            String ownStr = mc.player.getDisplayName().getString().replaceAll("\u00a7[0-9a-fk-or]", "").trim();
            String targetStr = playerTarget.getDisplayName().getString().replaceAll("\u00a7[0-9a-fk-or]", "").trim();

            String[] ownSplit = ownStr.split(" ");
            String[] targetSplit = targetStr.split(" ");

            if (ownSplit.length > 1 && targetSplit.length > 1 && ownSplit[0].equals(targetSplit[0])) {
                return true;
            }
        }

        // 4. Armor Color Check (Helmet)
        if (armorColor.getValue()) {
            ItemStack ownHead = mc.player.getItemBySlot(EquipmentSlot.HEAD);
            ItemStack targetHead = playerTarget.getItemBySlot(EquipmentSlot.HEAD);

            if (isLeatherHelmet(ownHead) && isLeatherHelmet(targetHead)) {
                return true;
            }
        }

        return false;
    }

    private boolean isLeatherHelmet(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem().getDescriptionId().contains("leather_helmet");
    }
}
