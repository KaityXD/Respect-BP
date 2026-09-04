package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.AttackEvent;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * StunWeb — after a shield stun (ShieldStun module or a manual axe hit on a
 * blocking player), swaps to cobweb and places it at the opponent's feet.
 * Finds a solid block face to click and rotates to it like AutoDrain.
 *
 * When ShieldStun breaks the shield it skips its own swap back and StunWeb
 * restores the original slot instead, one tick after placing — tick 0 axe +
 * attack, tick 1 follow-up attack, tick 3 web + place, tick 4 swap back.
 */
public class StunWeb extends Module {

    private final NumberSetting range = new NumberSetting("Range", "Max distance to the placement face", 4.5, 1.0, 5.0, 0.1);
    private final NumberSetting aimSpeed = new NumberSetting("Aim Speed", "Rotation speed (same engine as AutoDrain; 10 = instant snap)", 10.0, 0.1, 10.0, 0.1);
    private final NumberSetting stunWindow = new NumberSetting("Stun Window", "Time after a shield stun to attempt the web (ms)", 1500.0, 100.0, 5000.0, 50.0);
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", "Restore the previous slot after placing", true);

    private Player pendingTarget = null;
    private long pendingUntil = 0L;
    private BlockPos currentFeet = null;
    private int aimTicks = 0;

    private int savedSlot = -1;
    private boolean switchSent = false;
    private long restoreAt = 0L;

    /** Slot the player held before ShieldStun swapped to the axe, or -1 when the hit was manual. */
    private int shieldOriginalSlot = -1;
    /** PRE ticks elapsed since ShieldStun finished its break sequence (placement is held 2 ticks). */
    private int postStunTicks = 0;

    public StunWeb() {
        super("StunWeb", "Follows up axe shield disable events by deploying cobwebs at opponent feet, utilizing raycast verification and tick-synchronized slot switches to avoid GrimAC placement flags", Category.COMBAT);
        addSettings(range, aimSpeed, stunWindow, swapBack);
    }

    /** True while a shield stun is pending a web placement (ShieldStun skips its swap back then). */
    public boolean isEngaged() {
        return pendingTarget != null;
    }

    @Override
    protected void onEnable() {
        pendingTarget = null;
        pendingUntil = 0L;
        currentFeet = null;
        aimTicks = 0;
        savedSlot = -1;
        switchSent = false;
        restoreAt = 0L;
        shieldOriginalSlot = -1;
        postStunTicks = 0;
    }

    @Override
    protected void onDisable() {
        if (savedSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(savedSlot);
        } else if (shieldOriginalSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(shieldOriginalSlot);
        }
        savedSlot = -1;
        switchSent = false;
        restoreAt = 0L;
        pendingTarget = null;
        currentFeet = null;
        aimTicks = 0;
        shieldOriginalSlot = -1;
        postStunTicks = 0;
        RotationHandler.clearSilent();
    }

    // =====================================================================
    //  Stun detection — axe hit on a blocking player stuns the shield,
    //  whether the hit came from ShieldStun or was done manually.
    // =====================================================================

    @EventHandler
    public void onAttack(AttackEvent event) {
        if (!isEnabled() || mc.player == null || mc.level == null) return;
        if (pendingTarget != null) return;

        LivingEntity entity = event.getTarget();
        if (!(entity instanceof Player target) || target == mc.player || !target.isAlive()) return;
        if (target.isCreative() || target.isSpectator()) return;
        if (kat.respect.b2.friend.FriendManager.INSTANCE.isFriend(target.getGameProfile().name())) return;
        Teams teams = ModuleManager.INSTANCE.getModule(Teams.class);
        if (teams != null && teams.isTeammate(target)) return;

        if (!mc.player.getMainHandItem().is(ItemTags.AXES)) return;
        if (!isShieldBlockingUs(target)) return;
        if (findCobwebSlot() == -1 && !mc.player.getOffhandItem().is(Items.COBWEB)) return;

        pendingTarget = target;
        pendingUntil = System.currentTimeMillis() + stunWindow.getValue().longValue();
        currentFeet = null;
        aimTicks = 0;

        // This hit came from ShieldStun (it just swapped to the axe and attacks
        // right here). It skips its own swap back, so remember the pre-axe slot
        // to restore after the web goes down. -1 = manual axe hit.
        ShieldStun shieldStun = ModuleManager.INSTANCE.getModule(ShieldStun.class);
        shieldOriginalSlot = (shieldStun != null && shieldStun.getOriginalSlot() != -1)
                ? shieldStun.getOriginalSlot() : -1;
        postStunTicks = 0;
    }

    /** Target is actively blocking with a shield that faces us (so the axe hit will stun it). */
    private boolean isShieldBlockingUs(Player target) {
        if (!target.isBlocking()) return false;

        Vec3 playerPos = mc.player.getEyePosition();
        Vec3 targetPos = target.position();
        Vec3 toPlayerHorizontal = new Vec3(playerPos.x - targetPos.x, 0.0, playerPos.z - targetPos.z);
        if (toPlayerHorizontal.lengthSqr() == 0.0) return false;
        toPlayerHorizontal = toPlayerHorizontal.normalize();

        Vec3 facing = target.calculateViewVector(0.0F, target.getYHeadRot());
        return facing.dot(toPlayerHorizontal) >= 0.0;
    }

    // =====================================================================
    //  Placement — AutoDrain-style rotate-then-click on a neighbor face
    // =====================================================================

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (!isEnabled() || event.getState() != MotionEvent.State.PRE) return;
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.screen != null) return;

        long now = System.currentTimeMillis();

        if (restoreAt != 0L && savedSlot != -1) {
            if (now >= restoreAt) {
                PacketUtils.setSelectedSlot(savedSlot);
                savedSlot = -1;
                switchSent = false;
                restoreAt = 0L;
            }
            return;
        }

        if (pendingTarget == null) return;
        if (now > pendingUntil || !pendingTarget.isAlive() || pendingTarget.isRemoved()) {
            clearPending();
            return;
        }

        // Wait for the ShieldStun sequence to finish (it skips its swap back
        // when we're engaged, so no slot packet can collide), then hold two
        // full PRE ticks so the web goes down after the break settled:
        // tick 0 axe + attack, tick 1 follow-up attack, tick 3 web + place.
        ShieldStun shieldStun = ModuleManager.INSTANCE.getModule(ShieldStun.class);
        boolean shieldEngaged = shieldOriginalSlot != -1;
        if (shieldStun != null && shieldStun.isBusy()) {
            postStunTicks = 0;
            return;
        }
        if (shieldEngaged) {
            postStunTicks++;
            if (postStunTicks < 2) return;
        }

        if (findCobwebSlot() == -1 && !player.getOffhandItem().is(Items.COBWEB)) {
            clearPending();
            return;
        }

        BlockPos feet = pendingTarget.blockPosition();
        BlockState feetState = mc.level.getBlockState(feet);
        if (!feetState.isAir() && !feetState.canBeReplaced()) {
            clearPending();
            return;
        }

        BlockHitResult hit = findPlacementHit(feet);
        if (hit == null) {
            // No clickable face yet — keep the window open but don't rotate.
            currentFeet = null;
            aimTicks = 0;
            return;
        }

        if (!feet.equals(currentFeet)) {
            currentFeet = feet;
            aimTicks = 0;
        }
        aimTicks++;

        // KillAura-style GCD-quantized silent rotation toward the face center
        float[] rotations = rotationsTo(hit.getLocation());
        float[] finalRotations = applyGCDMouseFix(player.getYRot(), player.getXRot(), rotations[0], rotations[1]);
        RotationHandler.setSilent(finalRotations[0], finalRotations[1], aimSpeed.getValue().floatValue());
        player.setYBodyRot(finalRotations[0]);

        // Click once the rotation has reached the server via a move packet
        // (aimTicks >= 2) and the silent rotation's ray actually hits the face.
        if (aimTicks < 2) return;
        if (!rayHitsBlock(hit.getBlockPos(), ClipContext.Fluid.NONE)) return;

        switchSent = false;
        int currentSlot = PacketUtils.getSelectedSlot();
        InteractionHand hand;
        int slot = findCobwebSlot();
        if (slot != -1) {
            hand = InteractionHand.MAIN_HAND;
            if (slot != currentSlot) {
                PacketUtils.setSelectedSlot(slot);
                switchSent = true;
            }
            savedSlot = currentSlot;
        } else if (player.getOffhandItem().is(Items.COBWEB)) {
            hand = InteractionHand.OFF_HAND;
            savedSlot = currentSlot;
        } else {
            clearPending();
            return;
        }
        // ShieldStun skipped its swap back — restore the pre-axe slot, not the
        // axe slot that is currently held.
        if (shieldOriginalSlot != -1) savedSlot = shieldOriginalSlot;

        // useItemOn only — ServerboundUseItemOnPacket carries no rotation, the
        // server trusts the clicked face and the aim was already sent in the
        // previous tick's move packet (see the aimTicks >= 2 gate above).
        if (mc.gameMode != null && mc.gameMode.useItemOn(player, hand, hit).consumesAction()) {
            player.swing(hand);
        }
        clearPending();
        if (swapBack.getValue() && switchSent && savedSlot != -1) {
            // One tick later — tick 4 swap back, never in the placement tick.
            restoreAt = System.currentTimeMillis() + 50L;
        } else {
            savedSlot = -1;
        }
    }

    private void clearPending() {
        // If the web never went down (expired, no face, ...) and ShieldStun
        // skipped its swap back, the player would be stuck holding the axe.
        if (shieldOriginalSlot != -1 && savedSlot == -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(shieldOriginalSlot);
        }
        pendingTarget = null;
        pendingUntil = 0L;
        currentFeet = null;
        aimTicks = 0;
        shieldOriginalSlot = -1;
        postStunTicks = 0;
    }

    private int findCobwebSlot() {
        if (mc.player == null) return -1;
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(Items.COBWEB)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Find a solid neighbor of the feet block whose face points into it, so a
     * right-click places the cobweb exactly at the opponent's feet (the feet
     * block is replaceable). Null when nothing to click against.
     */
    private BlockHitResult findPlacementHit(BlockPos feetPos) {
        if (mc.level == null || mc.player == null) return null;
        Vec3 eye = mc.player.getEyePosition();
        for (Direction dir : Direction.values()) {
            BlockPos neighbor = feetPos.relative(dir);
            BlockState state = mc.level.getBlockState(neighbor);
            if (state.isAir() || state.canBeReplaced()) continue;

            Direction face = dir.getOpposite();
            Vec3 faceCenter = Vec3.atCenterOf(neighbor).add(
                    face.getStepX() * 0.5,
                    face.getStepY() * 0.5,
                    face.getStepZ() * 0.5);
            if (eye.subtract(faceCenter).dot(new Vec3(face.getStepX(), face.getStepY(), face.getStepZ())) <= 0) continue;
            if (eye.distanceToSqr(faceCenter) > range.getValue() * range.getValue()) continue;

            return new BlockHitResult(faceCenter, face, neighbor, false);
        }
        return null;
    }

    // =====================================================================
    //  Rotation (same math as AutoDrain)
    // =====================================================================

    private float[] rotationsTo(Vec3 point) {
        Vec3 eyes = mc.player.getEyePosition();
        double dX = point.x - eyes.x;
        double dY = point.y - eyes.y;
        double dZ = point.z - eyes.z;
        double hyp = Math.sqrt(dX * dX + dZ * dZ);

        float yaw = (float) (Math.atan2(dZ, dX) * 180.0D / Math.PI) - 90.0F;
        float pitch = (float) -(Math.atan2(dY, hyp) * 180.0D / Math.PI);
        return new float[]{yaw, pitch};
    }

    private float[] applyGCDMouseFix(float currentYaw, float currentPitch, float targetYaw, float targetPitch) {
        float sens = mc.options.sensitivity().get().floatValue() * 0.6F + 0.2F;
        float gcd = sens * sens * sens * 1.2F;

        float finalYaw = currentYaw + Math.round((targetYaw - currentYaw) / gcd) * gcd;
        float finalPitch = currentPitch + Math.round((targetPitch - currentPitch) / gcd) * gcd;
        finalPitch = Math.max(-90.0F, Math.min(90.0F, finalPitch));

        return new float[]{finalYaw, finalPitch};
    }

    /** True when the current silent rotation's ray reaches the given block. */
    private boolean rayHitsBlock(BlockPos pos, ClipContext.Fluid fluid) {
        if (mc.player == null || mc.level == null) return false;
        Vec3 eye = mc.player.getEyePosition();
        Vec3 dir = lookDirection(RotationHandler.getSilentYaw(), RotationHandler.getSilentPitch());
        Vec3 end = eye.add(dir.scale(range.getValue() + 1.0));
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, fluid, mc.player));
        return hit != null && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                && hit.getBlockPos().equals(pos);
    }

    private Vec3 lookDirection(float yaw, float pitch) {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        double cosPitch = Math.cos(pitchRad);
        return new Vec3(-Math.sin(yawRad) * cosPitch, -Math.sin(pitchRad), Math.cos(yawRad) * cosPitch);
    }
}
