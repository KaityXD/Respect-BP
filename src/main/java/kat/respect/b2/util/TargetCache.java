package kat.respect.b2.util;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

public final class TargetCache {

    public static final TargetCache INSTANCE = new TargetCache();

    public static final double RANGE = 24.0;
    public static final double RANGE_SQ = RANGE * RANGE;

    private static final int SCAN_LIMIT = 256;

    private final List<LivingEntity> living = new ArrayList<>(64);
    private final List<Player> players = new ArrayList<>(16);
    private final List<LivingEntity> buffer = new ArrayList<>(SCAN_LIMIT);

    private int tick;
    private int refreshedTick = -1;

    private TargetCache() {
    }

    public static void init() {
        EventBus.INSTANCE.subscribe(INSTANCE);
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (event.getPhase() == TickEvent.Phase.PRE) {
            tick++;
        }
    }

    public static List<LivingEntity> living() {
        INSTANCE.ensureFresh();
        return INSTANCE.living;
    }

    public static List<Player> players() {
        INSTANCE.ensureFresh();
        return INSTANCE.players;
    }

    public static double horizontalDistanceSq(Entity entity) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer self = mc.player;
        if (self == null || entity == null) return Double.MAX_VALUE;
        double dx = entity.getX() - self.getX();
        double dz = entity.getZ() - self.getZ();
        return dx * dx + dz * dz;
    }

    public static boolean inRange(Entity entity) {
        return horizontalDistanceSq(entity) <= RANGE_SQ;
    }

    private void ensureFresh() {
        if (refreshedTick == tick) return;
        refreshedTick = tick;
        refresh();
    }

    private void refresh() {
        living.clear();
        players.clear();
        buffer.clear();

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer self = mc.player;
        if (self == null || mc.level == null) return;

        double px = self.getX();
        double pz = self.getZ();
        AABB area = new AABB(px - RANGE, mc.level.getMinY(), pz - RANGE, px + RANGE, mc.level.getMaxY(), pz + RANGE);

        mc.level.getEntities(EntityTypeTest.forClass(LivingEntity.class), area,
                e -> e != self && e.isAlive() && !e.isRemoved(), buffer, SCAN_LIMIT);

        for (int i = 0; i < buffer.size(); i++) {
            LivingEntity entity = buffer.get(i);
            double dx = entity.getX() - px;
            double dz = entity.getZ() - pz;
            if (dx * dx + dz * dz > RANGE_SQ) continue;
            living.add(entity);
            if (entity instanceof Player player) {
                players.add(player);
            }
        }
    }
}
