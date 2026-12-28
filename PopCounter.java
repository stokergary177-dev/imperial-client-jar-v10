package com.imperial.client.modules;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

import java.util.*;

/** Counts totem pops per player (held totem gone + health at revive level) and lists the top ones on the HUD. */
public final class PopCounter extends Module {
    private final Map<UUID, Boolean> had = new HashMap<>();
    private final Map<String, Integer> pops = new LinkedHashMap<>();

    public PopCounter() { super("pop_counter", "PopCounter", Category.RENDER); }
    @Override protected void onEnable(Minecraft mc) { had.clear(); pops.clear(); }

    private static boolean totem(Player o) { return o.getMainHandItem().is(Items.TOTEM_OF_UNDYING) || o.getOffhandItem().is(Items.TOTEM_OF_UNDYING); }

    @Override public void onTick(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        for (Player o : mc.level.players()) {
            if (o == mc.player) continue;
            boolean has = totem(o);
            Boolean was = had.put(o.getUUID(), has);
            if (was != null && was && !has && o.isAlive() && o.getHealth() <= 2.0f) pops.merge(o.getGameProfile().name(), 1, Integer::sum);
        }
    }

    @Override public void onHud(GuiGraphics g, Minecraft mc, float delta) {
        int y = 30, w = mc.getWindow().getGuiScaledWidth();
        List<Map.Entry<String, Integer>> l = new ArrayList<>(pops.entrySet());
        l.sort((a, b) -> b.getValue() - a.getValue());
        for (int i = 0; i < Math.min(6, l.size()); i++) {
            String s = l.get(i).getKey() + " -" + l.get(i).getValue();
            g.drawString(mc.font, s, w - 6 - mc.font.width(s), y, 0xFFFF6B6B, true);
            y += 11;
        }
    }
}
