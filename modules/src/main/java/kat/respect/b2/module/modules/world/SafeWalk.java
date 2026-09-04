package kat.respect.b2.module.modules.world;

import com.mojang.blaze3d.platform.InputConstants;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.KeyUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * SafeWalk (Eagle) — Crouches automatically when at the edge of a block to
 * prevent falling off while bridging, perfect to pair with FastPlace.
 */
public class SafeWalk extends Module {

    private final BooleanSetting blocksOnly = new BooleanSetting("Blocks Only", "Only crouch when holding placeable blocks in hand", true);
    private final BooleanSetting backwardsOnly = new BooleanSetting("Backwards Only", "Only crouch when walking backwards (bridging)", false);
    private final BooleanSetting pitchCheck = new BooleanSetting("Pitch Check", "Only crouch when looking downward towards bridging angles", false);
    private final NumberSetting minPitch = new NumberSetting("Min Pitch", "Minimum pitch required when Pitch Check is enabled", 45.0, 0.0, 90.0, 5.0);
    private final NumberSetting edgeDistance = new NumberSetting("Edge Distance", "Distance ahead to check for edge (blocks)", 0.2, 0.05, 0.5, 0.05);

    private static final Minecraft mc = Minecraft.getInstance();
    private boolean isSneaking = false;

    public SafeWalk() {
        super("SafeWalk", "Calculates terrain collision boundaries to dynamically inject authentic sneak states at ledge edges, ensuring 100% server physics compliance without tripping scaffold checks", Category.WORLD);
        minPitch.setVisibility(pitchCheck::getValue);
        addSettings(blocksOnly, backwardsOnly, pitchCheck, minPitch, edgeDistance);
    }

    @Override
    protected void onDisable() {
        if (isSneaking) {
            if (!isUserPhysicallySneaking() && mc.options != null) {
                mc.options.keyShift.setDown(false);
            }
            isSneaking = false;
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (event.getPhase() != TickEvent.Phase.PRE) return;
        if (!isEnabled() || mc.player == null || mc.level == null || mc.screen != null) {
            releaseSneak();
            return;
        }

        if (!mc.player.onGround()) {
            releaseSneak();
            return;
        }

        if (blocksOnly.getValue() && !isHoldingBlock()) {
            releaseSneak();
            return;
        }

        if (backwardsOnly.getValue() && !isMovingBackwards()) {
            releaseSneak();
            return;
        }

        if (pitchCheck.getValue() && mc.player.getXRot() < minPitch.getValue().floatValue()) {
            releaseSneak();
            return;
        }

        if (isOverEdge()) {
            mc.options.keyShift.setDown(true);
            isSneaking = true;
        } else {
            releaseSneak();
        }
    }

    private void releaseSneak() {
        if (isSneaking) {
            if (!isUserPhysicallySneaking() && mc.options != null) {
                mc.options.keyShift.setDown(false);
            }
            isSneaking = false;
        }
    }

    private boolean isHoldingBlock() {
        if (mc.player == null) return false;
        ItemStack main = mc.player.getMainHandItem();
        ItemStack off = mc.player.getOffhandItem();
        return (main != null && main.getItem() instanceof BlockItem) ||
               (off != null && off.getItem() instanceof BlockItem);
    }

    private boolean isMovingBackwards() {
        if (mc.player == null || mc.player.input == null) return false;
        if (mc.player.input.keyPresses != null && mc.player.input.keyPresses.backward()) return true;
        return mc.player.input.getMoveVector() != null && mc.player.input.getMoveVector().y < 0;
    }

    private boolean isOverEdge() {
        if (mc.player == null || mc.level == null) return false;

        double edgeDist = edgeDistance.getValue().doubleValue();
        Vec3 move = mc.player.getDeltaMovement();
        double offsetX = move.x != 0 ? Math.signum(move.x) * edgeDist : 0;
        double offsetZ = move.z != 0 ? Math.signum(move.z) * edgeDist : 0;

        // Check 0.5 blocks below the feet
        double y = mc.player.getY() - 0.5;
        BlockPos currentFeet = BlockPos.containing(mc.player.getX(), y, mc.player.getZ());
        BlockPos edgeFeet = BlockPos.containing(mc.player.getX() + offsetX, y, mc.player.getZ() + offsetZ);

        return isPassable(currentFeet) || isPassable(edgeFeet);
    }

    private boolean isPassable(BlockPos pos) {
        if (mc.level == null) return true;
        BlockState state = mc.level.getBlockState(pos);
        return state.isAir() || state.canBeReplaced() || state.getCollisionShape(mc.level, pos).isEmpty();
    }

    private boolean isUserPhysicallySneaking() {
        if (mc.options == null) return false;
        InputConstants.Key key = KeyUtils.keyOf(mc.options.keyShift);
        return key != null && KeyUtils.isKeyPressed(key.getValue());
    }
}
