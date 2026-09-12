package kat.respect.b2.rotation.builder;

import kat.respect.b2.module.Module;
import kat.respect.b2.util.BlockUtils;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationEngine;
import kat.respect.b2.util.RotationUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public class InteractBuilder {

    private static final Minecraft mc = Minecraft.getInstance();

    private final Module requester;
    private BlockPos blockPos;
    private Entity entityTarget;
    private Item useItem;
    private InteractionHand hand = InteractionHand.MAIN_HAND;
    private boolean autoSneak = true;
    private boolean swapBack = false;
    private int swapBackDelay = 0;

    private float speed = 360f;
    private boolean silent = true;
    private Runnable onComplete;

    public InteractBuilder(Module requester) {
        this.requester = requester;
    }

    public InteractBuilder on(BlockPos pos) {
        this.blockPos = pos;
        return this;
    }

    public InteractBuilder on(Entity entity) {
        this.entityTarget = entity;
        return this;
    }

    public InteractBuilder withItem(Item item) {
        this.useItem = item;
        return this;
    }

    public InteractBuilder hand(InteractionHand hand) {
        this.hand = hand;
        return this;
    }

    public InteractBuilder autoSneak(boolean sneak) {
        this.autoSneak = sneak;
        return this;
    }

    public InteractBuilder swapBack(boolean back, int delay) {
        this.swapBack = back;
        this.swapBackDelay = delay;
        return this;
    }

    public InteractBuilder speed(float s) {
        this.speed = s;
        return this;
    }

    public InteractBuilder silent() {
        this.silent = true;
        return this;
    }

    public InteractBuilder silent(boolean s) {
        this.silent = s;
        return this;
    }

    public InteractBuilder camera() {
        this.silent = false;
        return this;
    }

    public InteractBuilder onComplete(Runnable r) {
        this.onComplete = r;
        return this;
    }

    public boolean execute() {
        if (mc.player == null) return false;

        int prevSlot = PacketUtils.getSelectedSlot();
        int targetSlot = useItem != null ? RotationEngine.findItemSlot(useItem) : -1;
        if (targetSlot >= 0 && targetSlot != prevSlot) {
            PacketUtils.setSelectedSlot(targetSlot);
        }

        if (blockPos != null && mc.level != null) {
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(blockPos), Direction.UP, blockPos, false);
            RotationEngine.aim(requester)
                    .to(hit.getLocation())
                    .speed(speed)
                    .silent(silent)
                    .aimType(RotationUtils.AimType.BLATANT)
                    .execute();

            BlockState state = mc.level.getBlockState(blockPos);
            boolean needsSneak = autoSneak && RotationEngine.isInteractableBlock(state) && !mc.player.isShiftKeyDown();

            if (needsSneak) {
                RotationEngine.setSneaking(true);
            }

            BlockUtils.interactWithBlock(hit, true);

            if (needsSneak) {
                RotationEngine.setSneaking(false);
            }
        } else if (entityTarget != null) {
            RotationEngine.aim(requester)
                    .to(entityTarget.position().add(0, entityTarget.getBbHeight() / 2, 0))
                    .speed(speed)
                    .silent(silent)
                    .aimType(RotationUtils.AimType.BLATANT)
                    .execute();

            PacketUtils.sendInteract(entityTarget, hand);
        } else {
            if (mc.gameMode != null) {
                mc.gameMode.useItem(mc.player, hand);
            }
        }

        if (swapBack && targetSlot >= 0 && targetSlot != prevSlot) {
            PacketUtils.setSelectedSlot(prevSlot);
        }

        if (onComplete != null) {
            onComplete.run();
        }
        return true;
    }
}
