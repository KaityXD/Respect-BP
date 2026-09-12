package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.ItemUseEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.modules.combat.crystal.CrystalHelper;
import kat.respect.b2.module.modules.combat.crystal.FastCrystalMode;
import kat.respect.b2.module.modules.combat.crystal.MmcCrystalMode;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.KeyUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.monster.MagmaCube;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.ThreadLocalRandom;

public final class Crystal extends Module {

    private final ModeSetting mode = new ModeSetting("Mode",
            "Fast = old packet-based logic. Mmc = legit mode: alternates real right/left clicks through the vanilla input pipeline with ping-aware pacing.", "Fast", "Fast", "Mmc");

    private final KeySetting activateKey = new KeySetting("Activate Key", GLFW.GLFW_MOUSE_BUTTON_RIGHT);

    private final NumberSetting placeDelay = new NumberSetting("Place Delay", "Delay between placements", 0, 0, 20, 1);
    private final NumberSetting breakDelay = new NumberSetting("Break Delay", "Delay between breaks", 0, 0, 20, 1);
    private final NumberSetting placeChance = new NumberSetting("Place Chance", "Randomization place chance", 100, 0, 100, 1);
    private final NumberSetting breakChance = new NumberSetting("Break Chance", "Randomization break chance", 100, 0, 100, 1);

    private final BooleanSetting stopOnKill = new BooleanSetting("Stop on Kill", "Won't crystal if a dead player is nearby", false);
    private final BooleanSetting fakePunch = new BooleanSetting("Fake Punch", "Hit blocks/entities if miss hitcrystal", false);
    private final BooleanSetting clickSimulation = new BooleanSetting("Click Simulation", "Makes CPS HUD count clicks", false);
    private final BooleanSetting damageTick = new BooleanSetting("Damage Tick", "Times crystals for perfect d-tap", false);
    private final BooleanSetting antiWeakness = new BooleanSetting("Anti-Weakness", "Silently switch to sword on weakness", false);
    private final NumberSetting particleChance = new NumberSetting("Particle Chance", "Block break particle chance", 20, 0, 100, 1);

    private int placeClock;
    private int breakClock;
    public boolean crystalling;
    private boolean externalDriver = false;

    private final FastCrystalMode fastMode = new FastCrystalMode(this);
    private final MmcCrystalMode mmcMode = new MmcCrystalMode(this);

    public Crystal() {
        super("Crystal", "High-speed End Crystal combat engine with ping-synchronized placement pacing, anti-weakness slot management, and click-simulation pipelines designed to bypass GrimAC interact checks", Category.COMBAT);
        addSettings(
                mode, activateKey, placeDelay, breakDelay, placeChance, breakChance,
                stopOnKill, fakePunch, clickSimulation, damageTick, antiWeakness, particleChance
        );

        fakePunch.setVisibility(() -> !isMmcMode());
        particleChance.setVisibility(() -> !isMmcMode());
    }

    public boolean isMmcMode() {
        return mode.isMode("Mmc");
    }

    public void setExternalDriver(boolean driven) {
        externalDriver = driven;
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        placeClock = 0;
        breakClock = 0;
        crystalling = false;
        mmcMode.reset();
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        placeClock = 0;
        breakClock = 0;
        crystalling = false;
        mmcMode.reset();
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (event.getPhase() != TickEvent.Phase.PRE) return;
        if (externalDriver) return;
        doCrystalLogic(false);
    }

    public void doTickLogic() {
        doCrystalLogic(true);
    }

    public void doCrystalLogic(boolean activeOverride) {
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        boolean dontPlace = placeClock != 0;
        boolean dontBreak = breakClock != 0;

        if (stopOnKill.getValue() && CrystalHelper.isDeadBodyNearby()) return;

        int randomInt = ThreadLocalRandom.current().nextInt(1, 101);

        if (dontPlace) placeClock--;
        if (dontBreak) breakClock--;

        if (mc.player.isUsingItem()) return;

        if (damageTick.getValue() && CrystalHelper.damageTickCheck()) return;

        if (!activeOverride) {
            if (activateKey.getValue() != GLFW.GLFW_KEY_UNKNOWN) {
                boolean isPressed = KeyUtils.isKeyPressed(activateKey.getValue());
                if (!isPressed) {
                    placeClock = 0;
                    breakClock = 0;
                    crystalling = false;
                    mmcMode.reset();
                    return;
                } else {
                    crystalling = true;
                }
            } else {
                crystalling = true;
            }
        } else {
            crystalling = true;
        }

        if (!mc.player.getMainHandItem().is(Items.END_CRYSTAL)) return;

        if (isMmcMode()) {
            mmcMode.doMmcLogic();
            return;
        }

        fastMode.doFastLogic(activeOverride, mc.hitResult, randomInt, dontPlace, dontBreak);
    }

    @EventHandler
    public void onItemUse(ItemUseEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (isMmcMode()) return;
        if (mc.player.getMainHandItem().is(Items.END_CRYSTAL)) {
            if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
                BlockPos pos = hit.getBlockPos();
                if (mc.level.getBlockState(pos).is(Blocks.OBSIDIAN) || mc.level.getBlockState(pos).is(Blocks.BEDROCK)) {
                    event.cancel();
                }
            } else if (mc.hitResult instanceof EntityHitResult entityHit) {
                Entity entity = entityHit.getEntity();
                if (entity instanceof EndCrystal || entity instanceof Slime || entity instanceof MagmaCube) {
                    event.cancel();
                }
            }
        }
    }

    public Entity getCrystalOnBlock(BlockPos pos) {
        return CrystalHelper.getCrystalOnBlock(pos);
    }

    public boolean isLookingAtEntityHitbox(Entity entity) {
        return CrystalHelper.isLookingAtEntityHitbox(entity);
    }

    public boolean hasLineOfSight(Entity entity) {
        return CrystalHelper.hasLineOfSight(entity);
    }

    public KeySetting getActivateKey() { return activateKey; }
    public NumberSetting getPlaceDelay() { return placeDelay; }
    public NumberSetting getBreakDelay() { return breakDelay; }
    public NumberSetting getPlaceChance() { return placeChance; }
    public NumberSetting getBreakChance() { return breakChance; }
    public BooleanSetting getFakePunch() { return fakePunch; }
    public BooleanSetting getClickSimulation() { return clickSimulation; }
    public BooleanSetting getAntiWeakness() { return antiWeakness; }
    public NumberSetting getParticleChance() { return particleChance; }

    public int getPlaceClock() { return placeClock; }
    public void setPlaceClock(int clock) { this.placeClock = clock; }
    public int getBreakClock() { return breakClock; }
    public void setBreakClock(int clock) { this.breakClock = clock; }
}
