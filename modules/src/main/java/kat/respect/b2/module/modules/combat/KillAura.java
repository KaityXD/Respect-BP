package kat.respect.b2.module.modules.combat;

import kat.respect.b2.module.Category;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.MLRotationEngine;
import kat.respect.b2.util.CombatFailsafe;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.level.Level;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

public class KillAura extends Module {

    public enum PriorityMode {
        DISTANCE, LOWEST_HP, HIGHEST_HP
    }

    public enum AimMode {
        NORMAL, ML_BASED
    }

    public enum TargetPointMode {
        CLOSEST, NEAREST_VECTOR, CENTER
    }

    public enum AutoBlockMode {
        NONE, VANILLA, PACKET, HYPIXEL_NCP, SWAP, SPOOF, DELAYED, POST_ATTACK
    }

    public enum AttackMode {
        CPS, COOLDOWN
    }

    private final EnumSetting<AttackMode> attackMode = new EnumSetting<>("Attack Mode", "Attack timing: 1.8.9 CPS or 1.9+ Cooldown.", AttackMode.CPS);
    private final NumberSetting minCps = new NumberSetting("Min CPS", "Minimum clicks per second in CPS mode.", 8.0, 1.0, 20.0, 0.5);
    private final NumberSetting maxCps = new NumberSetting("Max CPS", "Maximum clicks per second in CPS mode.", 12.0, 1.0, 20.0, 0.5);

    private final EnumSetting<PriorityMode> targetPriority = new EnumSetting<>("Priority", "Target selection priority sorting.", PriorityMode.DISTANCE);
    private final NumberSetting range = new NumberSetting("Range", "", 4.5, 1.0, 6.0, 0.1);
    private final NumberSetting lookRange = new NumberSetting("Look Range", "The range at which the client starts rotating to look at targets.", 5.5, 1.0, 8.0, 0.1);
    private final NumberSetting wallRange = new NumberSetting("Wall Range", "", 3.5, 1.0, 6.0, 0.1);
    private final BooleanSetting crits = new BooleanSetting("Crits", "", true);
    private final BooleanSetting keepSprint = new BooleanSetting("Keep Sprint", "Keep sprinting velocity when attacking targets.", true);
    private final BooleanSetting targetsMobs = new BooleanSetting("Mobs", "", false);
    private final BooleanSetting sameTarget = new BooleanSetting("Same Target", "Attack the shared target locked by other combat modules", false);
    private final EnumSetting<AutoBlockMode> autoBlockMode = new EnumSetting<>("Autoblock Mode", "Autoblock mode for combat.", AutoBlockMode.NONE);
    private final NumberSetting aimSpeed = new NumberSetting("Aim Speed", "Rotations interpolation speed.", 1.0, 0.1, 10.0, 0.1);
    private final EnumSetting<AimMode> aimMode = new EnumSetting<>("Aim Mode", "Normal uses smooth-damp. ML Based uses a session-unique behavioral profile.", AimMode.NORMAL);
    private final EnumSetting<TargetPointMode> targetPointMode = new EnumSetting<>("Aim Point", "Method to select the target coordinate inside the hitbox.", TargetPointMode.NEAREST_VECTOR);
    private final BooleanSetting autoF5 = new BooleanSetting("Auto F5", "Switch camera to third person when attacking.", false);
    private final BooleanSetting noCombatDelay = new BooleanSetting("No Combat Delay", "Removes swing/hit click delay by resetting miss time.", true);

    private final MLRotationEngine mlEngine = new MLRotationEngine();
    private static final Minecraft mc = Minecraft.getInstance();
    public static volatile LivingEntity target = null;

    private boolean f5Active = false;
    private net.minecraft.client.CameraType savedCamera = net.minecraft.client.CameraType.FIRST_PERSON;

    public boolean isBlockingState = false;
    private int blockTicks = 0;

    private long lastAttackTime = 0L;
    private long nextAttackDelayMs = 0L;

    public KillAura() {
        super("KillAura", "kill-aura", Category.COMBAT);
        addSettings(
                attackMode, minCps, maxCps,
                targetPriority, range, lookRange, wallRange,
                crits, keepSprint, targetsMobs, sameTarget, autoBlockMode,
                aimSpeed, aimMode, targetPointMode, autoF5, noCombatDelay
        );
    }

    public float getAimSpeed() {
        return aimSpeed.getValue().floatValue();
    }

    public AutoBlockMode getAutoBlockMode() {
        return autoBlockMode.getValue();
    }

    @Override
    protected void onEnable() {
        mlEngine.reset();
        isBlockingState = false;
        blockTicks = 0;
        lastAttackTime = System.currentTimeMillis();
        nextAttackDelayMs = 0L;
    }

    @Override
    protected void onDisable() {
        RotationHandler.clearSilent();
        if (mc.player != null) {
            stopBlock(mc.player);
        }
        restoreCamera();
        target = null;
        isBlockingState = false;
        blockTicks = 0;
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (!isEnabled()) return;
        LocalPlayer player = mc.player;
        Level level = mc.level;

        // Manual input first: mining (client destroy state OR crosshair on a
        // breakable block with attack held — covers the first click and
        // insta-mine blocks where isDestroying() never turns true) and
        // eating/drinking both fall back to the player's own packets.
        boolean isMining = CombatFailsafe.isMining();
        boolean isEatingOrDrinking = isConsumingHeroin(player);

        if (player == null || level == null || mc.screen != null || isMining || isEatingOrDrinking) {
            if (player != null && isBlockingState) {
                stopBlock(player);
            }
            target = null;
            return;
        }



        if (noCombatDelay.getValue()) {
            ((kat.respect.b2.mixin.IMinecraftAccessor) mc).setMissTime(0);
        }

        if (event.getState() == MotionEvent.State.PRE) {
            target = findOptimalTarget(player, level);
            LivingEntity currentTarget = target;

            if (currentTarget != null && isValidTarget(player, currentTarget)) {
                handleAutoBlockPre(player);

                float[] rawRotations = calculateAdvancedRotations(player, currentTarget);
                float[] finalRotations;
                float silentSpeed;

                if (aimMode.getValue() == AimMode.ML_BASED) {
                    float[] mlResult = mlEngine.computeTick(
                            rawRotations[0], rawRotations[1],
                            player.getYRot(), player.getXRot()
                    );
                    finalRotations = applyGCDMouseFix(player.getYRot(), player.getXRot(), mlResult[0], mlResult[1]);
                    silentSpeed = mlResult[2] * getAimSpeed();
                } else {
                    finalRotations = applyGCDMouseFix(player.getYRot(), player.getXRot(), rawRotations[0], rawRotations[1]);
                    silentSpeed = getAimSpeed();
                }

                RotationHandler.setSilent(finalRotations[0], finalRotations[1], silentSpeed);

                boolean attacked = false;
                if (canAttack(player)) {
                    if (crits.getValue() && !player.onGround() && !isLegitCritState(player)) {
                        return;
                    }

                    float silentYaw = RotationHandler.getSilentYaw();
                    float silentPitch = RotationHandler.getSilentPitch();

                    net.minecraft.world.phys.AABB bb = currentTarget.getBoundingBox();
                    double dist = player.distanceTo(currentTarget);
                    double bbWidthHalf = (bb.maxX - bb.minX) / 2.0;
                    double bbHeightHalf = (bb.maxY - bb.minY) / 2.0;
                    float coneAngle = (float) Math.toDegrees(Math.atan2(Math.max(bbWidthHalf, bbHeightHalf), Math.max(dist, 0.1))) + 5.0f;

                    double angleDeviation = CombatFailsafe.angleToEntity(silentYaw, silentPitch, currentTarget);

                    if ((angleDeviation <= coneAngle || !CombatFailsafe.rotationBreakMismatch(currentTarget, 30.0))) {
                        if (autoBlockMode.getValue() == AutoBlockMode.HYPIXEL_NCP || autoBlockMode.getValue() == AutoBlockMode.VANILLA) {
                            stopBlock(player);
                        }

                        boolean wasSprinting = player.isSprinting();
                        mc.crosshairPickEntity = currentTarget;
                        mc.hitResult = new net.minecraft.world.phys.EntityHitResult(currentTarget);
                        ((kat.respect.b2.mixin.IMinecraftAccessor) mc).invokeStartAttack();
                        if (keepSprint.getValue() && wasSprinting) {
                            player.setSprinting(true);
                        }
                        attacked = true;
                    }
                }

                handleAutoBlockPost(player, attacked);
                updateF5(true);
            } else {
                stopBlock(player);
                updateF5(false);
            }
        }
    }

    private boolean isConsumingHeroin(LocalPlayer player) {
        if (player.isUsingItem()) {
            ItemUseAnimation anim = player.getUseItem().getItem().getUseAnimation(player.getUseItem());
            if (anim == ItemUseAnimation.EAT || anim == ItemUseAnimation.DRINK) {
                return true;
            }
        }

        if (mc.options.keyUse.isDown()) {
            for (InteractionHand hand : InteractionHand.values()) {
                ItemStack stack = player.getItemInHand(hand);
                if (!stack.isEmpty()) {
                    ItemUseAnimation anim = stack.getItem().getUseAnimation(stack);
                    if (anim == ItemUseAnimation.EAT || anim == ItemUseAnimation.DRINK) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void updateF5(boolean attacking) {
        if (!autoF5.getValue()) {
            if (f5Active) restoreCamera();
            return;
        }

        if (attacking && !f5Active) {
            savedCamera = mc.options.getCameraType();
            mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            f5Active = true;
        } else if (!attacking && f5Active) {
            restoreCamera();
        }
    }

    private void restoreCamera() {
        if (f5Active) {
            mc.options.setCameraType(savedCamera);
            f5Active = false;
        }
    }

    private boolean canAttack(LocalPlayer player) {
        if (attackMode.getValue() == AttackMode.COOLDOWN) {
            return player.getAttackStrengthScale(0.0F) >= 1.0F;
        } else {
            long now = System.currentTimeMillis();
            if (now - lastAttackTime >= nextAttackDelayMs) {
                double min = minCps.getValue().doubleValue();
                double max = maxCps.getValue().doubleValue();
                if (min > max) {
                    double temp = min;
                    min = max;
                    max = temp;
                }
                double targetCps = min + Math.random() * (max - min);
                nextAttackDelayMs = (long) (1000.0 / Math.max(0.1, targetCps));
                lastAttackTime = now;
                return true;
            }
            return false;
        }
    }

    private void handleAutoBlockPre(LocalPlayer player) {
        AutoBlockMode mode = autoBlockMode.getValue();
        if (mode == AutoBlockMode.NONE || mc.gameMode == null) return;

        switch (mode) {
            case HYPIXEL_NCP:
                if (isBlockingState) {
                    stopBlock(player);
                    spoofSlot(player);
                }
                break;
            case DELAYED:
                if (blockTicks > 0) {
                    blockTicks--;
                    if (blockTicks == 0) {
                        startBlock(player);
                    }
                }
                break;
            case VANILLA:
            case PACKET:
                if (!isBlockingState) {
                    startBlock(player);
                }
                break;
            default:
                break;
        }
    }

    private void handleAutoBlockPost(LocalPlayer player, boolean attacked) {
        AutoBlockMode mode = autoBlockMode.getValue();
        if (mode == AutoBlockMode.NONE || mc.gameMode == null) return;

        switch (mode) {
            case HYPIXEL_NCP:
            case POST_ATTACK:
                if (attacked) {
                    startBlock(player);
                }
                break;
            case SWAP:
                if (attacked) {
                    swapBlock(player);
                }
                break;
            case SPOOF:
                if (attacked) {
                    spoofSlot(player);
                    startBlock(player);
                }
                break;
            case DELAYED:
                if (attacked) {
                    blockTicks = 2;
                    stopBlock(player);
                }
                break;
            default:
                break;
        }
    }

    private void startBlock(LocalPlayer player) {
        if (autoBlockMode.getValue() == AutoBlockMode.NONE || mc.gameMode == null) return;
        InteractionHand hand = getBlockHand(player);
        if (hand != null) {
            if (autoBlockMode.getValue() == AutoBlockMode.PACKET) {
                float silentYaw = RotationHandler.getSilentYaw();
                float silentPitch = RotationHandler.getSilentPitch();
                if (player.connection != null) {
                    player.connection.send(new ServerboundUseItemPacket(hand, 0, silentYaw, silentPitch));
                }
            } else {
                mc.gameMode.useItem(player, hand);
            }
            isBlockingState = true;
        }
    }

    private void stopBlock(LocalPlayer player) {
        if (mc.gameMode == null) return;

        if (isBlockingState) {
            if (player.isUsingItem()) {
                mc.gameMode.releaseUsingItem(player);
            } else if (player.connection != null) {
                player.connection.send(new ServerboundPlayerActionPacket(
                        ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM,
                        BlockPos.ZERO,
                        Direction.DOWN
                ));
            }
            isBlockingState = false;
        }
    }

    private void spoofSlot(LocalPlayer player) {
        if (player.connection == null) return;
        int slot = player.getInventory().getSelectedSlot();
        int nextSlot = (slot + 1) % 9;
        player.connection.send(new ServerboundSetCarriedItemPacket(nextSlot));
        player.connection.send(new ServerboundSetCarriedItemPacket(slot));
    }

    private void swapBlock(LocalPlayer player) {
        if (player.connection == null) return;
        int slot = player.getInventory().getSelectedSlot();
        int altSlot = -1;
        for (int i = 0; i < 9; i++) {
            if (i != slot) {
                altSlot = i;
                break;
            }
        }
        if (altSlot != -1) {
            player.connection.send(new ServerboundSetCarriedItemPacket(altSlot));
            startBlock(player);
            player.connection.send(new ServerboundSetCarriedItemPacket(slot));
        }
    }

    private InteractionHand getBlockHand(LocalPlayer player) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (!stack.isEmpty() && (stack.getItem().getUseAnimation(stack) == ItemUseAnimation.BLOCK || stack.getItem() instanceof ShieldItem)) {
                return hand;
            }
        }
        return null;
    }

    private boolean isValidTarget(LocalPlayer player, LivingEntity entity, double maxRangeLimit) {
        if (entity == null || !entity.isAlive() || entity.getHealth() <= 0 || entity == player || entity == mc.getCameraEntity()) {
            return false;
        }

        if (AntiBot.isBot(entity)) {
            return false;
        }

        if (entity instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) {
                return false;
            }
            if (kat.respect.b2.friend.FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) {
                return false;
            }
            kat.respect.b2.module.modules.misc.Teams teams = (kat.respect.b2.module.modules.misc.Teams) kat.respect.b2.module.ModuleManager.INSTANCE.getModule(kat.respect.b2.module.modules.misc.Teams.class);
            if (teams != null && teams.isTeammate(p)) {
                return false;
            }
        }

        if (entity instanceof net.minecraft.world.entity.npc.villager.Villager && !targetsMobs.getValue()) {
            return false;
        }

        if (!targetsMobs.getValue() && !(entity instanceof Player)) {
            return false;
        }

        double dist = player.distanceTo(entity);
        boolean canSee = player.hasLineOfSight(entity);
        double limit = canSee ? maxRangeLimit : wallRange.getValue();

        return dist <= limit;
    }

    private boolean isValidTarget(LocalPlayer player, LivingEntity entity) {
        return isValidTarget(player, entity, range.getValue());
    }

    private LivingEntity findOptimalTarget(LocalPlayer player, Level level) {
        if (sameTarget.getValue()) {
            Entity synced = kat.respect.b2.util.TargetSync.get();
            if (synced instanceof LivingEntity living && isValidTarget(player, living)) {
                kat.respect.b2.util.TargetSync.set(living);
                return living;
            }
        }

        double maxLookRange = lookRange.getValue();
        LivingEntity best = null;
        double bestValue = Double.MAX_VALUE;

        for (Entity entity : level.getEntities(null, player.getBoundingBox().inflate(maxLookRange))) {
            if (!(entity instanceof LivingEntity living) || !isValidTarget(player, living, maxLookRange)) continue;

            double metricValue = 0;
            switch (targetPriority.getValue()) {
                case LOWEST_HP:
                    metricValue = living.getHealth();
                    break;
                case HIGHEST_HP:
                    metricValue = -living.getHealth();
                    break;
                case DISTANCE:
                default:
                    metricValue = player.distanceTo(living);
                    break;
            }

            if (metricValue < bestValue) {
                bestValue = metricValue;
                best = living;
            }
        }

        if (best != null) {
            kat.respect.b2.util.TargetSync.set(best);
        }

        return best;
    }

    private boolean isLegitCritState(LocalPlayer player) {
        return !player.onGround() && player.getDeltaMovement().y < 0 && player.fallDistance > 0 && !player.onClimbable() && !player.isInWater() && !player.isInLava();
    }

    private float[] applyGCDMouseFix(float currentYaw, float currentPitch, float targetYaw, float targetPitch) {
        float sens = mc.options.sensitivity().get().floatValue() * 0.6F + 0.2F;
        float gcd = sens * sens * sens * 1.2F;

        float finalYaw = currentYaw + Math.round((targetYaw - currentYaw) / gcd) * gcd;
        float finalPitch = currentPitch + Math.round((targetPitch - currentPitch) / gcd) * gcd;
        finalPitch = Math.max(-90.0F, Math.min(90.0F, finalPitch));

        return new float[]{finalYaw, finalPitch};
    }

    private float[] calculateAdvancedRotations(LocalPlayer player, LivingEntity entity) {
        net.minecraft.world.phys.AABB boundingBox = entity.getBoundingBox();
        net.minecraft.world.phys.Vec3 eyes = player.getEyePosition();

        net.minecraft.world.phys.Vec3 targetPoint = null;

        switch (targetPointMode.getValue()) {
            case CENTER:
                targetPoint = new net.minecraft.world.phys.Vec3(
                        entity.getX(),
                        entity.getY() + (entity.getBbHeight() / 2.0D),
                        entity.getZ()
                );
                break;

            case NEAREST_VECTOR:
                float currentYaw = RotationHandler.isSilentActive()
                        ? RotationHandler.getSilentYaw()
                        : player.getYRot();
                float currentPitch = RotationHandler.isSilentActive()
                        ? RotationHandler.getSilentPitch()
                        : player.getXRot();

                float f = net.minecraft.util.Mth.cos(-currentYaw * 0.017453292F - (float) Math.PI);
                float f1 = net.minecraft.util.Mth.sin(-currentYaw * 0.017453292F - (float) Math.PI);
                float f2 = -net.minecraft.util.Mth.cos(-currentPitch * 0.017453292F);
                float f3 = net.minecraft.util.Mth.sin(-currentPitch * 0.017453292F);

                net.minecraft.world.phys.Vec3 lookVec =
                        new net.minecraft.world.phys.Vec3(f1 * f2, f3, f * f2);

                double maxT = lookRange.getValue();
                double step = maxT / 15.0;
                double bestDistSq = Double.MAX_VALUE;

                for (int i = 0; i <= 15; i++) {
                    double t = i * step;
                    net.minecraft.world.phys.Vec3 rayPoint = eyes.add(lookVec.scale(t));

                    double clampedX = Math.max(boundingBox.minX, Math.min(rayPoint.x, boundingBox.maxX));
                    double clampedY = Math.max(boundingBox.minY, Math.min(rayPoint.y, boundingBox.maxY));
                    double clampedZ = Math.max(boundingBox.minZ, Math.min(rayPoint.z, boundingBox.maxZ));

                    net.minecraft.world.phys.Vec3 boxPoint =
                            new net.minecraft.world.phys.Vec3(clampedX, clampedY, clampedZ);

                    double dSq = rayPoint.distanceToSqr(boxPoint);
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq;
                        targetPoint = boxPoint;
                    }
                }
                break;

            case CLOSEST:
            default:
                double minX = Math.max(boundingBox.minX, Math.min(eyes.x, boundingBox.maxX));
                double minY = Math.max(boundingBox.minY, Math.min(eyes.y, boundingBox.maxY));
                double minZ = Math.max(boundingBox.minZ, Math.min(eyes.z, boundingBox.maxZ));

                targetPoint = new net.minecraft.world.phys.Vec3(minX, minY, minZ);
                break;
        }

        if (targetPoint == null || !player.hasLineOfSight(entity)) {
            targetPoint = new net.minecraft.world.phys.Vec3(
                    entity.getX(),
                    entity.getY() + (entity.getBbHeight() * 0.75D),
                    entity.getZ()
            );
        }

        double diffX = targetPoint.x - eyes.x;
        double diffY = targetPoint.y - eyes.y;
        double diffZ = targetPoint.z - eyes.z;
        double hypotenuse = Math.sqrt(diffX * diffX + diffZ * diffZ);

        float yaw = (float) (Math.atan2(diffZ, diffX) * 180.0D / Math.PI) - 90.0F;
        float pitch = (float) -(Math.atan2(diffY, hypotenuse) * 180.0D / Math.PI);

        return new float[]{yaw, pitch};
    }
}