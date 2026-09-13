package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.EventPriority;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.module.modules.movement.MovementFix;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.PacketDispatchGuard;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static net.minecraft.world.item.enchantment.Enchantments.KNOCKBACK;

public class HitFlick extends Module {

    public enum Mode {
        DISPLACE,
        FOLLOW_CAM
    }

    public enum Direction { BACK, LEFT, RIGHT }

    public enum AttackMode { CPS, COOLDOWN }

    private static final float FLICK_SPEED = 10.0f;
    private static final int BLINK_TIMEOUT_TICKS = 7;

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode",
            "DISPLACE: flicks away before the hit so knockback goes in the configured direction. FOLLOW_CAM: no flick away, it just aims at the target and hits so knockback follows your camera.",
            Mode.DISPLACE);
    private final KeySetting triggerKey = new KeySetting("Trigger Key", "Hold to attack targets and displace their knockback", GLFW.GLFW_KEY_UNKNOWN);
    private final NumberSetting aimSpeed = new NumberSetting("Aim Speed", "Speed used to look at the target. 10 snaps instantly, like max KillAura aim speed.", 10.0, 0.1, 10.0, 0.1);
    private final EnumSetting<AttackMode> attackMode = new EnumSetting<>("Attack Mode", "Attack timing: 1.8.9 CPS or 1.9+ Cooldown.", AttackMode.CPS);
    private final NumberSetting minCps = new NumberSetting("Min CPS", "Minimum clicks per second in CPS mode.", 8.0, 1.0, 20.0, 0.5);
    private final NumberSetting maxCps = new NumberSetting("Max CPS", "Maximum clicks per second in CPS mode.", 12.0, 1.0, 20.0, 0.5);
    private final NumberSetting range = new NumberSetting("Range", "The range at which targets are attacked.", 4.5, 1.0, 6.0, 0.1);
    private final NumberSetting lookRange = new NumberSetting("Look Range", "The range at which the client starts looking at targets.", 5.5, 1.0, 8.0, 0.1);
    private final NumberSetting wallRange = new NumberSetting("Wall Range", "The range used when the target has no line of sight.", 3.5, 1.0, 6.0, 0.1);
    private final BooleanSetting targetsMobs = new BooleanSetting("Mobs", "Also target mobs.", false);
    private final EnumSetting<Direction> direction = new EnumSetting<>("Direction", "Which way to displace the rotation.", Direction.BACK);
    private final NumberSetting yawOffset = new NumberSetting("Yaw Offset", "Offset applied when displacing Left/Right.", 90.0, 0.0, 180.0, 5.0);
    private final BooleanSetting knockbackEnchant = new BooleanSetting("Knockback Enchant", "Only displace when sprinting or holding a Knockback-enchanted weapon.", true);
    private final BooleanSetting keepSprint = new BooleanSetting("Keep Sprint", "Keep sprinting when attacking to preserve the extra knockback.", true);
    private final BooleanSetting blink = new BooleanSetting("Blink", "Holds your outgoing packets during the flick and flushes them together with the hit.", false);

    private static final Minecraft mc = Minecraft.getInstance();

    private final List<Packet<?>> heldPackets = new ArrayList<>();
    private boolean flickPending;
    private boolean strictMovementTick;
    private boolean blinking;
    private int blinkTicks;
    private int pendingTargetId = -1;
    private long lastAttackTime = 0L;
    private long nextAttackDelayMs = 0L;

    public HitFlick() {
        super("HitFlick", "Looks at the target, flicks away for the knockback direction, then flicks back and hits", Category.COMBAT);
        direction.setVisibility(() -> mode.getValue() == Mode.DISPLACE);
        yawOffset.setVisibility(() -> mode.getValue() == Mode.DISPLACE && direction.getValue() != Direction.BACK);
        knockbackEnchant.setVisibility(() -> mode.getValue() == Mode.DISPLACE);
        blink.setVisibility(() -> mode.getValue() == Mode.DISPLACE);
        minCps.setVisibility(() -> attackMode.getValue() == AttackMode.CPS);
        maxCps.setVisibility(() -> attackMode.getValue() == AttackMode.CPS);
        addSettings(mode, triggerKey, aimSpeed, attackMode, minCps, maxCps, range, lookRange, wallRange,
                targetsMobs, direction, yawOffset, knockbackEnchant, keepSprint, blink);
    }

    @Override
    protected void onEnable() {
        flickPending = false;
        strictMovementTick = false;
        blinking = false;
        blinkTicks = 0;
        heldPackets.clear();
        pendingTargetId = -1;
        lastAttackTime = System.currentTimeMillis();
        nextAttackDelayMs = 0L;
    }

    @Override
    protected void onDisable() {
        RotationHandler.clearSilent();
        resetState();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;

        LocalPlayer player = mc.player;
        Level level = mc.level;
        if (player == null || level == null || mc.gameMode == null || mc.screen != null
                || mc.gameMode.isDestroying() || player.isFallFlying() || isEatingOrDrinking(player)) {
            resetState();
            return;
        }

        if (!triggerKey.isPressed()) {
            resetState();
            return;
        }

        if (blinking && ++blinkTicks > BLINK_TIMEOUT_TICKS) {
            flushHeldPackets();
        }

        if (flickPending) {
            Entity pending = level.getEntity(pendingTargetId);
            flickPending = false;
            pendingTargetId = -1;

            if (pending instanceof LivingEntity living
                    && isTargetValid(player, living, lookRange.getValue())
                    && isInAttackRange(player, living)) {
                applyAim(living);
                performAttack(player, living);
            }
            return;
        }

        LivingEntity target = findTarget(player, level);
        if (target == null) return;

        float speed = aimSpeed.getValue().floatValue();
        float[] aim = calculateAim(player, target);
        RotationHandler.setSilent(aim[0], aim[1], speed, RotationHandler.PRIORITY_HIGHEST);

        float yawDeviation = Math.abs(RotationHandler.getAngleDifference(RotationHandler.getSilentYaw(), aim[0]));
        float pitchDeviation = Math.abs(RotationHandler.getSilentPitch() - aim[1]);
        boolean aimed = (yawDeviation <= 55.0f && pitchDeviation <= 55.0f) || speed >= 9.9f;

        if (!aimed || !canAttack(player) || !isInAttackRange(player, target)) return;

        if (mode.getValue() == Mode.FOLLOW_CAM || !hasExtraKnockback(player)) {
            performAttack(player, target);
            return;
        }

        pendingTargetId = target.getId();
        flickPending = true;
        strictMovementTick = true;
        MovementFix.forceMode(MovementFix.Mode.STRICT);
        if (blink.getValue()) {
            blinking = true;
            blinkTicks = 0;
            heldPackets.clear();
        }
        RotationHandler.setSilent(getFlickYaw(aim[0]), aim[1], FLICK_SPEED, RotationHandler.PRIORITY_HIGHEST);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPacketSend(PacketEvent event) {
        if (!blinking || !event.isSend() || event.isCancelled()) return;
        if (PacketDispatchGuard.isGuarded(event.getPacket())) return;

        heldPackets.add(event.getPacket());
        event.cancel();

        if (isAttackPacket(event.getPacket())) {
            flushHeldPackets();
        }
    }

    private void flushHeldPackets() {
        blinking = false;
        blinkTicks = 0;
        if (heldPackets.isEmpty()) return;

        PacketDispatchGuard.sendAll(heldPackets);
        heldPackets.clear();
    }

    private boolean isAttackPacket(Packet<?> packet) {
        return packet instanceof ServerboundInteractPacket interact && interact.hand() == null;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMotionPost(MotionEvent event) {
        if (event.getState() != MotionEvent.State.POST) return;
        if (!strictMovementTick) return;

        strictMovementTick = false;
        MovementFix.clearForcedMode();
    }

    private void applyAim(LivingEntity target) {
        float[] aim = calculateAim(mc.player, target);
        RotationHandler.setSilent(aim[0], aim[1], FLICK_SPEED, RotationHandler.PRIORITY_HIGHEST);
    }

    private float[] calculateAim(LocalPlayer player, LivingEntity target) {
        Vec3 eyes = player.getEyePosition();
        AABB box = target.getBoundingBox();

        double x = Mth.clamp(eyes.x, box.minX, box.maxX);
        double y = Mth.clamp(eyes.y, box.minY, box.maxY);
        double z = Mth.clamp(eyes.z, box.minZ, box.maxZ);

        if (!player.hasLineOfSight(target)) {
            x = target.getX();
            y = target.getY() + target.getBbHeight() * 0.75;
            z = target.getZ();
        }

        double diffX = x - eyes.x;
        double diffY = y - eyes.y;
        double diffZ = z - eyes.z;
        double horizontal = Math.sqrt(diffX * diffX + diffZ * diffZ);

        float yaw = (float) (Math.atan2(diffZ, diffX) * 180.0 / Math.PI) - 90.0f;
        float pitch = (float) -(Math.atan2(diffY, horizontal) * 180.0 / Math.PI);
        return new float[]{yaw, pitch};
    }

    private float getFlickYaw(float aimYaw) {
        if (direction.getValue() == Direction.LEFT) {
            return Mth.wrapDegrees(aimYaw - yawOffset.getValue().floatValue());
        }
        if (direction.getValue() == Direction.RIGHT) {
            return Mth.wrapDegrees(aimYaw + yawOffset.getValue().floatValue());
        }
        return Mth.wrapDegrees(aimYaw + 180.0f);
    }

    private void performAttack(LocalPlayer player, LivingEntity target) {
        boolean wasSprinting = player.isSprinting();
        mc.gameMode.attack(player, target);
        player.swing(InteractionHand.MAIN_HAND);
        if (keepSprint.getValue() && wasSprinting) {
            player.setSprinting(true);
        }
        recordAttackSuccess();
    }

    private boolean canAttack(LocalPlayer player) {
        if (attackMode.getValue() == AttackMode.COOLDOWN) {
            return player.getAttackStrengthScale(0.0F) >= 1.0F;
        }
        return System.currentTimeMillis() - lastAttackTime >= nextAttackDelayMs;
    }

    private void recordAttackSuccess() {
        lastAttackTime = System.currentTimeMillis();
        if (attackMode.getValue() != AttackMode.CPS) return;

        double min = minCps.getValue();
        double max = maxCps.getValue();
        if (min > max) {
            double swap = min;
            min = max;
            max = swap;
        }
        double targetCps = min + Math.random() * (max - min);
        nextAttackDelayMs = (long) (1000.0 / Math.max(0.1, targetCps));
    }

    private LivingEntity findTarget(LocalPlayer player, Level level) {
        double maxRange = lookRange.getValue();
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;

        for (Entity entity : level.getEntities(null, player.getBoundingBox().inflate(maxRange))) {
            if (!(entity instanceof LivingEntity living)) continue;
            if (!isTargetValid(player, living, maxRange)) continue;

            double distance = player.distanceTo(living);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = living;
            }
        }

        return best;
    }

    private boolean isTargetValid(LocalPlayer player, LivingEntity target, double maxRange) {
        if (target == null || !target.isAlive() || target.getHealth() <= 0) return false;
        if (target == player || target == mc.getCameraEntity()) return false;
        if (AntiBot.isBot(target)) return false;

        if (target instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) return false;
            if (FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            Teams teams = (Teams) ModuleManager.INSTANCE.getModule(Teams.class);
            if (teams != null && teams.isTeammate(p)) return false;
        } else if (!targetsMobs.getValue()) {
            return false;
        }

        double limit = player.hasLineOfSight(target) ? maxRange : wallRange.getValue();
        return player.distanceTo(target) <= limit;
    }

    private boolean isInAttackRange(LocalPlayer player, LivingEntity target) {
        double limit = player.hasLineOfSight(target) ? range.getValue() : wallRange.getValue();
        return player.distanceTo(target) <= limit;
    }

    private boolean hasExtraKnockback(LocalPlayer player) {
        if (player.isSprinting()) return true;
        if (!knockbackEnchant.getValue() || mc.level == null) return false;

        ItemStack weapon = player.getItemInHand(InteractionHand.MAIN_HAND);
        Optional<Holder.Reference<Enchantment>> holder = mc.level.registryAccess().get(KNOCKBACK);
        return holder.isPresent()
                && EnchantmentHelper.getItemEnchantmentLevel(holder.get(), weapon) > 0;
    }

    private boolean isEatingOrDrinking(LocalPlayer player) {
        if (player.isUsingItem()) {
            ItemUseAnimation animation = player.getUseItem().getItem().getUseAnimation(player.getUseItem());
            if (animation == ItemUseAnimation.EAT || animation == ItemUseAnimation.DRINK) {
                return true;
            }
        }

        if (mc.options.keyUse.isDown()) {
            for (InteractionHand hand : InteractionHand.values()) {
                ItemStack stack = player.getItemInHand(hand);
                if (!stack.isEmpty()) {
                    ItemUseAnimation animation = stack.getItem().getUseAnimation(stack);
                    if (animation == ItemUseAnimation.EAT || animation == ItemUseAnimation.DRINK) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void resetState() {
        if (strictMovementTick) {
            strictMovementTick = false;
            MovementFix.clearForcedMode();
        }
        if (blinking) {
            flushHeldPackets();
        }
        flickPending = false;
        pendingTargetId = -1;
    }
}
