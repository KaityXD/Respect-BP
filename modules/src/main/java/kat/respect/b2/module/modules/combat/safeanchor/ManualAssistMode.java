package kat.respect.b2.module.modules.combat.safeanchor;

import kat.respect.b2.module.modules.combat.SafeAnchor;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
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
    private BlockPos manualTargetAnchor = null;
    private int manualStepDelay = 0;

    public ManualAssistMode(SafeAnchor parent) {
        this.parent = parent;
    }

    public void reset() {
        manualTargetAnchor = null;
        manualStepDelay = 0;
    }

    public void handleManualMode() {
        if (!isManualActivatePressed()) {
            manualTargetAnchor = null;
            manualStepDelay = 0;
            parent.setActive(false);
            return;
        }

        if (isPlayerBusy()) {
            return;
        }

        if (parent.getFinishCooldown() > 0) {
            parent.setFinishCooldown(parent.getFinishCooldown() - 1);
            return;
        }

        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }

        BlockPos hitPos = hit.getBlockPos();
        Vec3 eyePos = mc.player.getEyePosition();
        if (eyePos.distanceTo(hit.getLocation()) > parent.getRange().getValue()) {
            return;
        }

        BlockState hitState = mc.level.getBlockState(hitPos);

        if (hitState.is(Blocks.RESPAWN_ANCHOR)) {
            parent.setActive(true);
            handleManualAnchorInteraction(hitPos, hit);
            return;
        }

        handleManualPlacement(hitPos, hit, hitState);
    }

    private void handleManualPlacement(BlockPos hitPos, BlockHitResult hit, BlockState hitState) {
        if (!SafeAnchorProtection.hasItem(Items.RESPAWN_ANCHOR)) return;

        if (hit.getDirection() == Direction.DOWN || mc.player.getXRot() < -20.0f) {
            return;
        }

        BlockPos placePos = hitState.canBeReplaced() ? hitPos : hitPos.relative(hit.getDirection());
        if (!SafeAnchorProtection.isReplaceable(placePos)) return;
        if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(placePos)) > parent.getRange().getValue()) return;

        if (SafeAnchorProtection.findPlacementSide(placePos, null) == null && !hitState.isSolid()) return;

        parent.setActive(true);

        if (!mc.player.getMainHandItem().is(Items.RESPAWN_ANCHOR)) {
            if (manualStepDelay < parent.getPlaceDelay().getValue().intValue()) {
                manualStepDelay++;
                return;
            }
            manualStepDelay = 0;
            if (!SafeAnchorProtection.swapTo(Items.RESPAWN_ANCHOR)) return;
        }

        if (parent.getManualClick().getValue()) {
            if (manualStepDelay < parent.getPlaceDelay().getValue().intValue()) {
                manualStepDelay++;
                return;
            }
            manualStepDelay = 0;
            if (mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit).consumesAction()) {
                mc.player.swing(InteractionHand.MAIN_HAND);
                manualTargetAnchor = placePos;
                parent.setTargetAnchorPos(placePos);
            }
        } else {
            manualTargetAnchor = placePos;
            parent.setTargetAnchorPos(placePos);
        }
    }

    private void handleManualAnchorInteraction(BlockPos anchorPos, BlockHitResult hit) {
        manualTargetAnchor = anchorPos;
        parent.setTargetAnchorPos(anchorPos);
        int charges = mc.level.getBlockState(anchorPos).getValue(RespawnAnchorBlock.CHARGE);

        if (charges == 0) {
            if (!SafeAnchorProtection.hasItem(Items.GLOWSTONE)) return;

            if (!mc.player.getMainHandItem().is(Items.GLOWSTONE)) {
                if (manualStepDelay < parent.getGlowstoneDelay().getValue().intValue()) {
                    manualStepDelay++;
                    return;
                }
                manualStepDelay = 0;
                if (!SafeAnchorProtection.swapTo(Items.GLOWSTONE)) return;
            }

            if (parent.getManualClick().getValue()) {
                if (manualStepDelay < parent.getGlowstoneDelay().getValue().intValue()) {
                    manualStepDelay++;
                    return;
                }
                manualStepDelay = 0;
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
            return;
        }

        if (parent.getCheckLoot().getValue() && SafeAnchorProtection.hasLootNearby(anchorPos)) {
            return;
        }

        if (parent.getProtectSelf().getValue()) {
            BlockPos protectionBlockPos = SafeAnchorProtection.computeProtectionPos(anchorPos, parent.getRange().getValue());
            if (protectionBlockPos != null && SafeAnchorProtection.isReplaceable(protectionBlockPos)) {
                if (SafeAnchorProtection.hasItem(Items.GLOWSTONE)) {
                    if (!mc.player.getMainHandItem().is(Items.GLOWSTONE)) {
                        if (manualStepDelay < parent.getShieldDelay().getValue().intValue()) {
                            manualStepDelay++;
                            return;
                        }
                        manualStepDelay = 0;
                        if (!SafeAnchorProtection.swapTo(Items.GLOWSTONE)) return;
                    }

                    BlockHitResult shieldHit = SafeAnchorProtection.findPlacementSide(protectionBlockPos, anchorPos);
                    if (shieldHit != null) {
                        if (manualStepDelay < parent.getShieldDelay().getValue().intValue()) {
                            manualStepDelay++;
                            return;
                        }
                        manualStepDelay = 0;

                        Vec3 eyePos = mc.player.getEyePosition();
                        Vec3 hitLoc = shieldHit.getLocation();
                        Vec3 diff = hitLoc.subtract(eyePos);
                        double hDist = Math.sqrt(diff.x * diff.x + diff.z * diff.z);
                        float yaw = (float) (Mth.atan2(diff.z, diff.x) * (180.0 / Math.PI)) - 90.0f;
                        float pitch = (float) -(Mth.atan2(diff.y, hDist) * (180.0 / Math.PI));
                        RotationHandler.setSilent(yaw, pitch, 10.0f, RotationHandler.PRIORITY_HIGHEST);

                        boolean wasSneaking = mc.player.isShiftKeyDown();
                        if (!wasSneaking) mc.player.setShiftKeyDown(true);
                        try {
                            PacketUtils.placeBlock(shieldHit, InteractionHand.MAIN_HAND);
                        } finally {
                            if (!wasSneaking) mc.player.setShiftKeyDown(false);
                        }
                        return;
                    }
                }
            }
        }

        int safeSlot = SafeAnchorProtection.findSafeSlotForExplode(parent.getTotemSlot().getValue().intValue() - 1);
        ItemStack held = mc.player.getMainHandItem();
        if (held.is(Items.GLOWSTONE) || held.is(Items.RESPAWN_ANCHOR) || PacketUtils.getSelectedSlot() != safeSlot) {
            if (manualStepDelay < parent.getTotemDelay().getValue().intValue()) {
                manualStepDelay++;
                return;
            }
            manualStepDelay = 0;
            PacketUtils.setSelectedSlot(safeSlot);
            if (!parent.getManualClick().getValue()) {
                return;
            }
        }

        if (parent.getManualClick().getValue()) {
            if (manualStepDelay < parent.getExplodeDelay().getValue().intValue()) {
                manualStepDelay++;
                return;
            }
            manualStepDelay = 0;
            if (mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit).consumesAction()) {
                mc.player.swing(InteractionHand.MAIN_HAND);
            }
            if (mc.level != null) {
                mc.level.setBlock(anchorPos, mc.level.getFluidState(anchorPos).createLegacyBlock(), 0);
            }
            parent.setFinishCooldown(parent.getExplodeDelay().getValue().intValue() + 1);
            manualTargetAnchor = null;
            parent.setTargetAnchorPos(null);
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
