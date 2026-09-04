package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.AttackEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.RaytraceUtil;
import kat.respect.b2.util.Rotation;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 1:1 port of Vape's Reach. Two modes (Advanced = re-arm after each hit with a
 * 10-tick cooldown while tracing the same target; Normal = per-frame chance roll),
 * a misplace mode that pulls players toward you (perpendicular to the angle, min
 * slider - 3.0 blocks) instead of extending range, plus vertical check /
 * only-while-sprinting / disable-in-water gates. The reach value is consumed by
 * ReachMixin which redirects LocalPlayer.entityInteractionRange().
 */
public class Reach extends Module implements kat.respect.b2.bridge.ReachBridge.Hook {

    public enum ChanceMode { ADVANCED, NORMAL }

    private final RangeSetting range = new RangeSetting("Range", 3.0, 4.0, 3.0, 3.1, 0.01);
    private final NumberSetting chance = new NumberSetting("Chance", "The chance of reach taking effect when hitting an opponent", 50.0, 0.0, 100.0, 1.0);
    private final EnumSetting<ChanceMode> chanceMode = new EnumSetting<>("Chance Mode", "Reach activation mode", ChanceMode.ADVANCED);
    private final BooleanSetting misplace = new BooleanSetting("Misplace", "Pulls players towards you rather than giving you extra reach distance. Uses the minimum slider value", false);
    private final BooleanSetting disadvantage = new BooleanSetting("Disadvantage", "Moves misplaced players in the opposite direction. Useful for framing other players", false);
    private final BooleanSetting verticalCheck = new BooleanSetting("Vertical Check", "Prevents hitting players which are y0.2 above or below you for more legitimate use", false);
    private final BooleanSetting onlyWhileSprinting = new BooleanSetting("Only While Sprinting", "Only give extra reach while sprinting", false);
    private final BooleanSetting disableInWater = new BooleanSetting("Disable In Water", "Won't give any extra reach while standing in water", false);

    private static final Minecraft mc = Minecraft.getInstance();

    private int hitCooldown = 0;
    private boolean reachActive = false;
    private Entity lastTarget;
    private final Map<Integer, EntityPositionState> entityStates = new HashMap<>();

    public Reach() {
        super("Reach", "Extends server-validated hit distance using probability-based packet reach expansion and misplace positioning algorithms to circumvent server-side box raycast checks", Category.COMBAT);
        disadvantage.setVisibility(() -> misplace.getValue());
        addSettings(range, chance, chanceMode, misplace, disadvantage, verticalCheck, onlyWhileSprinting, disableInWater);
        kat.respect.b2.bridge.ReachBridge.register(this);
    }

    @Override
    protected void onEnable() {
        entityStates.clear();
        reachActive = false;
        lastTarget = null;
    }

    @Override
    protected void onDisable() {
        restorePositions(true);
        entityStates.clear();
        reachActive = false;
        lastTarget = null;
    }

    /** Vape's onPostAttack: the reach re-arms after each hit (advanced mode) or not at all (normal). */
    @EventHandler
    public void onAttack(AttackEvent event) {
        if (mc.getConnection() != null && chanceMode.getValue() != ChanceMode.ADVANCED) {
            return;
        }
        reachActive = false;
    }

    @EventHandler
    public void onTickPre(TickEvent event) {
        if (!event.isPre() || mc.player == null) return;
        if (chanceMode.getValue() == ChanceMode.ADVANCED) {
            updateTarget();
        }
        // Frame wrap (b2 render tick is between tick POST and the next PRE):
        // restore the actual positions at the start of the tick, re-misplace at POST.
        restorePositions(true);
    }

    @EventHandler
    public void onTickPost(TickEvent event) {
        if (event.isPre() || !misplace.getValue() || mc.player == null) return;
        updateMisplacedPositions();
        applyMisplace();
    }

    private boolean shouldExtendReach() {
        if (mc.getConnection() == null) {
            return chanceMode.getValue() == ChanceMode.ADVANCED;
        }
        if (chanceMode.getValue() == ChanceMode.ADVANCED) {
            return reachActive;
        }
        return chance.getValue() > Math.random() * 100;
    }

    private void updateTarget() {
        Entity tracedEntity = null;
        EntityHitResult rayTrace = RaytraceUtil.raycastEntity(
                new Rotation(mc.player.getYRot(), mc.player.getXRot()), range.getMaxValue());
        if (rayTrace != null) {
            tracedEntity = rayTrace.getEntity();
        }
        if (mc.getConnection() != null) {
            if (hitCooldown > 0) {
                hitCooldown--;
            }
            if (tracedEntity == null || (lastTarget != null && !tracedEntity.equals(lastTarget))) {
                lastTarget = null;
                return;
            }
            if (isReachAllowed() && hitCooldown == 0) {
                reachActive = chance.getValue() > Math.random() * 100;
                if (reachActive) {
                    hitCooldown = 10;
                }
            }
            lastTarget = tracedEntity;
            return;
        }
        hitCooldown--;
        lastTarget = tracedEntity;
    }

    private boolean isReachAllowed() {
        if (mc.getConnection() != null) {
            if (!isEnabled() || misplace.getValue()) {
                return false;
            }
            Player player = mc.player;
            if (disableInWater.getValue() && (player.isInWater() || player.isInLava())) {
                return false;
            }
            return !onlyWhileSprinting.getValue() || player.isSprinting();
        }
        return isEnabled();
    }

    /** Vape's getReachDistance — the value the mixin returns from entityInteractionRange. */
    public double getReachDistance() {
        if (!isReachAllowed() || !shouldExtendReach()) {
            return 3.0;
        }
        return range.getRandomValue();
    }

    @Override
    public double getActiveReachDistance() {
        return getReachDistance();
    }

    @Override
    public boolean isVerticalCheckEnabled() {
        return isEnabled() && verticalCheck.getValue();
    }

    // ==================== Misplace ====================

    private float computeAngle(double sourceX, double sourceZ, double targetX, double targetZ) {
        double deltaX = targetX - sourceX;
        double deltaZ = targetZ - sourceZ;
        float angle = (float) Math.toDegrees(-Math.atan(deltaX / deltaZ));
        if (deltaZ < 0.0 && deltaX < 0.0) {
            angle = (float) (90.0 + Math.toDegrees(Math.atan(deltaZ / deltaX)));
        } else if (deltaZ < 0.0 && deltaX > 0.0) {
            angle = (float) (-90.0 + Math.toDegrees(Math.atan(deltaZ / deltaX)));
        }
        return angle;
    }

    /**
     * Captures every remote player's actual positions (x/z, lastTickPos = xOld/zOld,
     * prevPos = xo/zo, bounding box) and computes the misplaced equivalents: pulled
     * misplaceDistance (min slider - 3.0) blocks perpendicular to the player angle
     * (+90, or -90 for Disadvantage). The previous frame's misplaced lastTickPos is
     * kept for continuity so the render lerp doesn't pop.
     */
    private void updateMisplacedPositions() {
        if (mc.level == null || mc.player == null) return;
        float directionOffset = disadvantage.getValue() ? -90.0f : 90.0f;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof Player) || entity == mc.player) continue;

            double misplaceDistance = range.getMinValue() - 3.0;
            double distanceToPlayer = Math.hypot(mc.player.getX() - entity.getX(), mc.player.getZ() - entity.getZ());
            float angle = computeAngle(mc.player.getX(), mc.player.getZ(), entity.getX(), entity.getZ());
            double remainingDistance = distanceToPlayer - misplaceDistance;
            if (remainingDistance < 0.5 && (misplaceDistance += remainingDistance - 0.5) < 0.0) {
                misplaceDistance = 0.0;
            }
            double offsetX = Math.cos(Math.toRadians(angle + directionOffset)) * misplaceDistance;
            double offsetZ = Math.sin(Math.toRadians(angle + directionOffset)) * misplaceDistance;

            int entityId = entity.getId();
            boolean hadPreviousState = entityStates.containsKey(entityId);
            EntityPositionState state = entityStates.computeIfAbsent(entityId, id -> new EntityPositionState());
            state.entityId = entityId;

            state.actualPosX = entity.getX();
            state.actualPosZ = entity.getZ();
            state.actualLastTickPosX = entity.xOld;
            state.actualLastTickPosZ = entity.zOld;
            state.actualPrevPosX = entity.xo;
            state.actualPrevPosZ = entity.zo;
            state.actualBoundingBox = entity.getBoundingBox();

            state.misplacedPosX = state.actualPosX - offsetX;
            state.misplacedPosZ = state.actualPosZ - offsetZ;
            state.misplacedLastTickPosX = state.actualLastTickPosX - offsetX;
            state.misplacedLastTickPosZ = state.actualLastTickPosZ - offsetZ;
            state.misplacedPrevPosX = state.actualPrevPosX - offsetX;
            state.misplacedPrevPosZ = state.actualPrevPosZ - offsetZ;
            state.misplacedBoundingBox = state.actualBoundingBox.move(-offsetX, 0, -offsetZ);

            if (hadPreviousState) {
                state.misplacedLastTickPosX = state.previousMisplacedLastTickPosX;
                state.misplacedLastTickPosZ = state.previousMisplacedLastTickPosZ;
            }
        }
    }

    /**
     * Applies the full misplace (position + lastTickPos + prevPos + bbox) so the
     * render frame shows and hits the pulled-in box. Vape's pre-tick partial variant
     * (pos actual, bbox misplaced during the tick) has no b2 equivalent — hit
     * detection happens at render time here, so the full apply at tick POST covers it.
     */
    private void applyMisplace() {
        if (mc.level == null) return;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof Player) || entity == mc.player) continue;
            EntityPositionState state = entityStates.get(entity.getId());
            if (state == null) continue;
            state.previousMisplacedLastTickPosX = state.misplacedPosX;
            state.previousMisplacedLastTickPosZ = state.misplacedPosZ;
            entity.setPosRaw(state.misplacedPosX, entity.getY(), state.misplacedPosZ);
            entity.xOld = state.misplacedLastTickPosX;
            entity.zOld = state.misplacedLastTickPosZ;
            entity.xo = state.misplacedPrevPosX;
            entity.zo = state.misplacedPrevPosZ;
            entity.setBoundingBox(state.misplacedBoundingBox);
        }
    }

    private void restorePositions(boolean restoreHistoricalPositions) {
        if (mc.level == null) return;
        Iterator<Map.Entry<Integer, EntityPositionState>> it = entityStates.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, EntityPositionState> entry = it.next();
            EntityPositionState state = entry.getValue();
            Entity entity = mc.level.getEntity(state.entityId);
            if (entity == null || !(entity instanceof Player)) {
                it.remove();
                continue;
            }
            if (restoreHistoricalPositions) {
                state.previousMisplacedLastTickPosX = state.misplacedPosX;
                state.previousMisplacedLastTickPosZ = state.misplacedPosZ;
                entity.setPosRaw(state.actualPosX, entity.getY(), state.actualPosZ);
                entity.xOld = state.actualLastTickPosX;
                entity.zOld = state.actualLastTickPosZ;
                entity.xo = state.actualPrevPosX;
                entity.zo = state.actualPrevPosZ;
                entity.setBoundingBox(state.actualBoundingBox);
            }
        }
    }

    private static class EntityPositionState {
        int entityId;
        double actualPosX, actualPosZ;
        double actualLastTickPosX, actualLastTickPosZ;
        double actualPrevPosX, actualPrevPosZ;
        AABB actualBoundingBox;
        double misplacedPosX, misplacedPosZ;
        double misplacedLastTickPosX, misplacedLastTickPosZ;
        double misplacedPrevPosX, misplacedPrevPosZ;
        AABB misplacedBoundingBox;
        double previousMisplacedLastTickPosX, previousMisplacedLastTickPosZ;
    }
}
