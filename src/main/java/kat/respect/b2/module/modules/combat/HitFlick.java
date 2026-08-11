package kat.respect.b2.module.modules.combat;

import com.mojang.blaze3d.platform.InputConstants;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.EventPriority;
import kat.respect.b2.event.events.AttackEvent;
import kat.respect.b2.event.events.ClickAttackEvent;
import kat.respect.b2.event.events.KeyEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RaytraceUtil;
import kat.respect.b2.util.Rotation;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.RotationUtil;
import kat.respect.b2.util.TimerUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedList;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 1:1 port of Vape's HitFlick. When the player clicks, flick the crosshair away by
 * Angle degrees (FLICKING_AWAY), then snap back and fire the attack (ATTACKING).
 * Ports: Angle, Chance, Flick Delay, Randomize Offset (+ Range), Strafe Invert,
 * Select Hits, Blink, Limit to Items. Ported onto the b2 equivalents of the Vape
 * infra: KeyEvent input interception -> ClickAttackEvent cancellation, synthetic
 * attack -> direct gameMode.attack, RotationManager controller -> RotationHandler
 * silent rotations, blink dispatch guard -> PacketUtils.send during a flushing flag
 * (26.x attack packets carry no action field, so the blink queue is flushed right
 * after our own attack instead of sniffing attack packets).
 */
public class HitFlick extends Module {

    private final NumberSetting angle = new NumberSetting("Angle", "Flick angle in degrees. 0 = none, 90 = right, 180 = pull toward, 270 = left", 90.0, 0.0, 360.0, 1.0);
    private final NumberSetting chance = new NumberSetting("Chance", "Chance of flicking when hitting a target", 100.0, 0.0, 100.0, 1.0);
    private final NumberSetting flickDelay = new NumberSetting("Flick Delay", "Delay before the flick is allowed to trigger", 250.0, 0.0, 2000.0, 25.0);
    private final BooleanSetting randomizeOffset = new BooleanSetting("Randomize Offset", "Adds a random offset to the flick angle", false);
    private final NumberSetting randomizeOffsetRange = new NumberSetting("Randomize Offset Range", "How much the random offset can vary in either direction", 0.0, 0.0, 180.0, 1.0);
    private final BooleanSetting strafeInvert = new BooleanSetting("Strafe Invert", "Inverts the flick direction while strafing", false);
    private final BooleanSetting selectHits = new BooleanSetting("Select Hits", "Only flick when the target is vulnerable", true);
    private final BooleanSetting blink = new BooleanSetting("Blink", "Hides your packets while flicking", false);
    private final BooleanSetting limitToItems = new BooleanSetting("Limit to Items", "Only flick while holding a sword or axe", false);
    private final BooleanSetting targetsMobs = new BooleanSetting("Mobs", "Also flick on mobs", false);

    private enum FlickState { IDLE, FLICKING_AWAY, ATTACKING }

    private static final Minecraft mc = Minecraft.getInstance();

    private final TimerUtil flickDelayTimer = new TimerUtil();
    private FlickState state = FlickState.IDLE;
    private int stateTicks = 0;
    private LivingEntity currentTarget;
    private boolean attackQueued = false;
    private boolean attacked = false;
    private float flickAngle = 0.0F;
    private boolean cancelSprint = false;
    private boolean sprintCancelPending = false;
    private boolean cancelNextClick = false;
    private boolean sendingOwnAttack = false;
    private boolean forwardKeyForced = false;
    private boolean blinking = false;
    private boolean flushing = false;
    private int blinkTicks = 0;
    private final LinkedList<Packet<?>> heldPackets = new LinkedList<>();

    public HitFlick() {
        super("HitFlick", "Flicks your crosshair away and back when hitting to avoid clean hits (Vape)", Category.COMBAT);
        randomizeOffsetRange.setVisibility(() -> randomizeOffset.getValue());
        // First flick isn't delayed
        flickDelayTimer.lastMs = System.currentTimeMillis() - 10000L;
        addSettings(angle, chance, flickDelay, randomizeOffset, randomizeOffsetRange, strafeInvert, selectHits, blink, limitToItems, targetsMobs);
    }

    @Override
    protected void onDisable() {
        resetFlickState();
    }

    // ==================== Input ====================

    /**
     * Vape's handleAttackInput, ported to the b2 input flow: the KeyEvent isn't
     * cancellable, so a successful flick (or an active one) sets cancelNextClick,
     * which ClickAttackEvent consumes to swallow the vanilla startAttack.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onKey(KeyEvent event) {
        if (mc.player == null || mc.options == null) return;
        InputConstants.Key attackKey = KeyUtils.keyOf(mc.options.keyAttack);
        if (attackKey == null || attackKey.getValue() != event.getKey()) return;
        // Vape: handle regardless of press/release in singleplayer, press only when connected
        boolean shouldHandle = mc.getConnection() == null || event.isPress();
        if (shouldHandle) {
            handleAttackInput();
        }
    }

    private void handleAttackInput() {
        if (state != FlickState.IDLE) {
            cancelNextClick = true;
            return;
        }
        if (!canStartFlick()) return;
        LivingEntity target = getCrosshairTarget();
        if (target == null) return;
        if (startFlick(target)) {
            cancelNextClick = true;
        }
    }

    @EventHandler
    public void onClickAttack(ClickAttackEvent event) {
        if (cancelNextClick) {
            cancelNextClick = false;
            event.cancel();
        }
    }

    /** Vape's onSyntheticAttackRequest: suppress other modules' direct attacks while flicking. */
    @EventHandler
    public void onAttack(AttackEvent event) {
        if (sendingOwnAttack) return;
        if (state != FlickState.IDLE) {
            event.cancel();
        }
    }

    // ==================== State machine ====================

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTick(TickEvent event) {
        if (!event.isPre() || mc.player == null) return;
        if (mc.screen != null) {
            resetFlickState();
            return;
        }
        if (state == FlickState.IDLE) return;
        if (!hasValidTarget()) {
            resetFlickState();
            return;
        }
        if (blinking && ++blinkTicks >= 7) {
            flushHeldPackets();
        }
        stateTicks++;
        switch (state) {
            case FLICKING_AWAY:
                if (stateTicks < 5 && !hasReachedFlickRotation()) break;
                state = FlickState.ATTACKING;
                stateTicks = 0;
                break;
            case ATTACKING:
                if (!attacked) {
                    sendQueuedAttack();
                }
                if (stateTicks < 2) break;
                resetFlickState();
                break;
        }
        updateMovementKeys();
        updateRotationController();
    }

    private boolean startFlick(LivingEntity target) {
        if (state != FlickState.IDLE) return false;
        if (selectHits.getValue() && !isTargetVulnerable(target)) return false;
        if (!passesChanceRoll()) return false;
        currentTarget = target;
        attackQueued = true;
        attacked = false;
        flickAngle = resolveStrafeAdjustedAngle();
        state = FlickState.FLICKING_AWAY;
        stateTicks = 0;
        cancelSprint = true;
        flickDelayTimer.reset();
        startBlink();
        updateMovementKeys();
        return true;
    }

    private boolean canStartFlick() {
        if (mc.player == null || mc.level == null || mc.screen != null) return false;
        if (!hasConfiguredAngle()) return false;
        if (limitToItems.getValue() && !holdingWeapon()) return false;
        return flickDelayTimer.delay(flickDelay.getValue().floatValue());
    }

    private boolean hasConfiguredAngle() {
        return Math.abs(wrap180(angle.getValue().floatValue())) > 0.001F
                || (randomizeOffset.getValue() && randomizeOffsetRange.getValue() > 0.0);
    }

    private boolean hasValidTarget() {
        return currentTarget != null && isValidTarget(currentTarget);
    }

    private boolean isValidTarget(LivingEntity entity) {
        if (entity == mc.player || !entity.isAlive()) return false;
        if (!(entity instanceof Player) && !targetsMobs.getValue()) return false;
        if (entity instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) return false;
            if (kat.respect.b2.friend.FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            kat.respect.b2.module.modules.misc.Teams teams = (kat.respect.b2.module.modules.misc.Teams) kat.respect.b2.module.ModuleManager.INSTANCE.getModule(kat.respect.b2.module.modules.misc.Teams.class);
            if (teams != null && teams.isTeammate(p)) return false;
        }
        return mc.player.distanceTo(entity) <= 5.0F;
    }

    private LivingEntity getCrosshairTarget() {
        float yaw = RotationHandler.isSilentActive() ? RotationHandler.getSilentYaw() : mc.player.getYRot();
        float pitch = RotationHandler.isSilentActive() ? RotationHandler.getSilentPitch() : mc.player.getXRot();
        EntityHitResult result = RaytraceUtil.raycastEntity(new Rotation(yaw, pitch), 6.0);
        if (result != null && result.getEntity() instanceof LivingEntity living) {
            return living;
        }
        return null;
    }

    /**
     * Vape's 1.8-origin vulnerability check (expectedHurtTimeTicks + 1 = 11).
     * Modern hurtTime caps at 10, so this always passes — the same no-op it is
     * in Vape's own modern builds. Kept literal for the 1:1 port.
     */
    private boolean isTargetVulnerable(LivingEntity target) {
        return target.hurtTime <= 11;
    }

    private boolean passesChanceRoll() {
        return chance.getValue() >= Math.random() * 100.0;
    }

    // ==================== Rotation ====================

    /**
     * Vape's flick-away + attack speeds live in their own rotation controller
     * (AdaptiveRotationController per-tick speeds, with the attack speed forced to
     * max(48, ...) — near-instant). b2's RotationHandler uses a 1-10 speed scale
     * where 10 = snap, so the port maps them as: fast eased flick-away, instant
     * snap back for the attack. The 5-tick FLICKING_AWAY gate carries the timing.
     */
    private void updateRotationController() {
        if (currentTarget == null) return;
        float[] rotations = calculateTargetRotation();
        float speed = state == FlickState.FLICKING_AWAY ? 9.0F : 10.0F;
        RotationHandler.setSilent(rotations[0], rotations[1], speed, RotationHandler.PRIORITY_HIGH);
    }

    private float[] calculateTargetRotation() {
        float[] rotations = RotationUtil.getRotationsTo(mc.player.getEyePosition(), getTargetAimPoint());
        if (state == FlickState.FLICKING_AWAY) {
            rotations[0] += flickAngle;
        }
        return rotations;
    }

    /** Vape's RotationUtil.T(player, box, 0, 0, 0): closest point of the target box to the player. */
    private Vec3 getTargetAimPoint() {
        AABB box = currentTarget.getBoundingBox();
        Vec3 eye = mc.player.getEyePosition();
        return new Vec3(
                Math.min(Math.max(eye.x, box.minX), box.maxX),
                Math.min(Math.max(eye.y, box.minY), box.maxY),
                Math.min(Math.max(eye.z, box.minZ), box.maxZ));
    }

    /** Vape compares the managed yaw against the flick target; b2's managed yaw is the silent rotation. */
    private boolean hasReachedFlickRotation() {
        float[] target = calculateTargetRotation();
        float yawError = Math.abs(wrap180(target[0] - RotationHandler.getSilentYaw()));
        float pitchError = Math.abs(target[1] - RotationHandler.getSilentPitch());
        return Math.max(yawError, pitchError) <= 6.0F;
    }

    // ==================== Angle ====================

    private float resolveStrafeAdjustedAngle() {
        float randomOffset = 0.0F;
        if (randomizeOffset.getValue()) {
            randomOffset = (float) ((ThreadLocalRandom.current().nextFloat() - 0.5F) * randomizeOffsetRange.getValue().floatValue());
        }
        float baseAngle = normalizeAngle(angle.getValue().floatValue() + randomOffset);
        if (strafeInvert.getValue()) {
            boolean leftDown = KeyUtils.isKeyPressed(KeyUtils.keyOf(mc.options.keyLeft).getValue());
            boolean rightDown = KeyUtils.isKeyPressed(KeyUtils.keyOf(mc.options.keyRight).getValue());
            float signedAngle = wrap180(baseAngle);
            // Vape requires an asymmetric strafe press and a non-trivial angle
            if (leftDown != rightDown && signedAngle != 0.0F && Math.abs(signedAngle) != 180.0F) {
                return normalizeAngle(-signedAngle);
            }
        }
        return baseAngle;
    }

    private static float normalizeAngle(float angle) {
        angle %= 360.0F;
        if (angle < 0.0F) {
            angle += 360.0F;
        }
        return angle;
    }

    private static float wrap180(float angle) {
        angle %= 360.0F;
        if (angle < -180.0F) {
            angle += 360.0F;
        }
        if (angle > 180.0F) {
            angle -= 360.0F;
        }
        return angle;
    }

    // ==================== Attack ====================

    private void sendQueuedAttack() {
        if (!attackQueued || attacked || currentTarget == null) return;
        if (mc.gameMode != null) {
            sendingOwnAttack = true;
            mc.gameMode.attack(mc.player, currentTarget);
            sendingOwnAttack = false;
        }
        mc.player.swing(InteractionHand.MAIN_HAND);
        attacked = true;
        attackQueued = false;
        // 26.x ServerboundInteractPacket carries no action field, so Vape's attack-packet
        // sniffing can't trigger the flush — flush the blink queue right after the attack.
        flushHeldPackets();
    }

    // ==================== Sprint ====================

    /** Vape's EventPrePlayerTick: sprint off for the duration of the flick. */
    @EventHandler
    public void onPlayerTick(PlayerTickEvent event) {
        if (mc.player == null || !cancelSprint) return;
        mc.player.setSprinting(false);
        sprintCancelPending = true;
        cancelSprint = false;
    }

    // ==================== Blink ====================

    private void startBlink() {
        if (!blink.getValue()) return;
        blinking = true;
        blinkTicks = 0;
        heldPackets.clear();
    }

    /**
     * Vape's dispatchGuard equivalent: the flushing flag makes onPacketSend pass
     * the re-sent packets through instead of re-holding them.
     */
    private void flushHeldPackets() {
        blinking = false;
        blinkTicks = 0;
        if (heldPackets.isEmpty()) return;
        flushing = true;
        for (Packet<?> packet : heldPackets) {
            PacketUtils.send(packet);
        }
        heldPackets.clear();
        flushing = false;
    }

    @EventHandler
    public void onPacketSend(PacketEvent event) {
        if (event.getDirection() != PacketEvent.Direction.SEND || mc.player == null) return;
        if (event.isCancelled()) return;
        Packet<?> packet = event.getPacket();
        if (sprintCancelPending && packet instanceof ServerboundPlayerCommandPacket command
                && command.getAction() == ServerboundPlayerCommandPacket.Action.START_SPRINTING
                && command.getId() == mc.player.getId()) {
            event.cancel();
            sprintCancelPending = false;
            return;
        }
        if (!blinking || flushing) return;
        event.cancel();
        heldPackets.add(packet);
    }

    // ==================== Movement keys ====================

    /**
     * Vape presses both the back and forward keys during ATTACKING while its
     * rotation controller overrides the movement vector to forward (and its
     * forceBackKey even reads the forward binding — a known Vape bug). b2 has no
     * movement override, and both keys down would cancel out to zero input, so
     * the port forces the forward key only — the net effect Vape actually has.
     */
    private void updateMovementKeys() {
        if (state == FlickState.ATTACKING) {
            if (!forwardKeyForced && !KeyUtils.isKeyPressed(KeyUtils.keyOf(mc.options.keyUp).getValue())) {
                mc.options.keyUp.setDown(true);
                forwardKeyForced = true;
            }
        } else {
            restoreMovementKeys();
        }
    }

    private void restoreMovementKeys() {
        if (forwardKeyForced) {
            mc.options.keyUp.setDown(false);
            forwardKeyForced = false;
        }
    }

    // ==================== State reset ====================

    private void resetFlickState() {
        cancelNextClick = false;
        attackQueued = false;
        attacked = false;
        cancelSprint = false;
        sprintCancelPending = false;
        state = FlickState.IDLE;
        stateTicks = 0;
        flickAngle = 0.0F;
        currentTarget = null;
        sendingOwnAttack = false;
        if (!heldPackets.isEmpty() || blinking) {
            flushHeldPackets();
        }
        restoreMovementKeys();
    }

    private boolean holdingWeapon() {
        var item = mc.player.getMainHandItem().getItem();
        return item == net.minecraft.world.item.Items.WOODEN_SWORD || item == net.minecraft.world.item.Items.STONE_SWORD ||
               item == net.minecraft.world.item.Items.IRON_SWORD || item == net.minecraft.world.item.Items.GOLDEN_SWORD ||
               item == net.minecraft.world.item.Items.DIAMOND_SWORD || item == net.minecraft.world.item.Items.NETHERITE_SWORD ||
               item == net.minecraft.world.item.Items.WOODEN_AXE || item == net.minecraft.world.item.Items.STONE_AXE ||
               item == net.minecraft.world.item.Items.IRON_AXE || item == net.minecraft.world.item.Items.GOLDEN_AXE ||
               item == net.minecraft.world.item.Items.DIAMOND_AXE || item == net.minecraft.world.item.Items.NETHERITE_AXE;
    }
}
