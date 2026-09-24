package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.PacketUtil;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.RotationUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Ported from marlowwwclient (com.eclipseware.imnotcheatingyouare.client.module.impl.CrystalAura).
 * Advanced crystal aura with anti-suicide calculation, auto-obsidian support,
 * silent rotations, and silent slot swapping.
 */
public class CrystalAura extends Module {

    private final NumberSetting range = new NumberSetting("Range", "Maximum attack and place range", 1.0, 4.5, 6.0, 0.1);
    private final NumberSetting placeDelay = new NumberSetting("Place Delay", "Ticks between placing crystals or obsidian", 0.0, 1.0, 10.0, 1.0);
    private final NumberSetting breakDelay = new NumberSetting("Break Delay", "Ticks between attacking end crystals", 0.0, 1.0, 10.0, 1.0);
    private final BooleanSetting silentAim = new BooleanSetting("Silent Aim", "Silently rotate towards targets and crystals", true);
    private final BooleanSetting smoothAim = new BooleanSetting("Smooth Aim", "Interpolate angles towards targets instead of instant snapping", true);
    private final NumberSetting aimSpeed = new NumberSetting("Aim Speed", "Rotation speed degrees per tick", 1.0, 45.0, 180.0, 1.0);
    private final BooleanSetting antiSuicide = new BooleanSetting("Anti-Suicide", "Prevent attacks and placements that would deal lethal damage", true);
    private final BooleanSetting requireHeld = new BooleanSetting("Require Held", "Only operate when holding end crystals", false);
    private final NumberSetting facePlace = new NumberSetting("Face Place Threshold", "Target health threshold below which self damage safety checks are bypassed", 1.0, 10.0, 20.0, 0.5);
    private final BooleanSetting silentSwap = new BooleanSetting("Silent Swap", "Swap to crystals/obsidian and immediately switch back next tick", true);
    private final BooleanSetting excludeBedrock = new BooleanSetting("Exclude Bedrock", "Do not consider bedrock blocks valid for crystal placement", false);

    private int placeTicks = 0;
    private int breakTicks = 0;
    private int deferredRevertSlot = -1;
    private Player currentTarget = null;

    private final Map<BlockPos, Long> recentObby = new HashMap<>();

    public CrystalAura() {
        super("CrystalAura", "Advanced Crystal Aura with Anti-Suicide and Auto-Obsidian.", Category.COMBAT);

        aimSpeed.setVisibility(smoothAim::getValue);
        facePlace.setVisibility(antiSuicide::getValue);

        addSettings(
                range, placeDelay, breakDelay, silentAim, smoothAim, aimSpeed,
                antiSuicide, requireHeld, facePlace, silentSwap, excludeBedrock
        );
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        placeTicks = 0;
        breakTicks = 0;
        deferredRevertSlot = -1;
        currentTarget = null;
        recentObby.clear();
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        recentObby.clear();
        currentTarget = null;
        if (deferredRevertSlot != -1) {
            PacketUtil.setSelectedSlot(deferredRevertSlot);
            deferredRevertSlot = -1;
        }
        RotationHandler.clearSilent();
    }

    public boolean isActivelyWorking() {
        return isEnabled() && currentTarget != null;
    }

    public net.minecraft.world.entity.LivingEntity getCurrentTarget() {
        return isEnabled() ? currentTarget : null;
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (!isEnabled() || mc.player == null || mc.level == null || mc.gameMode == null) return;
        if (mc.screen != null) return;

        if (deferredRevertSlot != -1) {
            PacketUtil.setSelectedSlot(deferredRevertSlot);
            deferredRevertSlot = -1;
        }

        long now = System.currentTimeMillis();
        recentObby.entrySet().removeIf(entry -> now > entry.getValue());

        if (placeTicks > 0)
            placeTicks--;
        if (breakTicks > 0)
            breakTicks--;

        double r = range.getValue();
        this.currentTarget = getOptimalTarget(r);

        if (breakTicks == 0) {
            List<EndCrystal> crystals = mc.level.getEntitiesOfClass(EndCrystal.class,
                    mc.player.getBoundingBox().inflate(r));
            for (EndCrystal crystal : crystals) {
                if (mc.player.distanceTo(crystal) <= r && crystal.isAlive()) {
                    if (isLethalToSelf(crystal.blockPosition()))
                        continue;

                    Vec3 crystalCenter = crystal.position().add(0, 0.5, 0);
                    if (!hasLineOfSight(mc.player.getEyePosition(), crystalCenter))
                        continue;

                    if (!isFacingTarget(crystalCenter)) {
                        if (silentAim.getValue())
                            aimAt(crystalCenter);
                        continue;
                    }

                    if (silentAim.getValue()) {
                        aimAt(crystalCenter);
                        Vec3 eyePos = mc.player.getEyePosition();
                        Vec3 looking = Vec3.directionFromRotation(RotationUtil.getSilentPitch(),
                                RotationUtil.getSilentYaw());
                        Vec3 to = eyePos.add(looking.scale(r + 0.5));
                        AABB aabb = mc.player.getBoundingBox()
                                .expandTowards(looking.scale(r + 0.5)).inflate(1.0D);
                        EntityHitResult hitResult = ProjectileUtil.getEntityHitResult(
                                mc.player, eyePos, to, aabb, (e) -> e == crystal, (r + 2) * (r + 2));
                        if (hitResult == null || hitResult.getEntity() != crystal)
                            continue;
                    }

                    ((IMinecraftAccessor) mc).setMissTime(0);
                    mc.hitResult = new EntityHitResult(crystal);
                    mc.crosshairPickEntity = crystal;
                    ((IMinecraftAccessor) mc).invokeStartAttack();
                    mc.player.swing(InteractionHand.MAIN_HAND);
                    breakTicks = Math.max(1, breakDelay.getValueInt());
                    return;
                }
            }
        }

        if (placeTicks == 0) {
            if (requireHeld.getValue() && !isHoldingCrystal()) {
                return;
            }

            int crystalSlot = findItemInHotbar(Items.END_CRYSTAL);
            boolean holdingCrystal = isHoldingCrystal();
            if (crystalSlot == -1 && !holdingCrystal)
                return;

            BlockPos targetPos = findBestPlacement();
            if (targetPos != null) {
                Vec3 placeTarget = Vec3.atCenterOf(targetPos);
                if (!isFacingTarget(placeTarget)) {
                    if (silentAim.getValue())
                        aimAt(placeTarget);
                    return;
                }
                if (silentAim.getValue())
                    aimAt(placeTarget);

                int origSlot = PacketUtil.getSelectedSlot();
                if (!mc.player.getMainHandItem().is(Items.END_CRYSTAL) && crystalSlot != -1) {
                    if (origSlot != crystalSlot) {
                        PacketUtil.setSelectedSlot(crystalSlot);
                        if (silentSwap.getValue()) {
                            deferredRevertSlot = origSlot;
                        }
                    }
                }
                ((IMinecraftAccessor) mc).setRightClickDelay(0);
                mc.hitResult = new BlockHitResult(placeTarget, Direction.UP, targetPos, false);
                ((IMinecraftAccessor) mc).invokeStartUseItem();
                placeTicks = Math.max(1, placeDelay.getValueInt());
            } else {
                int obbySlot = findItemInHotbar(Items.OBSIDIAN);
                if (obbySlot != -1) {
                    BlockPos obbyPos = findBestObbyPlacement();
                    if (obbyPos != null) {
                        Vec3 obbyTarget = Vec3.atCenterOf(obbyPos.below());
                        if (!isFacingTarget(obbyTarget)) {
                            if (silentAim.getValue())
                                aimAt(obbyTarget);
                            return;
                        }
                        if (silentAim.getValue())
                            aimAt(obbyTarget);

                        int origSlot = PacketUtil.getSelectedSlot();
                        if (origSlot != obbySlot) {
                            PacketUtil.setSelectedSlot(obbySlot);
                            if (silentSwap.getValue()) {
                                deferredRevertSlot = origSlot;
                            }
                        }
                        ((IMinecraftAccessor) mc).setRightClickDelay(0);
                        mc.hitResult = new BlockHitResult(obbyTarget, Direction.UP, obbyPos.below(), false);
                        ((IMinecraftAccessor) mc).invokeStartUseItem();
                        recentObby.put(obbyPos, now + 1500);
                        recentObby.put(obbyPos.below(), now + 1500);
                        placeTicks = Math.max(1, placeDelay.getValueInt());
                    }
                }
            }
        }
    }

    private boolean isHoldingCrystal() {
        if (mc.player == null) return false;
        return mc.player.getMainHandItem().is(Items.END_CRYSTAL) || mc.player.getOffhandItem().is(Items.END_CRYSTAL);
    }

    private void aimAt(Vec3 pos) {
        if (mc.player == null) return;
        float speed = smoothAim.getValue() ? (float) aimSpeed.getValue().doubleValue() : 180f;
        float[] rots = RotationUtil.getRotationsTo(mc.player.getEyePosition(), pos);
        if (silentAim.getValue()) {
            RotationHandler.setSilent(rots[0], rots[1], speed, RotationHandler.PRIORITY_NORMAL);
        } else {
            mc.player.setYRot(rots[0]);
            mc.player.setXRot(rots[1]);
        }
    }

    private boolean isFacingTarget(Vec3 targetPos) {
        if (mc.player == null) return false;
        float[] desired = RotationUtil.getRotationsTo(mc.player.getEyePosition(), targetPos);
        float currentYaw, currentPitch;

        if (silentAim.getValue()) {
            currentYaw = RotationUtil.getSilentYaw();
            currentPitch = RotationUtil.getSilentPitch();
        } else {
            currentYaw = mc.player.getYRot();
            currentPitch = mc.player.getXRot();
        }

        float yawDiff = Math.abs(Mth.wrapDegrees(desired[0] - currentYaw));
        float pitchDiff = Math.abs(desired[1] - currentPitch);

        return yawDiff <= 15.0f && pitchDiff <= 15.0f;
    }

    private Player getOptimalTarget(double r) {
        if (mc.level == null || mc.player == null) return null;
        Teams teams = ModuleManager.INSTANCE.getModule(Teams.class);
        return mc.level.players().stream()
                .filter(p -> p != mc.player && p.isAlive() && !p.isSpectator()
                        && !FriendManager.INSTANCE.isFriend(p.getGameProfile().name())
                        && !AntiBot.isBot(p)
                        && (teams == null || !teams.isTeammate(p))
                        && mc.player.distanceTo(p) <= r)
                .min(Comparator.comparingDouble(p -> mc.player.distanceToSqr(p) + (p.getHealth() * 2.0)))
                .orElse(null);
    }

    private int findItemInHotbar(Item item) {
        if (mc.player == null) return -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.is(item)) return i;
        }
        return -1;
    }

    private int getBestWeaponSlot() {
        if (mc.player == null) return -1;
        int bestSlot = -1;
        double bestDamage = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.isEmpty())
                continue;
            double damage = 1;
            String name = stack.getItem().toString().toLowerCase();
            if (name.contains("sword")) {
                if (name.contains("netherite"))
                    damage = 8;
                else if (name.contains("diamond"))
                    damage = 7;
                else if (name.contains("iron"))
                    damage = 6;
                else
                    damage = 5;
            } else if (name.contains("axe")) {
                if (name.contains("netherite") || name.contains("diamond"))
                    damage = 9;
                else
                    damage = 7;
            }
            if (damage > bestDamage) {
                bestDamage = damage;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    private BlockPos findBestPlacement() {
        if (mc.player == null || mc.level == null) return null;
        double r = range.getValue();
        BlockPos playerPos = mc.player.blockPosition();
        BlockPos bestPos = null;
        double bestScore = 0;

        for (int x = (int) -r; x <= r; x++) {
            for (int y = (int) -r; y <= r; y++) {
                for (int z = (int) -r; z <= r; z++) {
                    BlockPos pos = playerPos.offset(x, y, z);
                    if (mc.player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > r * r)
                        continue;
                    BlockState state = mc.level.getBlockState(pos);

                    boolean allowBedrock = !excludeBedrock.getValue();
                    if (state.is(Blocks.OBSIDIAN) || (allowBedrock && state.is(Blocks.BEDROCK)) || recentObby.containsKey(pos)) {
                        if (mc.level.isEmptyBlock(pos.above()) && mc.level.isEmptyBlock(pos.above(2))) {
                            if (!hasLineOfSight(mc.player.getEyePosition(),
                                    new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5)))
                                continue;
                            if (isLethalToSelf(pos.above()))
                                continue;

                            double damage = calculateDamage(pos.above());
                            if (damage <= 0)
                                continue;

                            double score = damage
                                    + (state.is(Blocks.OBSIDIAN) || recentObby.containsKey(pos) ? 2.0 : 0.0);

                            if (score > bestScore) {
                                bestScore = score;
                                bestPos = pos;
                            }
                        }
                    }
                }
            }
        }
        return bestPos;
    }

    private BlockPos findBestObbyPlacement() {
        if (mc.player == null || mc.level == null) return null;
        double r = range.getValue();
        Player target = getOptimalTarget(r + 4);
        if (target == null)
            return null;

        BlockPos bestObby = null;
        double bestScore = 0;
        BlockPos targetFeet = target.blockPosition();

        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                for (int y = -1; y <= 1; y++) {
                    BlockPos pos = targetFeet.offset(x, y, z);
                    if (mc.player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > r * r)
                        continue;

                    if ((!mc.level.getBlockState(pos.below()).getCollisionShape(mc.level, pos.below()).isEmpty() || recentObby.containsKey(pos.below()))
                            && mc.level.getBlockState(pos).canBeReplaced()
                            && mc.level.isEmptyBlock(pos.above()) && mc.level.isEmptyBlock(pos.above(2))) {

                        if (!hasLineOfSight(mc.player.getEyePosition(),
                                new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)))
                            continue;
                        if (isLethalToSelf(pos.above()))
                            continue;

                        double damage = calcDmgToPlayer(pos.above(), target);
                        if (damage > bestScore) {
                            bestScore = damage;
                            bestObby = pos;
                        }
                    }
                }
            }
        }
        return bestObby;
    }

    private boolean isLethalToSelf(BlockPos crystalPos) {
        if (!antiSuicide.getValue() || mc.player == null || mc.level == null)
            return false;

        Player target = getOptimalTarget(range.getValue() + 2);
        double fpThresh = facePlace.getValue();
        if (target != null && target.getHealth() <= fpThresh) {
            if (mc.player.getHealth() > 8.0f)
                return false;
        }

        double distSq = mc.player.distanceToSqr(crystalPos.getX() + 0.5, crystalPos.getY() + 1.0,
                crystalPos.getZ() + 0.5);
        if (distSq > 16.0)
            return false;

        Vec3 crystalVec = new Vec3(crystalPos.getX() + 0.5, crystalPos.getY() + 1.0, crystalPos.getZ() + 0.5);
        Vec3 playerLegs = mc.player.position().add(0, 0.2, 0);

        HitResult result = mc.level.clip(new ClipContext(
                crystalVec, playerLegs, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, mc.player));

        if (result.getType() == HitResult.Type.MISS) {
            double dmg = (20.0 / Math.max(1, distSq)) * (1.0 - (mc.player.getArmorValue() / 30.0));
            if (dmg >= mc.player.getHealth())
                return true;
        }
        return false;
    }

    private double calculateDamage(BlockPos crystalPos) {
        if (mc.level == null || mc.player == null) return 0;
        double best = 0;
        Teams teams = ModuleManager.INSTANCE.getModule(Teams.class);
        for (Player p : mc.level.players()) {
            if (p == mc.player || !p.isAlive() || p.isSpectator()
                    || FriendManager.INSTANCE.isFriend(p.getGameProfile().name())
                    || AntiBot.isBot(p)
                    || (teams != null && teams.isTeammate(p)))
                continue;
            best = Math.max(best, calcDmgToPlayer(crystalPos, p));
        }
        return best;
    }

    private double calcDmgToPlayer(BlockPos crystalPos, Player target) {
        if (mc.level == null || target == null) return 0;
        double distSq = target.distanceToSqr(crystalPos.getX() + 0.5, crystalPos.getY() + 1.0, crystalPos.getZ() + 0.5);
        if (distSq > 100)
            return 0;

        Vec3 crystalVec = new Vec3(crystalPos.getX() + 0.5, crystalPos.getY() + 1.0, crystalPos.getZ() + 0.5);
        Vec3 targetBody = target.position().add(0, 1.0, 0);
        Vec3 targetFeet = target.position().add(0, 0.2, 0);

        HitResult bodyHit = mc.level.clip(new ClipContext(
                crystalVec, targetBody, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, target));
        HitResult feetHit = mc.level.clip(new ClipContext(
                crystalVec, targetFeet, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, target));

        double exposure = 0.0;
        if (bodyHit.getType() == HitResult.Type.MISS)
            exposure += 0.5;
        if (feetHit.getType() == HitResult.Type.MISS)
            exposure += 0.5;

        if (exposure == 0)
            return 0;

        double rawDamage = (20.0 / Math.max(1, distSq)) * exposure;
        double armorMod = 1.0 - (target.getArmorValue() / 25.0);
        return rawDamage * armorMod;
    }

    private boolean hasLineOfSight(Vec3 from, Vec3 to) {
        if (mc.level == null || mc.player == null) return false;
        ClipContext context = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player);
        BlockHitResult result = mc.level.clip(context);
        return result.getType() == HitResult.Type.MISS;
    }
}
