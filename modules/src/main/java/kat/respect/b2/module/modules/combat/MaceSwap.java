package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.AttackEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.phys.AABB;

public class MaceSwap extends Module {

    private final BooleanSetting requireSword = new BooleanSetting("Require Sword/Axe", true);
    private final NumberSetting restoreDelay = new NumberSetting("Restore Delay", 0.0, 10.0, 0.0, 1.0);
    private final BooleanSetting prioritizeShield = new BooleanSetting("Prioritize Shield Disable", true);
    private final BooleanSetting breachOnGround = new BooleanSetting("Breach on Ground", "Prefer Breach mace when on ground; skip the swap entirely if no Breach mace is in the hotbar", false);
    private final NumberSetting densityThreshold = new NumberSetting("Density Threshold", 0.0, 10.0, 1.5, 0.1);
    private final BooleanSetting stunSlam = new BooleanSetting("Stun Slam", "Axe shield-break (ShieldStun's logic) then a mace slam", false);
    private final RangeSetting stunSlamDelay = new RangeSetting("Stun Slam Delay", 1.0, 10.0, 2.0, 2.0, 1.0);

    private boolean isSwapping = false;
    private int swapBackSlot = -1;
    private int restoreTimer = -1;

    // Stun slam state — the axe break is driven by ShieldStun, this only adds the mace hit
    private boolean slamInProgress = false;
    private LivingEntity slamTarget = null;
    private int slamOriginalSlot = -1;
    private int slamTicksRemaining = 0;
    private int slamRestoreSlot = -1;    // deferred slot restore (never change slots twice in a tick)

    public MaceSwap() {
        super("MaceSwap", "Applies Breach, Density, or shield breaks by executing tick-deferred weapon swaps that adhere to strict anti-cheat packet rate limits and slot-transaction discipline", Category.COMBAT);
        stunSlamDelay.setVisibility(() -> stunSlam.getValue());
        addSettings(requireSword, restoreDelay, prioritizeShield, breachOnGround, densityThreshold, stunSlam, stunSlamDelay);
    }

    @Override
    protected void onEnable() {
        isSwapping = false;
        swapBackSlot = -1;
        restoreTimer = -1;
        slamInProgress = false;
        slamTarget = null;
        slamOriginalSlot = -1;
        slamTicksRemaining = 0;
        slamRestoreSlot = -1;
    }

    @Override
    protected void onDisable() {
        if (slamRestoreSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(slamRestoreSlot);
        } else if (slamInProgress && slamOriginalSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(slamOriginalSlot);
        }
        slamInProgress = false;
        slamTarget = null;
        slamOriginalSlot = -1;
        slamTicksRemaining = 0;
        slamRestoreSlot = -1;
        if (swapBackSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(swapBackSlot);
        }
        swapBackSlot = -1;
        restoreTimer = -1;
    }

    @EventHandler
    public void onAttack(AttackEvent event) {
        if (!isEnabled() || mc.player == null || isSwapping || slamInProgress || slamRestoreSlot != -1) return;
        if (AutoMace.isAutoAttacking()) return;

        AutoMace autoMace = ModuleManager.INSTANCE.getModule(AutoMace.class);
        if (autoMace != null && autoMace.isEnabled() && autoMace.isFallSlamActive()
                && autoMace.getShieldMode() != AutoMace.ShieldMode.NONE) {
            return;
        }

        LivingEntity target = event.getTarget();
        int targetSlot = -1;

        if (stunSlam.getValue() && target != null && isTargetShielding(target)) {
            if (tryStunSlam(event, target)) {
                return;
            }
        }

        if (prioritizeShield.getValue() && target != null && isTargetShielding(target)) {
            targetSlot = findAxeSlot();
        }

        if (targetSlot == -1) {
            boolean useDensity = mc.player.fallDistance >= densityThreshold.getValue();
            if (!useDensity && breachOnGround.getValue()) {
                // Ground hit: only Breach counts. If there's no Breach mace in the
                // hotbar, skip the swap entirely and let the vanilla attack through.
                targetSlot = findEnchantedMaceSlot("breach");
            } else {
                int primarySlot = useDensity ? findEnchantedMaceSlot("density") : findEnchantedMaceSlot("breach");
                int secondarySlot = useDensity ? findEnchantedMaceSlot("breach") : findEnchantedMaceSlot("density");
                targetSlot = primarySlot != -1 ? primarySlot : (secondarySlot != -1 ? secondarySlot : findMaceSlot());
            }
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
            // +1: never restore on the attack tick itself — the restore always lands
            // a full tick after the hit (LungeAssist-style), so the attack packet goes
            // out before the carried-item packet for the old slot.
            restoreTimer = restoreDelay.getValue().intValue() + 1;

            isSwapping = false;
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre() || mc.player == null) return;

        // Deferred slot restore from the slam — never change slots twice in one tick
        if (slamRestoreSlot != -1) {
            if (mc.screen == null) {
                PacketUtils.setSelectedSlot(slamRestoreSlot);
                slamRestoreSlot = -1;
            }
            return;
        }

        if (slamInProgress) {
            if (mc.screen != null) return;

            if (slamTarget == null || !slamTarget.isAlive()) {
                finishSlam();
                return;
            }

            if (slamTicksRemaining > 0) {
                slamTicksRemaining--;
                if (slamTicksRemaining > 0) {
                    return; // hold tick — no packets at all
                }
            }

            // Slam tick: swap to the mace and hit (one slot change + one attack, like a silent swap)
            int maceSlot = findBestMaceSlot();
            if (maceSlot != -1 && isTargetInReach(slamTarget) && mc.gameMode != null) {
                PacketUtils.setSelectedSlot(maceSlot);
                mc.gameMode.attack(mc.player, slamTarget);
                mc.player.swing(InteractionHand.MAIN_HAND);
            }
            finishSlam();
            return;
        }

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

    /**
     * Stun slam: ShieldStun does the axe shield-break synchronously on this tick
     * (swap to axe + hit, no follow-up), then the mace hit lands Stun Slam Delay
     * ticks later, counted from this attack tick — delay 2 = axe tick, then the
     * mace hit the very next tick; delay 3 = one hold tick in between. The delay
     * is randomized within the set range on each slam. The countdown can never
     * finish on the trigger tick, and each tick carries at most one slot change
     * and one attack, so the sequence stays packet-clean.
     */
    private boolean tryStunSlam(AttackEvent event, LivingEntity target) {
        // The driven break is fully synchronous, so it works even when ShieldStun
        // itself is disabled — its tick loop is only needed for its own sequences.
        ShieldStun shieldStun = ModuleManager.INSTANCE.getModule(ShieldStun.class);
        if (shieldStun == null) return false;

        // Slam state goes up before the break so the break's own attack can't re-enter us
        slamInProgress = true;
        slamTarget = target;
        slamOriginalSlot = PacketUtils.getSelectedSlot();
        slamTicksRemaining = Math.max(2, stunSlamDelay.getRandomValueInt());

        if (!shieldStun.startShieldBreak(event, target, false)) {
            slamInProgress = false;
            slamTarget = null;
            slamOriginalSlot = -1;
            slamTicksRemaining = 0;
            return false;
        }
        return true;
    }

    private void finishSlam() {
        slamRestoreSlot = slamOriginalSlot;
        slamInProgress = false;
        slamTarget = null;
        slamOriginalSlot = -1;
        slamTicksRemaining = 0;
    }

    public boolean isStunSlamEnabled() {
        return stunSlam.getValue();
    }

    public boolean isStunSlamInProgress() {
        return slamInProgress || slamRestoreSlot != -1;
    }

    private boolean isTargetInReach(LivingEntity target) {
        if (target == null || mc.player == null) return false;
        return mc.player.getBoundingBox().inflate(3.0).intersects(target.getBoundingBox());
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

    private int findBestMaceSlot() {
        boolean useDensity = mc.player.fallDistance >= densityThreshold.getValue();
        int primarySlot = useDensity ? findEnchantedMaceSlot("density") : findEnchantedMaceSlot("breach");
        int secondarySlot = useDensity ? findEnchantedMaceSlot("breach") : findEnchantedMaceSlot("density");
        return primarySlot != -1 ? primarySlot : (secondarySlot != -1 ? secondarySlot : findMaceSlot());
    }
}
