package kat.respect.b2.module.modules.combat.safeanchor;

import kat.respect.b2.module.modules.combat.SafeAnchor;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

public class ManualAssistMode {

    private static final Minecraft mc = Minecraft.getInstance();

    private final SafeAnchor parent;
    private BlockPos targetAnchor = null;
    private int stepDelay = 0;
    private boolean shieldedThisCycle = false;

    public ManualAssistMode(SafeAnchor parent) {
        this.parent = parent;
    }

    public void reset() {
        targetAnchor = null;
        stepDelay = 0;
        shieldedThisCycle = false;
        parent.setActive(false);
        parent.setTargetAnchorPos(null);
    }

    public void handleManualMode() {
        if (!isManualActivatePressed()) {
            reset();
            return;
        }

        if (isPlayerBusy()) {
            return;
        }

        if (parent.getFinishCooldown() > 0) {
            parent.setFinishCooldown(parent.getFinishCooldown() - 1);
            return;
        }

        if (parent.getManualClick().getValue()) {
            mc.options.keyUse.setDown(false);
            mc.options.keyUse.consumeClick();
        }

        // 1. Resolve current target anchor
        BlockPos currentTarget = resolveTargetAnchor();

        // 2. If no anchor in crosshair or cache, try placing one
        if (currentTarget == null) {
            handleAnchorPlacement();
            return;
        }

        // 3. Anchor is present: handle charging, shielding, and detonating
        targetAnchor = currentTarget;
        parent.setActive(true);
        parent.setTargetAnchorPos(targetAnchor);

        handleAnchorCycle(targetAnchor);
    }

    private BlockPos resolveTargetAnchor() {
        // Direct crosshair hit on anchor takes priority
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos hitPos = hit.getBlockPos();
            if (mc.level != null && mc.level.getBlockState(hitPos).is(Blocks.RESPAWN_ANCHOR)) {
                if (mc.player != null && mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(hitPos)) <= parent.getRange().getValue()) {
                    return hitPos;
                }
            }
        }

        // Cached anchor if still valid and within range
        if (targetAnchor != null && mc.level != null && mc.player != null) {
            if (mc.level.getBlockState(targetAnchor).is(Blocks.RESPAWN_ANCHOR)) {
                if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(targetAnchor)) <= parent.getRange().getValue()) {
                    return targetAnchor;
                }
            }
        }

        return null;
    }

    private void handleAnchorPlacement() {
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }

        BlockPos hitPos = hit.getBlockPos();
        BlockState hitState = mc.level.getBlockState(hitPos);
        if (hit.getDirection() == Direction.DOWN) return;

        BlockPos placePos = hitState.canBeReplaced() ? hitPos : hitPos.relative(hit.getDirection());
        if (!SafeAnchorProtection.isReplaceable(placePos)) return;
        if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(placePos)) > parent.getRange().getValue()) return;
        if (!SafeAnchorProtection.hasItem(Items.RESPAWN_ANCHOR)) return;

        parent.setActive(true);

        // Swap to respawn anchor
        if (!mc.player.getMainHandItem().is(Items.RESPAWN_ANCHOR)) {
            if (stepDelay < parent.getPlaceDelay().getValue().intValue()) {
                stepDelay++;
                return;
            }
            stepDelay = 0;
            if (!SafeAnchorProtection.swapTo(Items.RESPAWN_ANCHOR)) return;
        }

        // Place the anchor
        if (parent.getManualClick().getValue()) {
            if (stepDelay < parent.getPlaceDelay().getValue().intValue()) {
                stepDelay++;
                return;
            }
            stepDelay = 0;

            BlockHitResult placementHit = SafeAnchorProtection.findPlacementSide(placePos, null);
            if (placementHit == null) placementHit = hit;

            if (mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, placementHit).consumesAction()) {
                mc.player.swing(InteractionHand.MAIN_HAND);
                targetAnchor = placePos;
                parent.setTargetAnchorPos(placePos);
                shieldedThisCycle = false;
            }
        } else {
            targetAnchor = placePos;
            parent.setTargetAnchorPos(placePos);
            shieldedThisCycle = false;
        }
    }

    private void handleAnchorCycle(BlockPos anchorPos) {
        if (mc.level == null || mc.player == null) return;

        BlockState state = mc.level.getBlockState(anchorPos);
        if (!state.is(Blocks.RESPAWN_ANCHOR)) {
            reset();
            return;
        }

        int charges = state.getValue(RespawnAnchorBlock.CHARGE);

        // --- STEP A: CHARGE ANCHOR WITH GLOWSTONE ---
        if (charges == 0) {
            shieldedThisCycle = false;
            if (!SafeAnchorProtection.hasItem(Items.GLOWSTONE)) return;

            if (!mc.player.getMainHandItem().is(Items.GLOWSTONE)) {
                if (stepDelay < parent.getGlowstoneDelay().getValue().intValue()) {
                    stepDelay++;
                    return;
                }
                stepDelay = 0;
                if (!SafeAnchorProtection.swapTo(Items.GLOWSTONE)) return;
            }

            if (parent.getManualClick().getValue()) {
                if (stepDelay < parent.getGlowstoneDelay().getValue().intValue()) {
                    stepDelay++;
                    return;
                }
                stepDelay = 0;

                BlockHitResult hit = SafeAnchorProtection.getBestBlockHitResult(anchorPos);
                if (hit != null) {
                    boolean wasSneaking = mc.player.isShiftKeyDown();
                    if (wasSneaking) mc.player.setShiftKeyDown(false);
                    try {
                        if (mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit).consumesAction()) {
                            mc.player.swing(InteractionHand.MAIN_HAND);
                        }
                    } finally {
                        if (wasSneaking) mc.player.setShiftKeyDown(true);
                    }
                }
            }
            return;
        }

        // --- STEP B: CHECK FOR VALUABLE LOOT ---
        if (parent.getCheckLoot().getValue() && SafeAnchorProtection.hasLootNearby(anchorPos)) {
            return;
        }

        // --- STEP C: PLACE SELF-PROTECTION SHIELD (ONCE PER CYCLE) ---
        if (parent.getProtectSelf().getValue() && !shieldedThisCycle) {
            BlockPos protectionPos = SafeAnchorProtection.computeProtectionPos(anchorPos, parent.getRange().getValue());
            if (protectionPos != null && SafeAnchorProtection.isReplaceable(protectionPos) && SafeAnchorProtection.hasItem(Items.GLOWSTONE)) {
                if (!mc.player.getMainHandItem().is(Items.GLOWSTONE)) {
                    if (stepDelay < parent.getShieldDelay().getValue().intValue()) {
                        stepDelay++;
                        return;
                    }
                    stepDelay = 0;
                    if (!SafeAnchorProtection.swapTo(Items.GLOWSTONE)) return;
                }

                BlockHitResult shieldHit = SafeAnchorProtection.findPlacementSide(protectionPos, anchorPos);
                if (shieldHit != null) {
                    if (stepDelay < parent.getShieldDelay().getValue().intValue()) {
                        stepDelay++;
                        return;
                    }
                    stepDelay = 0;

                    boolean wasSneaking = mc.player.isShiftKeyDown();
                    if (!wasSneaking) mc.player.setShiftKeyDown(true);
                    try {
                        PacketUtils.placeBlock(shieldHit, InteractionHand.MAIN_HAND);
                    } finally {
                        if (!wasSneaking) mc.player.setShiftKeyDown(false);
                    }

                    shieldedThisCycle = true;
                    return;
                }
            }
            shieldedThisCycle = true;
        }

        // --- STEP D: SWAP TO SAFE / TOTEM SLOT ---
        int safeSlot = SafeAnchorProtection.findSafeSlotForExplode(parent.getTotemSlot().getValue().intValue() - 1);
        ItemStack held = mc.player.getMainHandItem();
        if (held.is(Items.GLOWSTONE) || held.is(Items.RESPAWN_ANCHOR) || PacketUtils.getSelectedSlot() != safeSlot) {
            if (stepDelay < parent.getTotemDelay().getValue().intValue()) {
                stepDelay++;
                return;
            }
            stepDelay = 0;
            PacketUtils.setSelectedSlot(safeSlot);
            if (!parent.getManualClick().getValue()) {
                return;
            }
        }

        // --- STEP E: DETONATE ANCHOR ---
        if (parent.getManualClick().getValue()) {
            if (stepDelay < parent.getExplodeDelay().getValue().intValue()) {
                stepDelay++;
                return;
            }
            stepDelay = 0;

            BlockHitResult bestHit = SafeAnchorProtection.getBestBlockHitResult(anchorPos);
            if (bestHit != null) {
                if (mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, bestHit).consumesAction()) {
                    mc.player.swing(InteractionHand.MAIN_HAND);
                }
            }

            parent.setFinishCooldown(parent.getExplodeDelay().getValue().intValue() + 1);
            reset();
        }
    }

    private boolean isManualActivatePressed() {
        int bind = parent.getManualActivateKey().getValue();
        if (bind == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            return mc.options.keyUse.isDown() || PacketUtils.isKeyPressed(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        }
        if (bind == GLFW.GLFW_KEY_UNKNOWN) {
            return mc.options.keyUse.isDown();
        }
        return PacketUtils.isKeyPressed(bind) || mc.options.keyUse.isDown();
    }

    private boolean isPlayerBusy() {
        if (mc.player == null) return true;
        if (mc.player.isUsingItem()) {
            ItemStack usingItem = mc.player.getUseItem();
            Item item = usingItem.getItem();
            if (item instanceof ShieldItem
                    || item instanceof BowItem
                    || item instanceof CrossbowItem
                    || usingItem.has(DataComponents.FOOD)) {
                return true;
            }
        }
        return false;
    }
}
