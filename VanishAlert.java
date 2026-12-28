package com.imperial.client.modules;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;

import java.util.*;

/**
 * Staff / ghost alert. Warns you loudly when a player that should not be there shows up near you:
 *   - VANISHED: a player entity you can see that is NOT in the tab list (a vanished admin),
 *   - SPECTATOR: a player in spectator mode near you,
 * especially one that just teleported to you (appeared, or jumped from far away to within "alert range" in a tick).
 * The warning is a big on-screen title, a red banner on the HUD for a few seconds, a chat line with name and
 * distance, and a sound. Each player is announced once per appearance.
 */
public final class VanishAlert extends Module {
    public static double range = 40.0;      // alert when they are this close
    public static boolean sound = true;
    private final Map<UUID, Double> lastDist = new HashMap<>();
    private final Set<UUID> announced = new HashSet<>();
    private String banner = ""; private int bannerTicks;

    public VanishAlert() { super("vanish_alert", "VanishAlert", Category.RENDER); }

    @Override protected void onEnable(Minecraft mc) { lastDist.clear(); announced.clear(); bannerTicks = 0; }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player; var conn = mc.getConnection();
        if (p == null || mc.level == null || conn == null) return;
        if (bannerTicks > 0) bannerTicks--;
        Set<UUID> seen = new HashSet<>();
        for (Player o : mc.level.players()) {
            if (o == p) continue;
            UUID id = o.getUUID();
            seen.add(id);
            double d = p.distanceTo(o);
            Double prev = lastDist.put(id, d);
            var info = conn.getPlayerInfo(id);
            boolean vanished = info == null;
            boolean spec = !vanished && info.getGameMode() == GameType.SPECTATOR || o.isSpectator();
            if (!(vanished || spec) || d > range) { if (d > range + 10) announced.remove(id); continue; }
            if (!announced.add(id)) continue;
            boolean tp = prev == null || prev - d > 20;
            String kind = vanished ? "VANISHED PLAYER" : "SPECTATOR";
            String name = o.getGameProfile().name();
            String msg = kind + (tp ? " TELEPORTED TO YOU" : " NEAR YOU") + ": " + name + " (" + (int) d + "m)";
            banner = msg; bannerTicks = 120;
            mc.gui.setTimes(5, 70, 15);
            mc.gui.setTitle(Component.literal("§c§l" + kind));
            mc.gui.setSubtitle(Component.literal("§e" + name + (tp ? " §fteleported to you" : " §fis near you") + " §7(" + (int) d + "m)"));
            p.displayClientMessage(Component.literal("§c[IMPERIAL] §f" + msg), false);
            if (sound) mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), 0.6f));
        }
        lastDist.keySet().retainAll(seen);
        announced.retainAll(seen);
    }

    @Override public void onHud(GuiGraphics g, Minecraft mc, float delta) {
        if (bannerTicks <= 0) return;
        int w = mc.getWindow().getGuiScaledWidth();
        int tw = mc.font.width(banner);
        boolean flash = (bannerTicks / 5) % 2 == 0;
        g.fill(w / 2 - tw / 2 - 6, 52, w / 2 + tw / 2 + 6, 68, flash ? 0xC0A01010 : 0xC0300808);
        g.drawString(mc.font, banner, w / 2 - tw / 2, 56, 0xFFFFFFFF, true);
    }
}
