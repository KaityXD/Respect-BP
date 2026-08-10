package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.AttackEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShieldItem;

public class MaceSwap extends Module {

    private final BooleanSetting requireSword = new BooleanSetting("Require Sword/Axe", true);
    private final NumberSetting restoreDelay = new NumberSetting("Restore Delay", 0.0, 10.0, 0.0, 1.0);
    private final BooleanSetting prioritizeShield = new BooleanSetting("Prioritize Shield Disable", true);
    private final NumberSetting densityThreshold = new NumberSetting("Density Threshold", 0.0, 10.0, 1.5, 0.1);

    private boolean isSwapping = false;
    private int swapBackSlot = -1;
    private int restoreTimer = -1;

    public MaceSwap() {
        super("MaceSwap", "Swaps to Mace or Axe when attacking to apply Breach/Density or disable shields", Category.COMBAT);
        addSettings(requireSword, restoreDelay, prioritizeShield, densityThreshold);
    }

    @Override
    protected void onEnable() {
        isSwapping = false;
        swapBackSlot = -1;
        restoreTimer = -1;
    }

    @Override
    protected void onDisable() {
        if (swapBackSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(swapBackSlot);
        }
        swapBackSlot = -1;
        restoreTimer = -1;
    }

    @EventHandler
    public void onAttack(AttackEvent event) {
        if (!isEnabled() || mc.player == null || isSwapping) return;

        LivingEntity target = event.getTarget();
        int targetSlot = -1;

        if (prioritizeShield.getValue() && target != null && isTargetShielding(target)) {
            targetSlot = findAxeSlot();
        }

        if (targetSlot == -1) {
            boolean useDensity = mc.player.fallDistance >= densityThreshold.getValue();
            int primarySlot = useDensity ? findEnchantedMaceSlot("density") : findEnchantedMaceSlot("breach");
            int secondarySlot = useDensity ? findEnchantedMaceSlot("breach") : findEnchantedMaceSlot("density");
            targetSlot = primarySlot != -1 ? primarySlot : (secondarySlot != -1 ? secondarySlot : findMaceSlot());
        }

        int currentSlot = PacketUtils.getSelectedSlot();

        if (targetSlot != -1 && targetSlot != currentSlot) {
            if (requireSword.getValue()) {
                ItemStack heldStack = mc.player.getMainHandItem();
                boolean isWeapon = heldStack.is(ItemTags.SWORDS) || heldStack.is(ItemTags.AXES);
                if (!isWeapon) {
                    return;
                }
            }

            event.cancel();
            isSwapping = true;

            PacketUtils.setSelectedSlot(targetSlot);

            if (mc.gameMode != null && target != null) {
                mc.gameMode.attack(mc.player, target);
            }
            mc.player.swing(InteractionHand.MAIN_HAND);

            swapBackSlot = currentSlot;
            restoreTimer = restoreDelay.getValue().intValue();

            isSwapping = false;
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre() || mc.player == null) return;

        if (swapBackSlot != -1) {
            if (restoreTimer > 0) {
                restoreTimer--;
            } else {
                PacketUtils.setSelectedSlot(swapBackSlot);
                swapBackSlot = -1;
                restoreTimer = -1;
            }
        }
    }

    private boolean isTargetShielding(LivingEntity target) {
        if (target.isBlocking()) return true;
        boolean hasShield = target.getMainHandItem().getItem() instanceof ShieldItem ||
                target.getOffhandItem().getItem() instanceof ShieldItem;
        return hasShield && target.isUsingItem() && target.getUseItem().getItem() instanceof ShieldItem;
    }

    private int findMaceSlot() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.getItem() == Items.MACE) {
                return i;
            }
        }
        return -1;
    }

    private int findEnchantedMaceSlot(String enchantKey) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.getItem() == Items.MACE) {
                var enchants = stack.getEnchantments();
                if (enchants != null) {
                    String str = enchants.toString().toLowerCase();
                    if (str.contains(enchantKey.toLowerCase())) {
                        return i;
                    }
                    for (var entry : enchants.entrySet()) {
                        String keyName = entry.getKey().getRegisteredName().toLowerCase();
                        if (keyName.contains(enchantKey.toLowerCase())) {
                            return i;
                        }
                    }
                }
            }
        }
        return -1;
    }

    private int findAxeSlot() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.is(ItemTags.AXES)) {
                return i;
            }
        }
        return -1;
    }
}
