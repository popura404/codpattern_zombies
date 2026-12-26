package com.cdp.codpattern.client.gui.overlay.zombies;

import com.cdp.codpattern.app.zombies.sync.ZombiesRuntimeStateKeys;
import com.cdp.codpattern.client.gui.minimap.MinimapClient;
import com.cdp.codpattern.client.gui.minimap.MinimapData;
import com.cdp.codpattern.client.gui.overlay.TdmHudOverlay;
import com.cdp.codpattern.client.zombies.ClientZombiesState;
import com.cdp.codpattern.compat.tacz.client.TaczClientApi;
import com.cdp.codpattern.zombiesaddon.ZombiesAddonConstants;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Method;
import java.util.List;

/** The host owns terrain, session identity and slot rendering. Do not publish entity contacts. */
@Mod.EventBusSubscriber(modid = ZombiesAddonConstants.MOD_ID, value = Dist.CLIENT)
public final class ZombiesLiveHud {
    private static final ResourceLocation SOURCE = ResourceLocation.fromNamespaceAndPath(
            ZombiesAddonConstants.MOD_ID, "arena");
    private static MinimapClient.Session displayed;
    private static String geometry;
    private static Method slots = findSlots();

    private ZombiesLiveHud() {}

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var state = ClientZombiesState.snapshot().orElse(null);
        var arena = state == null ? null : state.playerValues().get(ZombiesRuntimeStateKeys.MINIMAP_ARENA);
        var next = arena == null ? null : MinimapClient.currentSession().orElse(null);
        if (displayed == next && (next == null || arena.value().equals(geometry))) return;
        if (displayed != null) {
            MinimapClient.hide(SOURCE, displayed);
            displayed = null;
            geometry = null;
        }
        if (next == null || !next.room().equals(state.roomKey())) return;
        var bounds = parse(arena.value(), next.dimension().toString());
        if (bounds == null) return;
        MinimapClient.show(SOURCE, next, bounds);
        displayed = next;
        geometry = arena.value();
    }

    static MinimapData.Arena parse(String geometry, String dimension) {
        if (geometry == null || geometry.length() > 512) return null;
        String[] parts = geometry.split(",", 6);
        if (parts.length != 5 || !parts[0].equals(dimension)) return null;
        try {
            return new MinimapData.Arena(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]),
                    Integer.parseInt(parts[3]), Integer.parseInt(parts[4]));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static Method findSlots() {
        try {
            return TdmHudOverlay.class.getMethod("renderSharedThrowableSlots",
                    GuiGraphics.class, Font.class, int.class, int.class);
        } catch (NoSuchMethodException legacy) {
            // Original 0.11.0b predates the public slot entry point.
            try {
                var method = Class.forName("com.cdp.codpattern.client.gui.overlay.TdmEquipmentHud")
                        .getDeclaredMethod("drawThrowables", GuiGraphics.class, Font.class, LocalPlayer.class, int.class);
                if (method.trySetAccessible()) return method;
            } catch (ReflectiveOperationException | SecurityException unavailable) {
                LogUtils.getLogger().warn("Zombies legacy throwable renderer unavailable", unavailable);
            }
            return null;
        }
    }

    static void renderThrowables(GuiGraphics graphics, Font font, int width, int height,
                                 List<ZombiesSodaHudLayout.Bounds> occupied) {
        var player = Minecraft.getInstance().player;
        if (slots == null || player == null || player.isSpectator()) return;
        if (!switch (ClientZombiesState.phaseKey()) {
            case "OPENING_COUNTDOWN", "INTERMISSION", "WAVE_ACTIVE" -> true;
            default -> false;
        }) return;
        float scale = Math.min(width / 1080f, height / 620f);
        if (scale <= 0) return;
        int right = Math.round(width * .9735f);
        int bottom = Math.round(height * .955f) - (TaczClientApi.isGun(player.getMainHandItem()) ? 72 : 0);
        int left = right - Math.round(180 * scale);
        int top = bottom - Math.round(32 * scale);
        int shift = 0;
        for (var box : occupied) {
            if (box.right() > left && box.left() < right && box.top() < bottom && top < box.bottom()) {
                shift = Math.min(shift, box.top() - 4 - bottom);
            }
        }
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(0, shift, 0);
            if (slots.getDeclaringClass() == TdmHudOverlay.class) {
                slots.invoke(TdmHudOverlay.INSTANCE, graphics, font, width, height);
            } else {
                graphics.pose().translate(right - 378 * scale, bottom, 0);
                graphics.pose().scale(scale, scale, 1);
                slots.invoke(null, graphics, font, player, 0);
            }
            occupied.add(new ZombiesSodaHudLayout.Bounds(left, top + shift, right, bottom + shift));
        } catch (ReflectiveOperationException error) {
            slots = null;
            LogUtils.getLogger().warn("Zombies throwable renderer disabled after failure", error);
        } finally {
            graphics.pose().popPose();
        }
    }
}
