package com.imperial.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Single scrollable column instead of the old auto-multi-column layout. The old version picked column/row
 * counts from screen height and could end up with a width/column count combination that squeezed rows into each
 * other or ran past the Back button - that's the overlap this replaces. One list, mouse wheel to scroll, never
 * overlaps no matter how many settings exist.
 */
public final class SettingsScreen extends Screen {
    private final Screen parent;
    private record Item(Settings.Setting s) {}
    private final List<Item> items = new ArrayList<>();

    private static final int ROW_H = 20, GAP = 3, TOP = 32, BOTTOM_MARGIN = 34, ROW_W_MAX = 260;
    private int panelLeft, panelTop, panelW, rowW, bodyY, bodyH, visibleRows, scroll;

    public SettingsScreen(Screen parent) {
        super(Component.literal("IMPERIAL SETTINGS"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        items.clear();
        for (Settings.Setting s : Settings.ALL) items.add(new Item(s));

        rowW = Math.min(ROW_W_MAX, this.width - 40);
        panelW = rowW + 16;
        panelLeft = this.width / 2 - panelW / 2;
        panelTop = 10;

        int available = this.height - TOP - BOTTOM_MARGIN - 20;
        visibleRows = Math.max(3, available / (ROW_H + GAP));
        bodyY = panelTop + TOP;
        bodyH = visibleRows * (ROW_H + GAP);
        scroll = Math.max(0, Math.min(scroll, maxScroll()));

        this.clearWidgets();
        int backY = bodyY + bodyH + 10;
        this.addRenderableWidget(Button.builder(Component.literal("Back"), b -> this.onClose())
                .bounds(this.width / 2 - 40, backY, 80, 20).build());
    }

    private int maxScroll() { return Math.max(0, items.size() - visibleRows); }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        var font = this.font;

        g.fill(panelLeft, panelTop, panelLeft + panelW, panelTop + 26, ImperialScreen.WIN_BG);
        g.fill(panelLeft, panelTop + 25, panelLeft + panelW, panelTop + 27, ImperialScreen.ACCENT);
        g.drawString(font, "IMPERIAL", panelLeft + 8, panelTop + 7, ImperialScreen.ACCENT, true);
        g.drawString(font, "SETTINGS", panelLeft + 8 + font.width("IMPERIAL "), panelTop + 7, ImperialScreen.TEXT_ON, true);

        int bodyX = panelLeft + 8;
        boolean scrollable = maxScroll() > 0;
        int listW = scrollable ? rowW - 6 : rowW;

        g.enableScissor(bodyX, bodyY, bodyX + rowW, bodyY + bodyH);
        int y = bodyY - scroll * (ROW_H + GAP);
        for (Item it : items) {
            if (y + ROW_H > bodyY && y < bodyY + bodyH) drawRow(g, font, it.s(), bodyX, y, listW, mouseX, mouseY);
            y += ROW_H + GAP;
        }
        g.disableScissor();

        if (scrollable) {
            int maxScroll = maxScroll();
            int barH = Math.max(10, bodyH * visibleRows / items.size());
            int barY = bodyY + (bodyH - barH) * scroll / maxScroll;
            g.fill(bodyX + rowW - 3, bodyY, bodyX + rowW - 1, bodyY + bodyH, 0xFF000000);
            g.fill(bodyX + rowW - 3, barY, bodyX + rowW - 1, barY + barH, ImperialScreen.ACCENT);
        }

        g.fill(panelLeft, bodyY + bodyH + 2, panelLeft + panelW, bodyY + bodyH + 4, ImperialScreen.ACCENT);
    }

    private void drawRow(GuiGraphics g, net.minecraft.client.gui.Font font, Settings.Setting s, int x, int y, int w, int mouseX, int mouseY) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + ROW_H;
        g.fill(x, y, x + w, y + ROW_H, hover ? ImperialScreen.ROW_HOVER : ImperialScreen.ROW);
        if (s.toggle) {
            boolean on = s.get.getAsDouble() > 0.5;
            if (on) g.fill(x, y, x + 2, y + ROW_H, ImperialScreen.ACCENT);
            String v = on ? "ON" : "OFF";
            g.drawString(font, s.label, x + 6, y + 6, on ? ImperialScreen.TEXT_ON : ImperialScreen.TEXT_OFF, false);
            g.drawString(font, v, x + w - 6 - font.width(v), y + 6, on ? ImperialScreen.ACCENT : ImperialScreen.TEXT_OFF, false);
        } else {
            double f = Math.max(0, Math.min(1, (s.get.getAsDouble() - s.min) / (s.max - s.min)));
            int fill = (int) Math.round(f * w);
            g.fill(x, y, x + fill, y + ROW_H, hover ? ImperialScreen.ROW_ON_HOVER : ImperialScreen.ROW_ON);
            g.fill(x + Math.max(0, fill - 2), y, x + fill, y + ROW_H, ImperialScreen.ACCENT);
            String v = s.format();
            g.drawString(font, s.label, x + 6, y + 6, ImperialScreen.TEXT_ON, false);
            g.drawString(font, v, x + w - 6 - font.width(v), y + 6, ImperialScreen.TEXT_ON, false);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x(), mouseY = event.y();
        if (event.button() == 0) {
            int bodyX = panelLeft + 8;
            boolean scrollable = maxScroll() > 0;
            int listW = scrollable ? rowW - 6 : rowW;
            if (mouseX >= bodyX && mouseX < bodyX + rowW && mouseY >= bodyY && mouseY < bodyY + bodyH) {
                int y = bodyY - scroll * (ROW_H + GAP);
                for (Item it : items) {
                    if (mouseY >= y && mouseY < y + ROW_H && mouseX < bodyX + listW) {
                        var s = it.s();
                        if (s.toggle) s.setClamped(s.get.getAsDouble() > 0.5 ? 0 : 1);
                        else dragSlider(s, mouseX, bodyX, listW);
                        return true;
                    }
                    y += ROW_H + GAP;
                }
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        double mouseX = event.x(), mouseY = event.y();
        if (event.button() == 0) {
            int bodyX = panelLeft + 8;
            boolean scrollable = maxScroll() > 0;
            int listW = scrollable ? rowW - 6 : rowW;
            if (mouseX >= bodyX && mouseX < bodyX + rowW && mouseY >= bodyY && mouseY < bodyY + bodyH) {
                int y = bodyY - scroll * (ROW_H + GAP);
                for (Item it : items) {
                    if (mouseY >= y && mouseY < y + ROW_H && !it.s().toggle) { dragSlider(it.s(), mouseX, bodyX, listW); return true; }
                    y += ROW_H + GAP;
                }
            }
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    private void dragSlider(Settings.Setting s, double mouseX, int rowX, int rowW) {
        double f = Math.max(0, Math.min(1, (mouseX - rowX) / rowW));
        double v = s.min + f * (s.max - s.min);
        v = s.min + Math.round((v - s.min) / s.step) * s.step;
        s.setClamped(v);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.signum(scrollY)));
        return true;
    }

    @Override
    public void onClose() {
        ImperialClient.saveConfig();
        this.minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
