package kat.respect.b2.module.modules.combat.crystaloptimizer;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.mode.ModuleMode;
import kat.respect.b2.module.modules.combat.Crystal;
import kat.respect.b2.module.modules.combat.crystal.CrystalHelper;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.monster.MagmaCube;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public class LegitOptimizerMode implements ModuleMode {

    private static final Minecraft mc = Minecraft.getInstance();

    private final NumberSetting legitDelay;
    private final NumberSetting legitReach;
    private final BooleanSetting antiDesync;
    private final BooleanSetting humanize;

    private int cooldownClock = 0;
    private final IntSet pendingBreakIds = new IntOpenHashSet();
    private final Int2IntOpenHashMap pendingAges = new Int2IntOpenHashMap();

    public LegitOptimizerMode(NumberSetting legitDelay, NumberSetting legitReach, BooleanSetting antiDesync, BooleanSetting humanize) {
        this.legitDelay = legitDelay;
        this.legitReach = legitReach;
        this.antiDesync = antiDesync;
        this.humanize = humanize;
    }

    @Override
    public String getName() {
        return "Legit";
    }

    @Override
    public void onEnable(Object module) {
        cooldownClock = 0;
        pendingBreakIds.clear();
        pendingAges.clear();
    }

    @Override
    public void onDisable(Object module) {
        cooldownClock = 0;
        pendingBreakIds.clear();
        pendingAges.clear();
    }

    @Override
    public void onTick(TickEvent event, Object module) {
        if (event.getPhase() != TickEvent.Phase.PRE) return;
        if (mc.player == null || mc.level == null) return;

        if (cooldownClock > 0) {
            cooldownClock--;
        }

        if (!pendingBreakIds.isEmpty()) {
            IntSet toRemove = new IntOpenHashSet();
            for (int id : pendingBreakIds) {
                int age = pendingAges.getOrDefault(id, 0) + 1;
                if (age > 15 || mc.level.getEntity(id) == null) {
                    toRemove.add(id);
                } else {
                    pendingAges.put(id, age);
                }
            }
            for (int id : toRemove) {
                pendingBreakIds.remove(id);
                pendingAges.remove(id);
            }
        }

        Crystal crystalMod = ModuleManager.INSTANCE.getModule(Crystal.class);
        if (crystalMod == null || !crystalMod.isEnabled()) {
            if (mc.options.keyUse.isDown() && mc.player.getMainHandItem().is(Items.END_CRYSTAL)) {
                tickLegit();
            }
        }
    }

    @Override
    public void onPacket(PacketEvent event, Object module) {
        if (mc.player == null || mc.level == null) return;

        if (event.isSend()) {
            if (event.getPacket() instanceof ServerboundAttackPacket attackPacket) {
                pendingBreakIds.add(attackPacket.entityId());
                pendingAges.put(attackPacket.entityId(), 0);
            }
        } else {
            if (event.getPacket() instanceof ClientboundRemoveEntitiesPacket removePacket) {
                for (int id : removePacket.getEntityIds()) {
                    pendingBreakIds.remove(id);
                    pendingAges.remove(id);
                }
            } else if (event.getPacket() instanceof ClientboundExplodePacket) {
                pendingBreakIds.clear();
                pendingAges.clear();
            }
        }
    }

    public void optimizeBreak(Entity entity) {
        if (entity == null) return;
        pendingBreakIds.add(entity.getId());
        pendingAges.put(entity.getId(), 0);
        if (!antiDesync.getValue()) {
            entity.discard();
            entity.setRemoved(Entity.RemovalReason.KILLED);
        }
    }

    public void tickLegit() {
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (mc.player.isUsingItem()) return;

        if (cooldownClock > 0) return;

        HitResult target = mc.hitResult;
        if (target == null) return;

        if (target instanceof EntityHitResult entityHit) {
            Entity entity = entityHit.getEntity();
            if (isBreakable(entity)) {
                if (mc.player.getEyePosition().distanceTo(entityHit.getLocation()) > legitReach.getValue()) {
                    return;
                }
                if (pendingBreakIds.contains(entity.getId())) {
                    return;
                }
                if (CrystalHelper.cantBreakCrystal()) {
                    return;
                }

                mc.gameMode.attack(mc.player, entity);
                mc.player.swing(InteractionHand.MAIN_HAND);
                pendingBreakIds.add(entity.getId());
                pendingAges.put(entity.getId(), 0);

                if (!antiDesync.getValue()) {
                    entity.discard();
                    entity.setRemoved(Entity.RemovalReason.KILLED);
                }

                int jitter = humanize.getValue() ? ThreadLocalRandom.current().nextInt(0, 2) : 0;
                cooldownClock = legitDelay.getValue().intValue() + jitter;
            }
        } else if (target instanceof BlockHitResult blockHit && blockHit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = blockHit.getBlockPos();
            if (isValidBase(pos) && blockHit.getDirection() == Direction.UP) {
                if (mc.player.getEyePosition().distanceTo(blockHit.getLocation()) > legitReach.getValue()) {
                    return;
                }
                if (!canPlaceCrystalLegit(pos)) {
                    return;
                }

                if (mc.player.getMainHandItem().is(Items.END_CRYSTAL)) {
                    if (mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, blockHit).consumesAction()) {
                        mc.player.swing(InteractionHand.MAIN_HAND);
                        int jitter = humanize.getValue() ? ThreadLocalRandom.current().nextInt(0, 2) : 0;
                        cooldownClock = legitDelay.getValue().intValue() + jitter;
                    }
                }
            }
        }
    }

    private boolean isBreakable(Entity entity) {
        return entity instanceof EndCrystal || entity instanceof Slime || entity instanceof MagmaCube;
    }

    private boolean isValidBase(BlockPos pos) {
        return mc.level.getBlockState(pos).is(Blocks.OBSIDIAN) || mc.level.getBlockState(pos).is(Blocks.BEDROCK);
    }

    private boolean canPlaceCrystalLegit(BlockPos pos) {
        if (mc.level == null) return false;
        BlockPos up = pos.above();
        if (!mc.level.getBlockState(up).isAir()) return false;

        List<Entity> entities = mc.level.getEntities(
                null,
                new AABB(up.getX(), up.getY(), up.getZ(), up.getX() + 1.0, up.getY() + 2.0, up.getZ() + 1.0)
        );

        for (Entity e : entities) {
            if (e.isAlive()) {
                if (antiDesync.getValue()) {
                    return false;
                }
                if (!pendingBreakIds.contains(e.getId())) {
                    return false;
                }
            }
        }

        return true;
    }
}
