package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.EventPriority;
import kat.respect.b2.event.events.ClickAttackEvent;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.RotationUtils;
import kat.respect.b2.util.ServerRotationHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.EntityHitResult;

import java.util.Optional;

import static net.minecraft.world.item.enchantment.Enchantments.KNOCKBACK;

/**
 * HitFlick — 1:1 port of echo's KnockbackDisplaceModule.
 * Delays knockback hits by one tick to redirect knockback: the click is
 * cancelled, the server rotation is instantly spoofed to the configured
 * offset, the next move packet carries the spoof, and the attack is replayed
 * on the following tick while the server still thinks we are rotated away.
 */
public class HitFlick extends Module {

    public enum Direction { BACK, LEFT, RIGHT }

    private final BooleanSetting supportKnockbackEnchant = new BooleanSetting("Knockback Enchant", "Only displace when sprinting or holding a Knockback-enchanted weapon", true);
    private final EnumSetting<Direction> direction = new EnumSetting<>("Direction", "Which way to displace the rotation", Direction.BACK);
    private final NumberSetting yawOffset = new NumberSetting("Yaw Offset", "Offset applied when displacing Left/Right", 90.0, 0.0, 180.0, 5.0);

    private static final Minecraft mc = Minecraft.getInstance();

    private static final int ATTACK_TIMEOUT_TICKS = 1;

    private boolean hadSilentRotation;
    private boolean waitingForSpoofedMovement;
    private boolean readyToReplayAttack;
    private boolean replayingAttack;

    private int pendingTargetId = -1;
    private int timeoutTicks;

    private float queuedYaw;
    private float queuedPitch;
    private float previousServerYaw;
    private float previousServerPitch;

    public HitFlick() {
        super("HitFlick", "Buffers and redirects attack packets by 1 tick using rotation-spoof flicking to manipulate opponent knockback vectors while preventing rotation snap flags", Category.COMBAT);
        yawOffset.setVisibility(() -> direction.getValue() != Direction.BACK);
        addSettings(supportKnockbackEnchant, direction, yawOffset);
    }

    @Override
    protected void onDisable() {
        resetState();
        super.onDisable();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClickAttack(ClickAttackEvent event) {
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (event.isCancelled()) return;
        if (waitingForSpoofedMovement || readyToReplayAttack || replayingAttack) return;

        if (!(mc.hitResult instanceof EntityHitResult hit)) return;
        if (!(hit.getEntity() instanceof LivingEntity target)) return;
        if (!isTargetAllowed(target)) return;
        if (mc.player.getAttackStrengthScale(0.5f) <= 0.9f) return;
        if (target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) >= 1.0) return;
        if (target.isBlocking()) return;
        if (!hasExtraKnockback()) return;
        if (!canReplayAttack(target)) return;

        queuedYaw = getQueuedYaw(mc.player.getYRot());
        queuedPitch = mc.player.getXRot();
        pendingTargetId = target.getId();
        timeoutTicks = ATTACK_TIMEOUT_TICKS;
        hadSilentRotation = ServerRotationHandler.isHasSilentRotation();
        previousServerYaw = ServerRotationHandler.getServerYaw();
        previousServerPitch = ServerRotationHandler.getServerPitch();

        RotationUtils.forceSilentRotations(queuedYaw, queuedPitch);
        waitingForSpoofedMovement = true;
        readyToReplayAttack = false;
        replayingAttack = false;

        event.cancel();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerTick(PlayerTickEvent event) {
        if (mc.player == null || mc.level == null) {
            resetState();
            return;
        }

        if (!waitingForSpoofedMovement && !readyToReplayAttack) {
            return;
        }

        // The click tick's move packet already carried the spoofed rotation,
        // so the server has it locked in — replay the attack now.
        waitingForSpoofedMovement = false;
        if (!readyToReplayAttack) {
            readyToReplayAttack = true;
        }

        timeoutTicks--;
        if (timeoutTicks < 0) {
            resetState();
            return;
        }

        Entity target = getPendingTarget();
        if (!canReplayAttack(target)) {
            resetState();
            return;
        }

        readyToReplayAttack = false;
        replayingAttack = true;
        mc.gameMode.attack(mc.player, target);
        if (!mc.player.isSpectator()) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        }

        releaseAfterAttack();
    }

    private void releaseAfterAttack() {
        if (hadSilentRotation) {
            RotationUtils.forceSilentRotations(previousServerYaw, previousServerPitch);
            clearState();
            return;
        }

        RotationUtils.stopTracking();
        clearState();
    }

    private boolean canReplayAttack(Entity target) {
        if (!(target instanceof LivingEntity livingTarget)) return false;
        if (mc.player == null) return false;
        if (mc.gameMode == null) return false;
        if (!isTargetAllowed(livingTarget)) return false;

        ItemStack weapon = mc.player.getItemInHand(InteractionHand.MAIN_HAND);
        if (!weapon.isItemEnabled(mc.level.enabledFeatures())) return false;
        if (mc.player.isHandsBusy()) return false;
        if (mc.player.cannotAttackWithItem(weapon, 0)) return false;

        double range = mc.player.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE);
        return mc.player.distanceToSqr(livingTarget) <= range * range;
    }

    private boolean hasExtraKnockback() {
        if (mc.player.isSprinting()) return true;

        if (!supportKnockbackEnchant.getValue()) return false;

        ItemStack weapon = mc.player.getItemInHand(InteractionHand.MAIN_HAND);
        Optional<Holder.Reference<Enchantment>> knockbackHolder = mc.level.registryAccess().get(KNOCKBACK);
        return knockbackHolder.isPresent()
                && EnchantmentHelper.getItemEnchantmentLevel(knockbackHolder.get(), weapon) > 0;
    }

    private float getQueuedYaw(float baseYaw) {
        if (direction.getValue() == Direction.LEFT) {
            return Mth.wrapDegrees(baseYaw - yawOffset.getValue().floatValue());
        }

        if (direction.getValue() == Direction.RIGHT) {
            return Mth.wrapDegrees(baseYaw + yawOffset.getValue().floatValue());
        }

        return Mth.wrapDegrees(baseYaw + 180.0f);
    }

    private Entity getPendingTarget() {
        if (mc.level == null) return null;
        return mc.level.getEntity(pendingTargetId);
    }

    private boolean isTargetAllowed(LivingEntity target) {
        if (target == null || !target.isAlive() || target.getHealth() <= 0) return false;
        if (target == mc.player || target == mc.getCameraEntity()) return false;
        if (AntiBot.isBot(target)) return false;

        if (target instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) return false;
            if (FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            Teams teams = (Teams) ModuleManager.INSTANCE.getModule(Teams.class);
            if (teams != null && teams.isTeammate(p)) return false;
        }
        return true;
    }

    private void resetState() {
        if (mc.player != null) {
            if (hadSilentRotation) {
                RotationUtils.forceSilentRotations(previousServerYaw, previousServerPitch);
            } else {
                RotationUtils.stopTracking();
            }
        } else {
            ServerRotationHandler.reset();
        }

        clearState();
    }

    private void clearState() {
        hadSilentRotation = false;
        waitingForSpoofedMovement = false;
        readyToReplayAttack = false;
        replayingAttack = false;
        pendingTargetId = -1;
        timeoutTicks = 0;
    }
}