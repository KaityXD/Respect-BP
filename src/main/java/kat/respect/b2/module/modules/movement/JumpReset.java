package kat.respect.b2.module.modules.movement;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;

/**
 * 1:1 port of echo's JumpReset. Automatically jumps on knockback to reduce
 * incoming velocity. Flags on high%.
 */
public class JumpReset extends Module {

    private final NumberSetting chance = new NumberSetting("Chance", "Chance to jump on knockback", 100.0, 0.0, 100.0, 1.0);
    private final BooleanSetting liquidCheck = new BooleanSetting("Liquid Check", "Don't jump while in water or lava", true);
    private final BooleanSetting webCheck = new BooleanSetting("Web Check", "Don't jump while in webs", true);

    private static final Minecraft mc = Minecraft.getInstance();

    public JumpReset() {
        super("JumpReset", "Automatically jumps on knockback to reduce incoming velocity", Category.MOVEMENT);
        addSettings(chance, liquidCheck, webCheck);
    }

    @EventHandler
    public void onPacketReceive(PacketEvent event) {
        if (!event.isReceive()) return;
        if (mc.player == null || mc.level == null) return;

        if (!(event.getPacket() instanceof ClientboundSetEntityMotionPacket velo)) return;
        if (velo.id() != mc.player.getId()) return;
        if (mc.player.hurtTime <= 0) return;
        if (!mc.player.onGround()) return;
        if (!shouldJump()) return;

        mc.player.jumpFromGround();
    }

    private boolean shouldJump() {
        if (mc.player == null || mc.level == null) return false;

        if (Math.random() * 100 > chance.getValue()) return false;
        if (liquidCheck.getValue() && (mc.player.isInWater() || mc.player.isInLava())) return false;
        return !webCheck.getValue() || !mc.level.getBlockState(mc.player.blockPosition())
                .getBlock().getDescriptionId().contains("web");
    }
}
