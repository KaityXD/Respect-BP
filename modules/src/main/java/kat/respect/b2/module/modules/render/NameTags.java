package kat.respect.b2.module.modules.render;

import kat.respect.b2.bridge.NameTagsBridge;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.OverlayRenderEvent;
import kat.respect.b2.event.events.Render2DEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ColorSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.render.Renderer2D;
import kat.respect.b2.util.ProjectionUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

public class NameTags extends Module implements NameTagsBridge.Hook {

    public enum Style { GLASS, SOLID, MINIMAL }

    private final EnumSetting<Style> style = new EnumSetting<>("Style", "Tag panel style", Style.GLASS);
    private final BooleanSetting showSelf = new BooleanSetting("Show Own", "Show your own nametag", false);
    private final BooleanSetting showHealthBar = new BooleanSetting("Health Bar", "Bar under the name", true);
    private final BooleanSetting showHealth = new BooleanSetting("Health", "Show health numbers", true);
    private final BooleanSetting showPing = new BooleanSetting("Ping", "Show latency", false);
    private final BooleanSetting showDistance = new BooleanSetting("Distance", "Show distance", false);
    private final BooleanSetting visibleOnly = new BooleanSetting("Visible Only", "Only tag players you can see", false);
    private final BooleanSetting highlightFriends = new BooleanSetting("Friends", "Highlight friends", true);

    private final NumberSetting range = new NumberSetting("Range", "Max tag distance", 64.0, 8.0, 256.0, 8.0);
    private final NumberSetting scale = new NumberSetting("Scale", "Base tag scale", 1.0, 0.5, 1.6, 0.05);
    private final NumberSetting background = new NumberSetting("Background", "Panel opacity", 190.0, 0.0, 255.0, 5.0);

    private final ColorSetting backgroundColor = new ColorSetting("Panel Color", "", 0xFF100F18);
    private final ColorSetting textColor = new ColorSetting("Text Color", "", 0xFFF2F2FA);
    private final ColorSetting friendColor = new ColorSetting("Friend Color", "", 0xFF57E389);

    private static final Minecraft mc = Minecraft.getInstance();

    public NameTags() {
        super("NameTags", "Stylish player nametags with health and ping", Category.RENDER);
        addSettings(style, showSelf, showHealthBar, showHealth, showPing, showDistance, visibleOnly, highlightFriends,
                range, scale, background, backgroundColor, textColor, friendColor);
    }

    @Override
    protected void onEnable() {
        NameTagsBridge.register(this);
    }

    @Override
    protected void onDisable() {
        NameTagsBridge.unregister(this);
    }

    @Override
    public boolean shouldHide(Player player, boolean self) {
        return !self || showSelf.getValue();
    }

    @EventHandler
    public void onOverlay(OverlayRenderEvent event) {
        render(event.getVg(), event.getScreenW(), event.getScreenH());
    }

    @EventHandler
    public void onRender2D(Render2DEvent event) {
        if (Renderer2D.isNanoVGActive()) return;
        if (mc.getWindow() == null) return;
        render(0L, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }

    private void render(long vg, float screenW, float screenH) {
        if (!isEnabled() || mc.player == null || mc.level == null) return;

        float partialTick = ProjectionUtil.partialTick();
        double maxRange = range.getValue();

        for (Player player : mc.level.players()) {
            if (player == mc.player && !showSelf.getValue()) continue;
            if (player.isInvisible()) continue;

            double distance = mc.player.distanceTo(player);
            if (distance > maxRange) continue;
            if (visibleOnly.getValue() && !mc.player.hasLineOfSight(player)) continue;

            Vec3 position = ProjectionUtil.interpolatedPosition(player, partialTick);
            float[] anchor = ProjectionUtil.worldToScreen(
                    position.x, position.y + player.getBbHeight() + 0.3, position.z);
            if (anchor == null) continue;

            drawTag(vg, player, anchor[0], anchor[1], distance, screenW, screenH);
        }
    }

    private void drawTag(long vg, Player player, float anchorX, float anchorY, double distance, float screenW, float screenH) {
        String name = kat.respect.b2.util.TextUtil.sanitize(player.getName().getString());
        boolean friend = highlightFriends.getValue() && FriendManager.INSTANCE.isFriend(player.getGameProfile().name());
        int accent = friend ? friendColor.getValue() : GuiTheme.current().accentColor;

        float tagScale = scale.getValue().floatValue()
                * (float) Math.max(0.5, Math.min(1.1, 1.4 - distance / 48.0));
        float nameSize = 9.5f * tagScale;
        float infoSize = 8f * tagScale;
        float pad = 3.5f * tagScale;
        float gap = 2f * tagScale;
        float accentW = 2f * tagScale;
        float contentX = pad + accentW + 3f * tagScale;

        String info = buildInfo(player, distance);
        boolean hasBar = showHealthBar.getValue();
        boolean hasInfo = !info.isEmpty();

        float nameW = NvgUtil.textWidth(vg, name, nameSize);
        float infoW = hasInfo ? NvgUtil.textWidth(vg, info, infoSize) : 0f;
        float barW = Math.max(nameW, Math.max(infoW, 44f * tagScale));
        float barH = hasBar ? 2.5f * tagScale : 0f;

        float width = contentX + barW + pad;
        float height = pad * 2f + nameSize + (hasBar ? gap + barH : 0f) + (hasInfo ? gap + infoSize : 0f);

        float x = anchorX - width / 2f;
        float y = anchorY - height;
        if (x + width < 0 || x > screenW || y + height < 0 || y > screenH) return;

        float radius = 4f * tagScale;
        int panel = NvgUtil.withAlpha(backgroundColor.getValue(), background.getValue().intValue());

        switch (style.getValue()) {
            case GLASS -> {
                if (Renderer2D.isMobileActive()) {
                    NvgUtil.liquidGlass(vg, x, y, width, height, radius, panel, 12.0f);
                } else {
                    NvgUtil.fillRounded(vg, x, y, width, height, radius, panel);
                }
            }
            case SOLID -> NvgUtil.fillRounded(vg, x, y, width, height, radius, panel);
            case MINIMAL -> NvgUtil.fillRounded(vg, x, y, width, height, radius,
                    NvgUtil.withAlpha(backgroundColor.getValue(), (int) (background.getValue() * 0.55f)));
        }

        NvgUtil.strokeRounded(vg, x - 0.5f, y - 0.5f, width + 1f, height + 1f, radius, 1.0f,
                NvgUtil.withAlpha(0xFFFFFFFF, 50));

        NvgUtil.fillRounded(vg, x + pad, y + pad, accentW, height - pad * 2f, accentW * 0.5f, accent);

        float cursorX = x + contentX;
        float cursorY = y + pad;

        NvgUtil.drawText(vg, name, cursorX + 1f, cursorY + 1f, nameSize, 0x90000000, NvgUtil.ALIGN_LEFT_TOP);
        NvgUtil.drawText(vg, name, cursorX, cursorY, nameSize,
                friend ? friendColor.getValue() : textColor.getValue(), NvgUtil.ALIGN_LEFT_TOP);
        cursorY += nameSize + gap;

        if (hasBar) {
            float ratio = Math.max(0f, Math.min(1f, player.getHealth() / Math.max(1f, player.getMaxHealth())));
            NvgUtil.fillRounded(vg, cursorX, cursorY, barW, barH, barH * 0.5f, 0x70000000);
            int healthColor = ratio > 0.66f ? 0xFF57E389 : ratio > 0.33f ? 0xFFF9C440 : 0xFFFF5C5C;
            NvgUtil.fillRounded(vg, cursorX, cursorY, barW * ratio, barH, barH * 0.5f, healthColor);
            cursorY += barH + gap;
        }

        if (hasInfo) {
            NvgUtil.drawText(vg, info, cursorX + 1f, cursorY + 1f, infoSize, 0x90000000, NvgUtil.ALIGN_LEFT_TOP);
            NvgUtil.drawText(vg, info, cursorX, cursorY, infoSize, 0xFFAAAAB8, NvgUtil.ALIGN_LEFT_TOP);
        }
    }

    private String buildInfo(Player player, double distance) {
        StringBuilder builder = new StringBuilder();

        if (showHealth.getValue()) {
            builder.append(format(player.getHealth())).append(" HP");
        }
        if (showPing.getValue()) {
            PlayerInfo playerInfo = mc.getConnection() != null ? mc.getConnection().getPlayerInfo(player.getUUID()) : null;
            if (playerInfo != null) {
                if (builder.length() > 0) builder.append("  ");
                builder.append(playerInfo.getLatency()).append("ms");
            }
        }
        if (showDistance.getValue()) {
            if (builder.length() > 0) builder.append("  ");
            builder.append((int) Math.ceil(distance)).append('m');
        }

        return builder.toString();
    }

    private static String format(float value) {
        return value == Math.round(value) ? String.valueOf((int) value) : String.format("%.1f", value);
    }
}
