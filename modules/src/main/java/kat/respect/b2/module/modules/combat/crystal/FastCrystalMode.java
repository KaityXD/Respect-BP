package kat.respect.b2.module.modules.combat.crystal;

import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.combat.Crystal;
import kat.respect.b2.module.modules.combat.CrystalOptimizer;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.monster.MagmaCube;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.ThreadLocalRandom;

public class FastCrystalMode {

    private static final Minecraft mc = Minecraft.getInstance();

    private final Crystal parent;

    public FastCrystalMode(Crystal parent) {
        this.parent = parent;
    }

    public void doFastLogic(boolean activeOverride, HitResult target, int randomInt, boolean dontPlace, boolean dontBreak) {
        CrystalOptimizer optimizer = ModuleManager.INSTANCE.getModule(CrystalOptimizer.class);
        if (optimizer != null && optimizer.isEnabled()) {
            if (optimizer.isLoopMode()) {
                optimizer.tickLoop();
                return;
            } else if (optimizer.isLegitMode()) {
                optimizer.tickLegit();
                return;
            }
        }

        if (target == null) return;

        if (target instanceof BlockHitResult hit) {
            if (hit.getType() == HitResult.Type.BLOCK) {
                BlockPos pos = hit.getBlockPos();
                boolean isObsidian = mc.level.getBlockState(pos).is(Blocks.OBSIDIAN);
                boolean isBedrock = mc.level.getBlockState(pos).is(Blocks.BEDROCK);

                if (isObsidian || isBedrock) {
                    boolean isLeftPressed = PacketUtils.isKeyPressed(GLFW.GLFW_MOUSE_BUTTON_LEFT) || mc.options.keyAttack.isDown();
                    boolean isRightPressed = PacketUtils.isKeyPressed(GLFW.GLFW_MOUSE_BUTTON_RIGHT) || mc.options.keyUse.isDown();
                    boolean isActivatePressed = KeyUtils.isKeyPressed(parent.getActivateKey().getValue()) || activeOverride;

                    Entity existingCrystal = CrystalHelper.getCrystalOnBlock(pos);
                    if (existingCrystal != null) {
                        if (CrystalHelper.isLookingAtEntityHitbox(existingCrystal)) {
                            if ((isLeftPressed || isRightPressed || isActivatePressed) && !dontBreak && randomInt <= parent.getBreakChance().getValue().intValue()) {
                                breakCrystalEntity(existingCrystal);
                                parent.setBreakClock(parent.getBreakDelay().getValue().intValue());
                            }
                        }
                    } else if ((isRightPressed || isActivatePressed) && !dontPlace && randomInt <= parent.getPlaceChance().getValue().intValue()) {
                        if (CrystalHelper.canPlaceCrystal(pos)) {
                            placeBlock(hit);
                            if (parent.getFakePunch().getValue() && randomInt <= parent.getParticleChance().getValue().intValue()) {
                                if (hit.getDirection() == Direction.UP) {
                                    mc.player.swing(InteractionHand.MAIN_HAND);
                                }
                            }
                            parent.setPlaceClock(parent.getPlaceDelay().getValue().intValue());
                        }
                    }
                }

                if (parent.getFakePunch().getValue()) {
                    if (!dontBreak && randomInt <= parent.getBreakChance().getValue().intValue()) {
                        if (!isObsidian && !isBedrock) {
                            mc.gameMode.startDestroyBlock(pos, hit.getDirection());
                            mc.player.swing(InteractionHand.MAIN_HAND);
                            mc.gameMode.continueDestroyBlock(pos, hit.getDirection());
                            parent.setBreakClock(parent.getBreakDelay().getValue().intValue());
                        }
                    }
                }
            }

            if (hit.getType() == HitResult.Type.MISS && parent.getFakePunch().getValue()) {
                if (!dontBreak && randomInt <= parent.getBreakChance().getValue().intValue()) {
                    mc.player.swing(InteractionHand.MAIN_HAND);
                    parent.setBreakClock(parent.getBreakDelay().getValue().intValue());
                }
            }
        }

        randomInt = ThreadLocalRandom.current().nextInt(1, 101);

        if (target instanceof EntityHitResult entityHit) {
            if (!dontBreak && randomInt <= parent.getBreakChance().getValue().intValue()) {
                Entity entity = entityHit.getEntity();
                boolean validEntity = entity instanceof EndCrystal || entity instanceof Slime || entity instanceof MagmaCube;
                if (!validEntity) return;

                breakCrystalEntity(entity);
                parent.setBreakClock(parent.getBreakDelay().getValue().intValue());
            }
        }
    }

    public void breakCrystalEntity(Entity entity) {
        if (entity == null || !entity.isAlive() || mc.player == null) return;

        int prevSlot = mc.player.getInventory().getSelectedSlot();
        if (parent.getAntiWeakness().getValue() && CrystalHelper.cantBreakCrystal()) {
            CrystalHelper.selectSword();
        }

        if (parent.getClickSimulation().getValue()) {
            KeyUtils.simulateClick(mc.options.keyAttack);
        }

        hitEntity(entity);

        CrystalOptimizer optimizer = ModuleManager.INSTANCE.getModule(CrystalOptimizer.class);
        if (optimizer != null && optimizer.isEnabled()) {
            optimizer.optimizeBreak(entity);
        }

        if (parent.getAntiWeakness().getValue()) {
            mc.player.getInventory().setSelectedSlot(prevSlot);
        }
    }

    private void placeBlock(BlockHitResult hit) {
        PacketUtils.placeBlock(hit);
    }

    private void hitEntity(Entity entity) {
        PacketUtils.attackEntity(entity);
    }
}
