package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.core.Holder;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import org.lwjgl.glfw.GLFW;

import java.util.Optional;

public final class LungeAssist extends Module {

    private final KeySetting triggerKey = new KeySetting("Trigger Key", GLFW.GLFW_KEY_UNKNOWN);
    private final BooleanSetting switchBack = new BooleanSetting("Switch Back", true);

    private boolean keyWasDown = false;
    private int originalSlot = -1;
    private int switchBackTick = 0;

    public LungeAssist() {
        super("LungeAssist", "Executes instant spear lunge strikes with tick-bounded slot swapping and automated hotbar restoration engineered to bypass server-side interaction timing checks", Category.COMBAT);
        addSettings(triggerKey, switchBack);
    }

    @Override
    protected void onDisable() {
        if (originalSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(originalSlot);
        }
        originalSlot = -1;
        switchBackTick = 0;
        keyWasDown = false;
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null || mc.level == null || mc.gameMode == null || mc.screen != null) return;

        // Switch back one tick after the trigger so the attack packet goes out with
        // the spear in hand before the carried-item packet for the old slot.
        if (switchBackTick > 0) {
            switchBackTick--;
            if (switchBackTick == 0 && switchBack.getValue() && originalSlot != -1) {
                PacketUtils.setSelectedSlot(originalSlot);
                originalSlot = -1;
            }
        }

        boolean keyDown = KeyUtils.isKeyPressed(triggerKey.getValue());
        if (keyDown && !keyWasDown) {
            int spearSlot = findSpearSlotWithLunge();
            if (spearSlot != -1) {
                if (PacketUtils.getSelectedSlot() != spearSlot) {
                    originalSlot = PacketUtils.getSelectedSlot();
                    PacketUtils.setSelectedSlot(spearSlot);
                    switchBackTick = 1;
                }
                // Attack in the same tick: the carried-item packet landed before the
                // attack packet, so the server sees the spear in hand for the lunge.
                ((IMinecraftAccessor) mc).invokeStartAttack();
            }
        }
        keyWasDown = keyDown;
    }

    private int findSpearSlotWithLunge() {
        Optional<Holder.Reference<Enchantment>> lunge = mc.level.registryAccess().get(Enchantments.LUNGE);
        if (lunge.isEmpty()) return -1;
        Inventory inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.is(ItemTags.SPEARS)) continue;
            if (EnchantmentHelper.getItemEnchantmentLevel(lunge.get(), stack) > 0) return i;
        }
        return -1;
    }
}
