package kat.respect.b2.module.modules.misc;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.KeyEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.KeySetting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

public class Friends extends Module {

    private final KeySetting friendKey = new KeySetting("Friend Key", GLFW.GLFW_MOUSE_BUTTON_MIDDLE);

    public Friends() {
        super("Friends", "Maintains a persistent client-side targeting whitelist via raycast selection, excluding trusted players from all combat attack and rotation calculations", Category.MISC);
        addSettings(friendKey);
        setEnabled(true);
    }

    @EventHandler
    public void onKey(KeyEvent event) {
        if (!isEnabled()) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        if (event.isPress() && event.getKey() == friendKey.getValue()) {
            HitResult hit = mc.hitResult;
            if (hit instanceof EntityHitResult entityHit) {
                Entity entity = entityHit.getEntity();
                if (entity instanceof Player target && target != mc.player) {
                    String name = target.getGameProfile().name();
                    boolean added = FriendManager.INSTANCE.toggleFriend(name);
                    if (added) {
                        mc.player.sendSystemMessage(Component.literal("§d[Friends] §aAdded §f" + name + " §ato friend list."));
                    } else {
                        mc.player.sendSystemMessage(Component.literal("§d[Friends] §cRemoved §f" + name + " §cfrom friend list."));
                    }
                }
            }
        }
    }
}
