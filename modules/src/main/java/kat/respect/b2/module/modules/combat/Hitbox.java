package kat.respect.b2.module.modules.combat;

import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * 1:1 port of Echo's Hitbox. Redirects Entity#getBoundingBox inside
 * ProjectileUtil#getEntityHitResult (HitboxMixin) so the crosshair pick sees an
 * inflated box — you can click further off a target and still hit. Supports
 * uniform or per-axis expansion, a static standing box while the target is
 * fly-flying, players-only filtering and a range limit.
 */
public class Hitbox extends Module implements kat.respect.b2.bridge.HitboxBridge.Hook {

    private final BooleanSetting uniform = new BooleanSetting("Uniform", "Expands the hitbox equally on all axes", true);
    private final BooleanSetting playersOnly = new BooleanSetting("Players Only", "Only expand player hitboxes", true);
    private final BooleanSetting staticHitbox = new BooleanSetting("Static Hitbox", "Keeps the standing hitbox size while the target is fly-flying", false);

    private final NumberSetting expandSize = new NumberSetting("Expand Size", 0.0, 0.0, 2.0, 0.1);
    private final NumberSetting expandX = new NumberSetting("Expand X", 0.0, 0.0, 2.0, 0.1);
    private final NumberSetting expandY = new NumberSetting("Expand Y", 0.0, 0.0, 2.0, 0.1);
    private final NumberSetting expandZ = new NumberSetting("Expand Z", 0.0, 0.0, 2.0, 0.1);
    private final NumberSetting range = new NumberSetting("Range", 6.0, 1.0, 20.0, 0.2);

    private static final Minecraft mc = Minecraft.getInstance();

    public Hitbox() {
        super("Hitbox", "Expands target bounding box AABBs across customizable 3D vectors via raycast intercept hooks to guarantee hit-registration within anti-cheat expansion thresholds", Category.COMBAT);
        expandSize.setVisibility(() -> uniform.getValue());
        expandX.setVisibility(() -> !uniform.getValue());
        expandY.setVisibility(() -> !uniform.getValue());
        expandZ.setVisibility(() -> !uniform.getValue());
        addSettings(uniform, playersOnly, staticHitbox, expandSize, expandX, expandY, expandZ, range);
        kat.respect.b2.bridge.HitboxBridge.register(this);
    }

    public boolean isUniform() {
        return uniform.getValue();
    }

    public boolean isPlayersOnly() {
        return playersOnly.getValue();
    }

    public boolean isStaticHitbox() {
        return staticHitbox.getValue();
    }

    public double getExpandSize() {
        return expandSize.getValue();
    }

    public double getExpandX() {
        return expandX.getValue();
    }

    public double getExpandY() {
        return expandY.getValue();
    }

    public double getExpandZ() {
        return expandZ.getValue();
    }

    public double getRange() {
        return range.getValue();
    }

    /** Returns the Hitbox module, or null if it isn't registered yet. */
    public static Hitbox get() {
        return ModuleManager.INSTANCE.getModule(Hitbox.class);
    }

    @Override
    public boolean isTargetEligible(Entity entity) {
        if (entity == null) return false;
        if (entity instanceof Player player) {
            if (player == mc.player) return false;
            if (player.isCreative() || player.isSpectator()) return false;
            if (kat.respect.b2.friend.FriendManager.INSTANCE.isFriend(player.getGameProfile().name())) return false;
            kat.respect.b2.module.modules.misc.Teams teams =
                    (kat.respect.b2.module.modules.misc.Teams) ModuleManager.INSTANCE.getModule(kat.respect.b2.module.modules.misc.Teams.class);
            if (teams != null && teams.isTeammate(player)) return false;
            if (AntiBot.isBot(player)) return false;
        }
        return true;
    }
}