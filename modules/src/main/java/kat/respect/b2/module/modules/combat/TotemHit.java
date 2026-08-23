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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * TotemHit — attacks with the totem in hand but lands the hit with the best
 * sword in the hotbar, swapping to it on the same tick the attack goes out
 * (MaceSwap-style silent swap) and restoring the totem slot right after.
 */
public class TotemHit extends Module {

    private final BooleanSetting requireTotem = new BooleanSetting("Require Totem", "Only swap when a totem is in the main hand", true);
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", "Restore the previous slot after the hit", true);
    private final NumberSetting restoreDelay = new NumberSetting("Restore Delay", "Ticks before swapping back", 2.0, 0.0, 10.0, 1.0);

    private boolean isSwapping = false;
    private int swapBackSlot = -1;
    private int restoreTimer = -1;

    public TotemHit() {
        super("TotemHit", "Holding a totem, hits go out with the best sword in the hotbar (same-tick swap, MaceSwap-style)", Category.COMBAT);
        restoreDelay.setVisibility(swapBack::getValue);
        addSettings(requireTotem, swapBack, restoreDelay);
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
        if (AutoMace.isAutoAttacking()) return;

        if (requireTotem.getValue() && !mc.player.getMainHandItem().is(Items.TOTEM_OF_UNDYING)) return;

        LivingEntity target = event.getTarget();
        int swordSlot = findBestSwordSlot();
        int currentSlot = PacketUtils.getSelectedSlot();
        if (swordSlot == -1 || swordSlot == currentSlot) return;

        event.cancel();
        isSwapping = true;

        PacketUtils.setSelectedSlot(swordSlot);

        if (mc.gameMode != null && target != null) {
            mc.gameMode.attack(mc.player, target);
        }
        mc.player.swing(InteractionHand.MAIN_HAND);

        swapBackSlot = currentSlot;
        // +1: never restore on the attack tick itself — the restore always lands
        // a full tick after the hit, so the attack packet goes out before the
        // carried-item packet for the old slot.
        restoreTimer = restoreDelay.getValue().intValue() + 1;

        isSwapping = false;
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre() || mc.player == null || swapBackSlot == -1) return;
        if (!swapBack.getValue()) {
            swapBackSlot = -1;
            restoreTimer = -1;
            return;
        }
        if (restoreTimer > 0) {
            restoreTimer--;
        } else {
            PacketUtils.setSelectedSlot(swapBackSlot);
            swapBackSlot = -1;
            restoreTimer = -1;
        }
    }

    /** Best sword in the hotbar: sharpness-enchanted first, plain sword as fallback. */
    private int findBestSwordSlot() {
        int plain = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.isEmpty() || !stack.is(ItemTags.SWORDS)) continue;
            if (plain == -1) plain = i;
            var enchants = stack.getEnchantments();
            if (enchants != null) {
                String str = enchants.toString().toLowerCase();
                if (str.contains("sharpness")) return i;
                for (var entry : enchants.entrySet()) {
                    String keyName = entry.getKey().getRegisteredName().toLowerCase();
                    if (keyName.contains("sharpness")) return i;
                }
            }
        }
        return plain;
    }
}