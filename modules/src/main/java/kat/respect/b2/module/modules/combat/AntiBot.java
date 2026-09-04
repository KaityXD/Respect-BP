package kat.respect.b2.module.modules.combat;

import com.mojang.authlib.GameProfile;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;

import java.util.*;
import java.util.regex.Pattern;

public class AntiBot extends Module {

    public enum Mode {
        ADVANCED, HYPIXEL, MATRIX, SHOTBOW, CUBECRAFT_BEDROCK
    }

    public static AntiBot INSTANCE;
    private static final Minecraft mc = Minecraft.getInstance();
    private static final Pattern VALID_NAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_]{2,16}$");

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "Detection mode.", Mode.ADVANCED);

    private final BooleanSetting tablistCheck       = new BooleanSetting("Tablist Check",       "Checks if the target is in the player list.", true);
    private final BooleanSetting validName          = new BooleanSetting("Valid Name",         "Checks if the name matches legal vanilla characters.", true);
    private final BooleanSetting nameStartsWith     = new BooleanSetting("Name Syntax",        "Checks if entity name starts with NPC syntax.", true);
    private final BooleanSetting profileCheck      = new BooleanSetting("Profile Check",      "Checks for valid skin textures and profile properties.", true);
    private final BooleanSetting watchdogCheck     = new BooleanSetting("Watchdog Check",     "Detects Hypixel Watchdog bot behavior.", true);
    private final BooleanSetting latency           = new BooleanSetting("Latency",             "Checks if the player ping is valid.", false);
    private final BooleanSetting airCheck          = new BooleanSetting("Air Check",           "Checks for impossible air hovering.", false);
    private final BooleanSetting scale             = new BooleanSetting("Scale",               "Checks if entity dimensions match standard scaling.", true);

    private final BooleanSetting checkMonsters          = new BooleanSetting("Check Monsters",          "Applies bot filtering to aggressive mobs.", false);
    private final BooleanSetting checkAnimals           = new BooleanSetting("Check Animals",           "Applies bot filtering to passive mobs.", false);
    private final BooleanSetting checkMobs              = new BooleanSetting("Check All Mobs",          "Applies bot filtering universally to all mobs.", false);
    private final BooleanSetting entityAge              = new BooleanSetting("Entity Age Check",        "Checks non-player entity lifetimes.", false);
    private final BooleanSetting entityInvalidMovement  = new BooleanSetting("Invalid Movement",        "Checks for zero velocity rotation hacks.", true);

    private static final Set<UUID> suspectList = new HashSet<>();
    private static final Set<UUID> botList = new HashSet<>();
    private final Map<UUID, RotationState> rotationTracker = new HashMap<>();
    private final Map<UUID, ShotbowEntityState> shotbowTracker = new HashMap<>();
    private final Set<UUID> damagedEntities = new HashSet<>();
    private final Set<UUID> listedPlayerProfiles = new HashSet<>();

    public AntiBot() {
        super("AntiBot", "Filters out server-side anti-cheat aura bots (Watchdog, Matrix, Shotbow, Intave) by analyzing tablist entries, latency packets, invalid velocity, and entity lifetime", Category.COMBAT);
        INSTANCE = this;

        addSettings(
                mode, tablistCheck, validName, nameStartsWith, profileCheck, watchdogCheck, latency, airCheck, scale,
                checkMonsters, checkAnimals, checkMobs, entityAge, entityInvalidMovement
        );
    }

    @Override
    protected void onEnable() {
        reset();
    }

    @Override
    protected void onDisable() {
        reset();
    }

    private void reset() {
        botList.clear();
        suspectList.clear();
        rotationTracker.clear();
        shotbowTracker.clear();
        damagedEntities.clear();
        listedPlayerProfiles.clear();
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!isEnabled() || mc.player == null || mc.level == null) return;

        if (mode.getValue() == Mode.HYPIXEL) {
            if (mc.getConnection() != null) {
                listedPlayerProfiles.clear();
                for (PlayerInfo entry : mc.getConnection().getListedOnlinePlayers()) {
                    listedPlayerProfiles.add(entry.getProfile().id());
                }
                for (Player player : mc.level.players()) {
                    if (player == mc.player) continue;
                    UUID uuid = player.getUUID();
                    GameProfile profile = player.getGameProfile();

                    boolean notInTab = !listedPlayerProfiles.contains(profile.id());
                    boolean noSkin = profile.properties().get("textures").isEmpty();
                    boolean floatingWatchdog = isFloatingAbovePlayer(player);

                    if (notInTab || (noSkin && watchdogCheck.getValue()) || floatingWatchdog) {
                        botList.add(uuid);
                    } else {
                        botList.remove(uuid);
                    }
                }
            }
        } else if (mode.getValue() == Mode.MATRIX) {
            for (Player player : mc.level.players()) {
                if (player == mc.player) continue;
                UUID uuid = player.getUUID();
                if (mc.getConnection() != null && mc.getConnection().getPlayerInfo(uuid) == null) {
                    botList.add(uuid);
                } else if (isPositionBehindPlayer(player) && player.tickCount < 30) {
                    botList.add(uuid);
                }
            }
        } else if (mode.getValue() == Mode.SHOTBOW) {
            if (!suspectList.isEmpty()) {
                for (Player entity : mc.level.players()) {
                    UUID uuid = entity.getUUID();
                    if (!suspectList.contains(uuid)) continue;

                    ShotbowEntityState state = shotbowTracker.computeIfAbsent(uuid, k -> new ShotbowEntityState());
                    if (!isFullyArmored(entity)) {
                        state.prevArmor = armorSlots(entity);
                        state.checking = true;
                    }

                    if (state.checking) {
                        state.ticks++;
                        if (state.ticks >= 2) {
                            if ((isFullyArmored(entity) || updatesArmor(entity, state.prevArmor)) && entity.getGameProfile().properties().isEmpty()) {
                                botList.add(uuid);
                            }
                            suspectList.remove(uuid);
                            shotbowTracker.remove(uuid);
                        }
                    }
                }
            }
        } else if (mode.getValue() == Mode.CUBECRAFT_BEDROCK) {
            for (Player entity : mc.level.players()) {
                if (entity == mc.player) continue;

                UUID uuid = entity.getUUID();
                if (entity.hurtTime > 0)
                    damagedEntities.add(uuid);

                if (damagedEntities.contains(uuid)) {
                    botList.remove(uuid);
                    rotationTracker.remove(uuid);
                    continue;
                }

                float currentYaw = entity.getYRot();
                RotationState rotationState = rotationTracker.computeIfAbsent(uuid, ignored -> new RotationState(currentYaw));

                if (Math.abs(currentYaw - rotationState.lastYaw) > 1f) {
                    rotationState.movingTicks++;
                    rotationState.stillTicks = 0;
                } else {
                    rotationState.stillTicks++;
                }

                rotationState.lastYaw = currentYaw;

                if (rotationState.stillTicks >= 20) {
                    botList.remove(uuid);
                    rotationTracker.remove(uuid);
                    continue;
                }

                if (rotationState.movingTicks >= 150) {
                    botList.add(uuid);
                    rotationTracker.remove(uuid);
                }
            }
        }
    }

    @EventHandler
    public void onPacket(PacketEvent event) {
        if (!isEnabled() || mc.player == null || mc.getConnection() == null) return;

        Object packet = event.getPacket();
        if (mode.getValue() == Mode.SHOTBOW) {
            if (packet instanceof ClientboundPlayerInfoUpdatePacket updatePacket) {
                for (ClientboundPlayerInfoUpdatePacket.Entry entry : updatePacket.newEntries()) {
                    GameProfile profile = entry.profile();
                    if (profile == null) continue;

                    if (entry.latency() < 2 || !profile.properties().isEmpty() || isGameProfileUnique(profile))
                        continue;

                    if (isDuplicated(profile)) {
                        botList.add(entry.profileId());
                        continue;
                    }

                    suspectList.add(entry.profileId());
                }
            } else if (packet instanceof ClientboundPlayerInfoRemovePacket removePacket) {
                for (UUID uuid : removePacket.profileIds()) {
                    suspectList.remove(uuid);
                    botList.remove(uuid);
                    shotbowTracker.remove(uuid);
                }
            }
        }
    }

    private boolean isFloatingAbovePlayer(Player entity) {
        if (mc.player == null) return false;
        double dx = Math.abs(entity.getX() - mc.player.getX());
        double dz = Math.abs(entity.getZ() - mc.player.getZ());
        double dy = entity.getY() - mc.player.getY();
        return dx < 5.0 && dz < 5.0 && dy >= 1.5 && dy <= 5.0 && !entity.onGround() && entity.getDeltaMovement().y() == 0;
    }

    private boolean isPositionBehindPlayer(Player entity) {
        if (mc.player == null) return false;
        double dx = entity.getX() - mc.player.getX();
        double dz = entity.getZ() - mc.player.getZ();
        double distSq = dx * dx + dz * dz;
        return distSq > 0.5 && distSq < 16.0 && !mc.player.hasLineOfSight(entity);
    }

    private boolean isGameProfileUnique(GameProfile originalProfile) {
        if (mc.getConnection() == null) return true;
        int matches = 0;
        for (PlayerInfo entry : mc.getConnection().getListedOnlinePlayers()) {
            if (entry.getProfile().name().equals(originalProfile.name()) && entry.getProfile().id().equals(originalProfile.id())) {
                matches++;
                if (matches > 1) return false;
            }
        }
        return matches == 1;
    }

    private boolean isDuplicated(GameProfile originalProfile) {
        if (mc.getConnection() == null) return false;
        int matches = 0;
        for (PlayerInfo entry : mc.getConnection().getListedOnlinePlayers()) {
            if (entry.getProfile().name().equals(originalProfile.name()) && !entry.getProfile().id().equals(originalProfile.id())) {
                matches++;
                if (matches > 1) return false;
            }
        }
        return matches == 1;
    }

    private boolean isFullyArmored(Player entity) {
        return isEnchantedArmor(entity.getItemBySlot(EquipmentSlot.HEAD))
                && isEnchantedArmor(entity.getItemBySlot(EquipmentSlot.CHEST))
                && isEnchantedArmor(entity.getItemBySlot(EquipmentSlot.LEGS))
                && isEnchantedArmor(entity.getItemBySlot(EquipmentSlot.FEET));
    }

    private boolean isEnchantedArmor(ItemStack stack) {
        return stack.has(DataComponents.EQUIPPABLE) && stack.isEnchanted();
    }

    private boolean updatesArmor(Player entity, List<ItemStack> prevArmor) {
        if (prevArmor == null || prevArmor.size() < 4) return true;
        if (!prevArmor.get(0).equals(entity.getItemBySlot(EquipmentSlot.HEAD))) return true;
        if (!prevArmor.get(1).equals(entity.getItemBySlot(EquipmentSlot.CHEST))) return true;
        if (!prevArmor.get(2).equals(entity.getItemBySlot(EquipmentSlot.LEGS))) return true;
        return !prevArmor.get(3).equals(entity.getItemBySlot(EquipmentSlot.FEET));
    }

    private List<ItemStack> armorSlots(LivingEntity entity) {
        List<ItemStack> armor = new ArrayList<>(4);
        armor.add(entity.getItemBySlot(EquipmentSlot.HEAD));
        armor.add(entity.getItemBySlot(EquipmentSlot.CHEST));
        armor.add(entity.getItemBySlot(EquipmentSlot.LEGS));
        armor.add(entity.getItemBySlot(EquipmentSlot.FEET));
        return armor;
    }

    public static boolean isBot(LivingEntity entity) {
        if (INSTANCE == null || !INSTANCE.isEnabled()) {
            return false;
        }

        if (entity == null) return true;
        if (entity == mc.player) return false;

        if (botList.contains(entity.getUUID())) return true;

        if (entity instanceof Player player) {
            return INSTANCE.isPlayerBot(player);
        }

        return INSTANCE.isEntityBot(entity);
    }

    private boolean isPlayerBot(Player entityPlayer) {
        if (mc.getConnection() == null) return false;
        PlayerInfo info = mc.getConnection().getPlayerInfo(entityPlayer.getUUID());

        if (tablistCheck.getValue() && (info == null || !mc.getConnection().getListedOnlinePlayers().contains(info))) {
            return true;
        }

        if (airCheck.getValue() && entityPlayer.tickCount > 20 && !entityPlayer.onGround() && !entityPlayer.isPassenger()) {
            if (entityPlayer.fallDistance == 0 && entityPlayer.getDeltaMovement().y() == 0) {
                return true;
            }
        }

        if (latency.getValue() && info != null && info.getLatency() < 0) return true;

        if (scale.getValue() && mc.player != null && entityPlayer.getScale() != mc.player.getScale()) return true;

        String rawName = entityPlayer.getGameProfile().name();
        if (validName.getValue() && (rawName == null || !VALID_NAME_PATTERN.matcher(rawName).matches() || rawName.contains("NPC"))) {
            return true;
        }

        if (nameStartsWith.getValue()) {
            if (rawName != null && (rawName.startsWith("[NPC]") || rawName.startsWith("CITIZEN"))) return true;
            if (info != null && info.getTabListDisplayName() != null) {
                String displayName = ChatFormatting.stripFormatting(info.getTabListDisplayName().getString());
                if (displayName.startsWith("[NPC]") || displayName.startsWith("NPC") || displayName.startsWith("CITIZEN")) {
                    return true;
                }
            }
        }

        if (profileCheck.getValue()) {
            if (entityPlayer.getGameProfile().properties().get("textures").isEmpty()) {
                return true;
            }
        }

        if (watchdogCheck.getValue() && isFloatingAbovePlayer(entityPlayer)) {
            return true;
        }

        return false;
    }

    private boolean isEntityBot(LivingEntity entity) {
        if (!shouldCheckEntityType(entity)) {
            return false;
        }

        if (entityAge.getValue() && entity.tickCount < 5) {
            return true;
        }

        if (entityInvalidMovement.getValue()) {
            if (entity.tickCount > 100 &&
                    entity.getDeltaMovement().lengthSqr() < 0.0001 &&
                    entity.getLookAngle().equals(entity.getViewVector(1.0F))) {
                return true;
            }
        }

        return entity.isDeadOrDying() || entity.getHealth() <= 0;
    }

    private boolean shouldCheckEntityType(LivingEntity entity) {
        if (entity instanceof Monster) {
            return checkMonsters.getValue();
        }

        if (entity instanceof Animal) {
            return checkAnimals.getValue();
        }

        return checkMobs.getValue();
    }

    public static boolean isBot(PlayerInfo playerInfo) {
        if (INSTANCE == null || !INSTANCE.isEnabled()) {
            return false;
        }

        if (playerInfo == null) {
            return true;
        }

        if (INSTANCE.tablistCheck.getValue() && (mc.getConnection() == null || !mc.getConnection().getListedOnlinePlayers().contains(playerInfo))) {
            return true;
        }

        if (INSTANCE.nameStartsWith.getValue() && nameStartsWith(playerInfo, "[NPC]")) {
            return true;
        }

        return INSTANCE.validName.getValue() && !VALID_NAME_PATTERN.matcher(playerInfo.getProfile().name()).matches();
    }

    public static boolean isBot(Player player) {
        return isBot((LivingEntity) player);
    }

    private static boolean nameStartsWith(PlayerInfo networkPlayerInfo, String prefix) {
        return networkPlayerInfo.getTabListDisplayName() != null &&
                ChatFormatting.stripFormatting(networkPlayerInfo.getTabListDisplayName().getString()).startsWith(prefix);
    }

    private static final class RotationState {
        private float lastYaw;
        private int movingTicks = 0;
        private int stillTicks = 0;

        private RotationState(float lastYaw) {
            this.lastYaw = lastYaw;
        }
    }

    private static final class ShotbowEntityState {
        private int ticks = 0;
        private boolean checking = false;
        private List<ItemStack> prevArmor = null;
    }
}

