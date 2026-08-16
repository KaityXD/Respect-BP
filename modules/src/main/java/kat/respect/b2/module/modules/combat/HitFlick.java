package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.EventPriority;
import kat.respect.b2.event.events.ClickAttackEvent;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.movement.MovementFix;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.RotationUtils;
import kat.respect.b2.util.ServerRotationHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.EntityHitResult;

import static net.minecraft.world.item.enchantment.Enchantments.KNOCKBACK;

/**
 * 1:1 port of echo's KnockbackDisplaceModule. Delays knockback hits by one tick:
 * on the attack click, cancel the hit, instantly flick the server rotation
 * (Back = +180, Left/Right = +/- Yaw Offset), send one movement tick with the
 * spoofed rotation, then replay the attack — the server resolves knockback
 * direction against the spoofed yaw. Rotation side is the skidded echo system
 * (RotationUtils.forceSilentRotations + ServerRotationHandler), which feeds
 * LocalPlayer.sendPosition through LocalPlayerMixin.
 */
public class HitFlick extends Module {

    public enum Mode { SILENT, CAMERA }

    private static final int ATTACK_TIMEOUT_TICKS = 10;

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "SILENT = packet rotations only. CAMERA = visible flick that eases back", Mode.SILENT);
    private final BooleanSetting supportKnockbackEnchant = new BooleanSetting("Knockback Enchant", "Consider the Knockback enchant as extra knockback for the redirect", true);
    private final ModeSetting direction = new ModeSetting("Direction", "Back", "Back", "Left", "Right", "Random", "Custom");
    private final NumberSetting yawOffset = new NumberSetting("Yaw Offset", "How far sideways to flick when Direction is Left, Right, or Custom", 90.0, 0.0, 180.0, 5.0);
    private final NumberSetting chance = new NumberSetting("Chance", "Chance to flick on each hit", 100.0, 0.0, 100.0, 1.0);
    private final RangeSetting delay = new RangeSetting("Delay", 0.0, 8.0, 0.0, 2.0, 1.0);
    private final NumberSetting noise = new NumberSetting("Noise", "Random degrees added to the flick — humans don't flick perfectly", 5.0, 0.0, 30.0, 1.0);
    private final NumberSetting restoreTicks = new NumberSetting("Restore Ticks", "Ticks to ease the camera back after the flick (CAMERA mode)", 4.0, 1.0, 10.0, 1.0);

    private static final Minecraft mc = Minecraft.getInstance();

    private boolean hadSilentRotation;
    private boolean waitingForSpoofedMovement;
    private boolean readyToReplayAttack;
    private boolean releasingSpoofRotation;
    private boolean replayingAttack;
    private boolean restoringCamera;

    private int pendingTargetId = -1;
    private int timeoutTicks;
    private int replayDelayTicks;
    private int restoreProgress;

    private float queuedYaw;
    private float queuedPitch;
    private float originalYaw;
    private float originalPitch;
    private float previousServerYaw;
    private float previousServerPitch;

    public HitFlick() {
        super("HitFlick", "Delays knockback hits by one tick to redirect knockback (Echo Knockback Displace)", Category.COMBAT);
        yawOffset.setVisibility(() -> direction.isMode("Left") || direction.isMode("Right") || direction.isMode("Custom"));
        restoreTicks.setVisibility(() -> mode.getValue() == Mode.CAMERA);
        addSettings(mode, supportKnockbackEnchant, direction, yawOffset, chance, delay, noise, restoreTicks);
    }

    @Override
    protected void onDisable() {
        resetState();
    }

    /** Echo's EventStartAttack (Minecraft.startAttack): b2's ClickAttackEvent, target from the crosshair hit. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClickAttack(ClickAttackEvent event) {
        if (event.isCancelled()) return;
        Entity target = mc.hitResult instanceof EntityHitResult ehr ? ehr.getEntity() : null;
        if (!shouldStageAttack(target)) return;

        if (Math.random() * 100 > chance.getValue()) return;

        float noiseDeg = noise.getValue().floatValue();
        float yawNoise = noiseDeg > 0f
                ? (float) (java.util.concurrent.ThreadLocalRandom.current().nextGaussian() * noiseDeg)
                : 0f;
        float pitchNoise = noiseDeg > 0f
                ? (float) (java.util.concurrent.ThreadLocalRandom.current().nextGaussian() * noiseDeg * 0.3f)
                : 0f;

        queuedYaw = Mth.wrapDegrees(getQueuedYaw(mc.player.getYRot()) + yawNoise);
        queuedPitch = Mth.clamp(mc.player.getXRot() + pitchNoise, -90f, 90f);
        pendingTargetId = target.getId();
        timeoutTicks = ATTACK_TIMEOUT_TICKS;
        replayDelayTicks = delay.getRandomValueInt();

        if (mode.getValue() == Mode.CAMERA) {
            // Visible flick: move the real camera to the flicked angles. The movement
            // packet this tick carries the flicked rotation natively — no silent
            // rotations, no movement correction needed.
            originalYaw = mc.player.getYRot();
            originalPitch = mc.player.getXRot();
            mc.player.setYRot(queuedYaw);
            mc.player.setXRot(queuedPitch);
            mc.player.yRotO = queuedYaw;
            mc.player.xRotO = queuedPitch;

            waitingForSpoofedMovement = true;
            readyToReplayAttack = false;
            replayingAttack = false;
            event.cancel();
            return;
        }

        hadSilentRotation = ServerRotationHandler.isHasSilentRotation();
        previousServerYaw = ServerRotationHandler.getServerYaw();
        previousServerPitch = ServerRotationHandler.getServerPitch();

        RotationUtils.forceSilentRotations(queuedYaw, queuedPitch);
        // The flick tick sends the spoofed yaw while the player is still moving on the real one —
        // force STRICT correction so the packet's motion is rebuilt from the flicked rotation
        // and the server's simulation reproduces it (no simulation flag). Cleared at Motion POST.
        MovementFix.forceMode(MovementFix.Mode.STRICT);
        waitingForSpoofedMovement = true;
        readyToReplayAttack = false;
        replayingAttack = false;

        event.cancel();
    }

    /** Echo's EventMove.Pre: carry the spoofed rotation through the tick's movement packet. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mode.getValue() == Mode.CAMERA) return; // real camera already carries the flick
        if (!waitingForSpoofedMovement && !releasingSpoofRotation) return;

        event.setYaw(RotationUtils.getSilentYaw());
        event.setPitch(RotationUtils.getSilentPitch());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMotionPost(MotionEvent event) {
        if (event.getState() != MotionEvent.State.POST) return;
        if (waitingForSpoofedMovement) {
            waitingForSpoofedMovement = false;
            readyToReplayAttack = true;
            MovementFix.clearForcedMode();
            return;
        }

        if (!releasingSpoofRotation) return;

        finishRelease();
    }

    /** Echo's EventHandleInput.Early: replay the attack after the randomized delay, with a timeout. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerTick(PlayerTickEvent event) {
        if (restoringCamera) {
            tickCameraRestore();
            return;
        }

        if (!readyToReplayAttack) return;

        if (replayDelayTicks > 0) {
            replayDelayTicks--;
            return;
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

        if (mode.getValue() == Mode.CAMERA) {
            beginCameraRestore();
            return;
        }

        // Echo's EventOnAttackEntity.Post fires synchronously at gameMode.attack
        // TAIL — b2 has no post-attack event, so the restore runs right after the
        // synchronous attack call, which is the same ordering.
        if (hadSilentRotation) {
            restorePreviousSilentRotation();
        } else {
            beginReleaseToPlayerRotation();
        }
    }

    private boolean shouldStageAttack(Entity target) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return false;
        if (waitingForSpoofedMovement) return false;
        if (readyToReplayAttack) return false;
        if (releasingSpoofRotation) return false;
        if (replayingAttack) return false;
        if (restoringCamera) return false;
        if (!(target instanceof LivingEntity livingTarget)) return false;
        if (!isTargetAllowed(livingTarget)) return false;
        if (mc.player.getAttackStrengthScale(0.5f) <= 0.9f) return false;
        if (livingTarget.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE) >= 1.0) return false;
        if (livingTarget.isBlocking()) return false;
        if (!hasExtraKnockback()) return false;
        return canReplayAttack(livingTarget);
    }

    private Entity getPendingTarget() {
        if (mc.level == null) return null;
        return mc.level.getEntity(pendingTargetId);
    }

    private boolean canReplayAttack(Entity target) {
        if (!(target instanceof LivingEntity livingTarget)) return false;
        if (mc.player == null || mc.level == null || mc.gameMode == null) return false;
        if (!isTargetAllowed(livingTarget)) return false;

        ItemStack weapon = mc.player.getItemInHand(InteractionHand.MAIN_HAND);
        if (!weapon.isItemEnabled(mc.level.enabledFeatures())) return false;
        if (mc.player.isHandsBusy()) return false;
        if (mc.player.cannotAttackWithItem(weapon, 0)) return false;
        return mc.player.isWithinAttackRange(weapon, livingTarget.getBoundingBox(), 0.0);
    }

    private boolean hasExtraKnockback() {
        if (mc.player.isSprinting()) return true;

        if (!supportKnockbackEnchant.getValue()) return false;

        ItemStack weapon = mc.player.getItemInHand(InteractionHand.MAIN_HAND);
        var knockbackHolder = mc.level.registryAccess().get(KNOCKBACK);
        if (knockbackHolder.isEmpty()) {
            return false;
        }

        return EnchantmentHelper.getItemEnchantmentLevel(knockbackHolder.get(), weapon) > 0;
    }

    private float getQueuedYaw(float baseYaw) {
        if (direction.isMode("Left")) {
            return Mth.wrapDegrees(baseYaw - yawOffset.getValue().floatValue());
        }
        if (direction.isMode("Right")) {
            return Mth.wrapDegrees(baseYaw + yawOffset.getValue().floatValue());
        }
        if (direction.isMode("Custom")) {
            return Mth.wrapDegrees(baseYaw + yawOffset.getValue().floatValue());
        }
        if (direction.isMode("Random")) {
            float randOffset = java.util.concurrent.ThreadLocalRandom.current().nextBoolean() ? 90f : -90f;
            if (java.util.concurrent.ThreadLocalRandom.current().nextBoolean()) randOffset = 180f;
            return Mth.wrapDegrees(baseYaw + randOffset);
        }
        return Mth.wrapDegrees(baseYaw + 180.0f);
    }

    private void restorePreviousSilentRotation() {
        RotationUtils.forceSilentRotations(previousServerYaw, previousServerPitch);
        clearState();
    }

    private void beginReleaseToPlayerRotation() {
        if (mc.player == null) {
            ServerRotationHandler.reset();
            clearState();
            return;
        }

        RotationUtils.forceSilentRotations(mc.player.getYRot(), mc.player.getXRot());
        releasingSpoofRotation = true;
        waitingForSpoofedMovement = false;
        readyToReplayAttack = false;
        replayingAttack = false;
        pendingTargetId = -1;
        timeoutTicks = 0;
    }

    private void finishRelease() {
        if (mc.player == null) {
            ServerRotationHandler.reset();
            clearState();
            return;
        }

        RotationUtils.stopTracking();
        clearState();
    }

    /** CAMERA mode: start easing the real view back to where it was before the flick. */
    private void beginCameraRestore() {
        if (mc.player == null) {
            clearState();
            return;
        }

        restoringCamera = true;
        restoreProgress = 0;
        waitingForSpoofedMovement = false;
        readyToReplayAttack = false;
        replayingAttack = false;
        pendingTargetId = -1;
        timeoutTicks = 0;
        replayDelayTicks = 0;
    }

    /** One ease-out step per tick; completes the flick once the camera is home. */
    private void tickCameraRestore() {
        if (mc.player == null) {
            clearState();
            return;
        }

        restoreProgress++;
        float total = Math.max(1f, restoreTicks.getValue().floatValue());
        float t = Math.min(1f, restoreProgress / total);
        float eased = 1f - (1f - t) * (1f - t);

        float yaw = queuedYaw + Mth.wrapDegrees(originalYaw - queuedYaw) * eased;
        float pitch = queuedPitch + (originalPitch - queuedPitch) * eased;
        mc.player.setYRot(yaw);
        mc.player.setXRot(pitch);

        if (t >= 1f) {
            mc.player.setYRot(originalYaw);
            mc.player.setXRot(originalPitch);
            clearState();
        }
    }

    private void resetState() {
        if (mc.player != null) {
            if (mode.getValue() == Mode.CAMERA) {
                // Don't leave the camera mid-flick on an abort or disable.
                if (restoringCamera || waitingForSpoofedMovement || readyToReplayAttack || replayingAttack) {
                    mc.player.setYRot(originalYaw);
                    mc.player.setXRot(originalPitch);
                }
            } else if (hadSilentRotation) {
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
        MovementFix.clearForcedMode();
        hadSilentRotation = false;
        waitingForSpoofedMovement = false;
        readyToReplayAttack = false;
        releasingSpoofRotation = false;
        replayingAttack = false;
        restoringCamera = false;
        restoreProgress = 0;
        pendingTargetId = -1;
        timeoutTicks = 0;
        replayDelayTicks = 0;
    }

    private boolean isTargetAllowed(LivingEntity target) {
        if (target == mc.player || !target.isAlive()) return false;
        if (target instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) return false;
            if (kat.respect.b2.friend.FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            kat.respect.b2.module.modules.misc.Teams teams = (kat.respect.b2.module.modules.misc.Teams) ModuleManager.INSTANCE.getModule(kat.respect.b2.module.modules.misc.Teams.class);
            if (teams != null && teams.isTeammate(p)) return false;
        }
        return true;
    }
}
