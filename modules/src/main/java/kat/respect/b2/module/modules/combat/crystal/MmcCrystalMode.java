package kat.respect.b2.module.modules.combat.crystal;

import kat.respect.b2.module.modules.combat.Crystal;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.monster.MagmaCube;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.ThreadLocalRandom;

public class MmcCrystalMode {

    public enum MmcPhase { IDLE, WANT_PLACE, WAIT_PLACE, WANT_BREAK, WAIT_BREAK }

    private static final Minecraft mc = Minecraft.getInstance();

    private final Crystal parent;

    private MmcPhase mmcPhase = MmcPhase.IDLE;
    private int mmcWaitTicks = 0;
    private BlockPos mmcBasePos = null;
    private Entity mmcCrystal = null;

    public MmcCrystalMode(Crystal parent) {
        this.parent = parent;
    }

    public void reset() {
        mmcPhase = MmcPhase.IDLE;
        mmcWaitTicks = 0;
        mmcBasePos = null;
        mmcCrystal = null;
    }

    public void doMmcLogic() {
        if (!resolveMmcTarget()) return;

        Entity crystal = mmcCrystal;
        int randomInt = ThreadLocalRandom.current().nextInt(1, 101);

        switch (mmcPhase) {
            case IDLE, WANT_PLACE -> {
                if (crystal != null && crystal.isAlive()) {
                    mmcPhase = MmcPhase.WANT_BREAK;
                    return;
                }
                if (randomInt > parent.getPlaceChance().getValue().intValue()) return;
                if (parent.getPlaceClock() > 0) {
                    parent.setPlaceClock(parent.getPlaceClock() - 1);
                    return;
                }
                if (isCrystalDyingUnderCrosshair()) {
                    PacketUtils.placeBlock(new BlockHitResult(
                            Vec3.atCenterOf(mmcBasePos), Direction.UP, mmcBasePos, false
                    ));
                } else {
                    if (!CrystalHelper.canPlaceCrystal(mmcBasePos)) return;

                    if (!(mc.hitResult instanceof BlockHitResult bh)
                            || !bh.getBlockPos().equals(mmcBasePos)) {
                        return;
                    }

                    KeyUtils.simulateClick(mc.options.keyUse);
                }
                parent.setPlaceClock(parent.getPlaceDelay().getValue().intValue());
                mmcPhase = MmcPhase.WAIT_PLACE;

                mmcWaitTicks = Math.max(3, CrystalHelper.getPingTicks() + 2) + ThreadLocalRandom.current().nextInt(0, 2);
            }
            case WAIT_PLACE -> {
                if (crystal != null && crystal.isAlive()) {
                    mmcPhase = MmcPhase.WANT_BREAK;
                    return;
                }
                if (mmcWaitTicks > 0) {
                    mmcWaitTicks--;
                    return;
                }
                mmcPhase = MmcPhase.WANT_PLACE;
            }
            case WANT_BREAK -> {
                if (crystal == null || !crystal.isAlive()) {
                    mmcPhase = MmcPhase.WANT_PLACE;
                    return;
                }
                if (!CrystalHelper.hasLineOfSight(crystal)) return;
                if (mc.player.distanceToSqr(crystal) > 6.5 * 6.5) return;
                if (randomInt > parent.getBreakChance().getValue().intValue()) return;
                if (parent.getBreakClock() > 0) {
                    parent.setBreakClock(parent.getBreakClock() - 1);
                    return;
                }
                if (mc.hitResult instanceof EntityHitResult eh && eh.getEntity() == crystal) {
                    KeyUtils.simulateClick(mc.options.keyAttack);
                } else {
                    PacketUtils.attackEntity(crystal);
                }
                parent.setBreakClock(parent.getBreakDelay().getValue().intValue());
                mmcPhase = MmcPhase.WAIT_BREAK;
                mmcWaitTicks = Math.max(2, CrystalHelper.getPingTicks()) + ThreadLocalRandom.current().nextInt(0, 2);
            }
            case WAIT_BREAK -> {
                if (mmcWaitTicks > 0) {
                    mmcWaitTicks--;
                    return;
                }
                mmcPhase = MmcPhase.WANT_PLACE;
            }
        }
    }

    private boolean isCrystalDyingUnderCrosshair() {
        if (!(mc.hitResult instanceof EntityHitResult entityHit)) return false;
        Entity entity = entityHit.getEntity();
        if (!(entity instanceof EndCrystal || entity instanceof Slime || entity instanceof MagmaCube)) return false;
        if (entity.isAlive()) return false;
        return entity.blockPosition().below().equals(mmcBasePos);
    }

    private boolean resolveMmcTarget() {
        HitResult target = mc.hitResult;
        if (target instanceof EntityHitResult entityHit) {
            Entity entity = entityHit.getEntity();
            if (!(entity instanceof EndCrystal || entity instanceof Slime || entity instanceof MagmaCube)) {
                return resetMmcTarget();
            }
            BlockPos pos = entity.blockPosition().below();
            if (!isValidMmcBase(pos)) {
                return resetMmcTarget();
            }
            mmcBasePos = pos;
            mmcCrystal = entity;
            return true;
        }
        if (target instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = hit.getBlockPos();
            if (!isValidMmcBase(pos)) {
                return resetMmcTarget();
            }
            mmcBasePos = pos;
            mmcCrystal = CrystalHelper.getCrystalOnBlock(pos);
            return true;
        }
        return resetMmcTarget();
    }

    private boolean isValidMmcBase(BlockPos pos) {
        if (mc.level == null) return false;
        return mc.level.getBlockState(pos).is(Blocks.OBSIDIAN)
                || mc.level.getBlockState(pos).is(Blocks.BEDROCK);
    }

    private boolean resetMmcTarget() {
        mmcBasePos = null;
        mmcCrystal = null;
        mmcPhase = MmcPhase.IDLE;
        mmcWaitTicks = 0;
        return false;
    }
}
