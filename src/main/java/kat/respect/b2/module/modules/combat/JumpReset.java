package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.KeyUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 1:1 port of Vape's JumpReset: on a knockback velocity packet, zero the player's
 * motion the moment it lands and jump (with a per-jump accuracy roll) to cut the
 * knockback entirely. Modern 26.x sends the motion already in blocks/tick, so the
 * 1.8 /8000 fixed-point conversion is dropped.
 */
public class JumpReset extends Module {

    private final NumberSetting chance = new NumberSetting("Chance", "Chance of reducing knockback", 40.0, 0.0, 100.0, 1.0);
    private final RangeSetting accuracy = new RangeSetting("Accuracy", 0.0, 100.0, 40.0, 60.0, 1.0);
    private final BooleanSetting onlyWhenTargeting = new BooleanSetting("Only When Targeting", "Only reduce knockback while being face to face with an opponent", false);
    private final BooleanSetting waterCheck = new BooleanSetting("Water Check", "Won't reduce knockback if in water", false);

    private static final Minecraft mc = Minecraft.getInstance();

    private boolean jumping = false;
    private boolean shouldJump = false;
    private boolean waitingForReset = false;
    private double motionX = 0.0;
    private double motionY = 0.0;
    private double motionZ = 0.0;

    public JumpReset() {
        super("JumpReset", "Reduces knockback taken by jumping when hit", Category.COMBAT);
        addSettings(chance, accuracy, onlyWhenTargeting, waterCheck);
    }

    @Override
    protected void onDisable() {
        if (jumping && mc.player != null) {
            mc.options.keyJump.setDown(false);
        }
        jumping = false;
        shouldJump = false;
        waitingForReset = false;
    }

    @EventHandler
    public void onPacketReceive(PacketEvent event) {
        if (event.getDirection() != PacketEvent.Direction.RECEIVE || mc.player == null) return;
        if (!(event.getPacket() instanceof ClientboundSetEntityMotionPacket motionPacket)) return;
        if (motionPacket.id() != mc.player.getId()) return;

        Vec3 velocity = motionPacket.movement();
        boolean unsuitableVelocity = velocity.x == 0 && velocity.z == 0 || velocity.y < 0;
        if (!unsuitableVelocity && shouldReduce()) {
            motionX = velocity.x;
            motionY = velocity.y;
            motionZ = velocity.z;
            waitingForReset = true;
        }
    }

    private boolean shouldReduce() {
        if (jumping) {
            return false;
        }
        if (mc.player.hasEffect(MobEffects.LEVITATION)) {
            return false;
        }
        if (isInWater()) {
            return false;
        }
        if (onlyWhenTargeting.getValue()) {
            boolean facing = mc.hitResult instanceof EntityHitResult ehr && ehr.getEntity() instanceof Player;
            if (!facing) {
                return false;
            }
        }
        double roll = Math.random() * 100;
        return roll >= 100.0 - chance.getValue();
    }

    private boolean isInWater() {
        return waterCheck.getValue() && mc.player.isInWater();
    }

    /** Zero the motion the moment it lands on the client (start of the tick). */
    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre() || mc.player == null || !waitingForReset) return;

        Vec3 pos = mc.player.getDeltaMovement();
        if (Math.round(pos.x * 1000.0) == Math.round(motionX * 1000.0)
                && Math.round(pos.y * 1000.0) == Math.round(motionY * 1000.0)
                && Math.round(pos.z * 1000.0) == Math.round(motionZ * 1000.0)) {
            motionX = 0.0;
            motionY = 0.0;
            motionZ = 0.0;
            waitingForReset = false;
            mc.player.setDeltaMovement(Vec3.ZERO);
            if (!mc.options.keyJump.isDown()) {
                shouldJump = true;
            }
        }
    }

    /** Jump press: pre-aiStep (PlayerTickEvent), so this tick's input sync picks it up. */
    @EventHandler
    public void onPlayerTick(PlayerTickEvent event) {
        if (!shouldJump || mc.player == null) return;
        double roll = Math.random() * 100;
        double accuracyChance = accuracy.getRandomValue();
        if (roll < 100.0 - accuracyChance) {
            return; // missed jump — let the knockback play out
        }
        mc.options.keyJump.setDown(true);
        jumping = true;
        shouldJump = false;
    }

    /** Jump release: post-aiStep, so the input was consumed for exactly one tick. */
    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.POST || !jumping || mc.player == null) return;
        mc.options.keyJump.setDown(false);
        jumping = false;
    }
}
