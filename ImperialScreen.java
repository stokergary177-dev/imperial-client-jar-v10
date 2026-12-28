package com.imperial.client;

import com.imperial.client.modules.Module;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Meteor-style layout: one fixed-height column per category instead of spilling a big category into extra
 * "..." columns. A category with more modules than fit just scrolls - hover that column and use the mouse
 * wheel, same as scrolling any normal list - instead of pushing the panel wider or cutting modules off.
 */
public final class ImperialScreen extends Screen {
    // Meteor-style palette: flat dark windows, one accent colour, accent bar on enabled modules
    static final int ACCENT = 0xFF9B59FF;
    static final int WIN_BG = 0xF0121218, HEADER_BG = 0xFF1B1B26, ROW = 0xFF1A1A22, ROW_HOVER = 0xFF262632;
    static final int ROW_ON = 0xFF2E2250, ROW_ON_HOVER = 0xFF39296A, TEXT_ON = 0xFFFFFFFF, TEXT_OFF = 0xFF9A9AA8;

    private static final int BTN_H = 16, GAP = 3, TOP_MARGIN = 50, BOTTOM_MARGIN = 34;
    private static final int MAX_VISIBLE_ROWS = 10; // a column never grows taller than this many rows - scroll past it instead

    private int panelLeft, panelTop, panelW, panelH, colW = 88, colBodyH, visibleRows;

    public ImperialScreen() { super(Component.literal("IMPERIAL CLIENT")); }

    private static final class ColumnData {
        final Module.Category cat;
        final List<Module> modules;
        int scroll;
        ColumnData(Module.Category cat, List<Module> modules) { this.cat = cat; this.modules = modules; }
        int maxScroll(int visibleRows) { return Math.max(0, modules.size() - visibleRows); }
    }

    private record ColRect(int x, int y, int w, int h, int idx) {}

    private final List<ColumnData> columns = new ArrayList<>();
    private final List<ColRect> colRects = new ArrayList<>();
    private final int[] footer = new int[8];

    @Override
    protected void init() {
        columns.clear();
        Map<Module.Category, List<Module>> byCat = new LinkedHashMap<>();
        for (Module.Category c : Module.Category.values()) byCat.put(c, new ArrayList<>());
        for (Module m : ImperialClient.MODULES) byCat.get(m.category()).add(m);
        for (var e : byCat.entrySet()) if (!e.getValue().isEmpty()) columns.add(new ColumnData(e.getKey(), e.getValue()));

        int available = this.height - TOP_MARGIN - BOTTOM_MARGIN - 16;
        visibleRows = Math.max(3, Math.min(MAX_VISIBLE_ROWS, available / (BTN_H + GAP)));
        colBodyH = visibleRows * (BTN_H + GAP);

        colW = Math.max(70, Math.min(100, (this.width - 40) / Math.max(1, columns.size()) - GAP));
        panelW = columns.size() * (colW + GAP) + GAP + 8;
        panelH = TOP_MARGIN + colBodyH + 16 + BOTTOM_MARGIN;
        panelLeft = Math.max(4, this.width / 2 - panelW / 2);
        panelTop = Math.max(4, this.height / 2 - panelH / 2);

        colRects.clear();
        for (int c = 0; c < columns.size(); c++) {
            int x = panelLeft + 4 + GAP + c * (colW + GAP);
            int y = panelTop + TOP_MARGIN;
            colRects.add(new ColRect(x - 2, y - 16, colW + 4, 16 + colBodyH + 1, c));
        }

        this.clearWidgets();
        this.addRenderableWidget(Button.builder(Component.literal("Settings"), b -> this.minecraft.setScreen(new SettingsScreen(this)))
                .bounds(this.width / 2 - 84, panelTop + panelH - 24, 80, 18).build());
        footer[0] = this.width / 2 - 84; footer[1] = panelTop + panelH - 24; footer[2] = 80; footer[3] = 18;
        footer[4] = this.width / 2 + 4;  footer[5] = footer[1];              footer[6] = 80; footer[7] = 18;
        this.addRenderableWidget(Button.builder(Component.literal("Close"), b -> this.onClose())
                .bounds(this.width / 2 + 4, panelTop + panelH - 24, 80, 18).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick); // real Settings/Close buttons render first, we skin them below
        var font = this.font;

        g.fill(panelLeft, panelTop, panelLeft + panelW, panelTop + 26, WIN_BG);
        g.fill(panelLeft, panelTop + 25, panelLeft + panelW, panelTop + 27, ACCENT);
        g.drawString(font, "IMPERIAL", panelLeft + 8, panelTop + 6, ACCENT, true);
        g.drawString(font, "CLIENT", panelLeft + 8 + font.width("IMPERIAL "), panelTop + 6, TEXT_ON, true);
        g.drawString(font, "Right Shift: menu  |  scroll a column for more  |  /imperial friend add <name>",
                panelLeft + 8, panelTop + 16, TEXT_OFF, false);

        for (ColRect r : colRects) {
            ColumnData col = columns.get(r.idx());
            g.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(), WIN_BG);
            g.fill(r.x(), r.y(), r.x() + r.w(), r.y() + 14, HEADER_BG);
            g.fill(r.x(), r.y() + 14, r.x() + r.w(), r.y() + 15, ACCENT);
            String txt = col.cat.label;
            g.drawString(font, txt, r.x() + r.w() / 2 - font.width(txt) / 2, r.y() + 3, TEXT_ON, true);

            int bodyX = r.x() + 2, bodyY = r.y() + 16, bodyW = r.w() - 4, bodyH = r.h() - 17;
            boolean scrollable = col.maxScroll(visibleRows) > 0;
            int listW = scrollable ? bodyW - 4 : bodyW; // leave a thin scrollbar gutter when needed

            g.enableScissor(bodyX, bodyY, bodyX + bodyW, bodyY + bodyH);
            int rowY = bodyY - col.scroll * (BTN_H + GAP);
            for (Module m : col.modules) {
                if (rowY + BTN_H > bodyY && rowY < bodyY + bodyH) {
                    boolean hover = mouseX >= bodyX && mouseX < bodyX + listW && mouseY >= rowY && mouseY < rowY + BTN_H;
                    boolean on = m.isEnabled();
                    g.fill(bodyX, rowY, bodyX + listW, rowY + BTN_H, on ? (hover ? ROW_ON_HOVER : ROW_ON) : (hover ? ROW_HOVER : ROW));
                    if (on) g.fill(bodyX, rowY, bodyX + 2, rowY + BTN_H, ACCENT);
                    g.drawString(font, m.name(), bodyX + 6, rowY + (BTN_H - 8) / 2, on ? TEXT_ON : TEXT_OFF, false);
                }
                rowY += BTN_H + GAP;
            }
            g.disableScissor();

            if (scrollable) {
                int maxScroll = col.maxScroll(visibleRows);
                int barH = Math.max(10, bodyH * visibleRows / col.modules.size());
                int barY = bodyY + (bodyH - barH) * col.scroll / maxScroll;
                g.fill(r.x() + r.w() - 3, bodyY, r.x() + r.w() - 1, bodyY + bodyH, 0xFF000000);
                g.fill(r.x() + r.w() - 3, barY, r.x() + r.w() - 1, barY + barH, ACCENT);
            }
        }

        String[] names = {"Settings", "Close"};
        for (int i = 0; i < 2; i++) {
            int x = footer[i * 4], y = footer[i * 4 + 1], w = footer[i * 4 + 2], h = footer[i * 4 + 3];
            boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
            g.fill(x, y, x + w, y + h, hover ? ROW_HOVER : HEADER_BG);
            g.fill(x, y + h - 1, x + w, y + h, ACCENT);
            g.drawString(font, names[i], x + w / 2 - font.width(names[i]) / 2, y + 5, TEXT_ON, false);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x(), mouseY = event.y();
        if (event.button() == 0) {
            for (ColRect r : colRects) {
                ColumnData col = columns.get(r.idx());
                int bodyX = r.x() + 2, bodyY = r.y() + 16, bodyW = r.w() - 4, bodyH = r.h() - 17;
                if (mouseX < bodyX || mouseX >= bodyX + bodyW || mouseY < bodyY || mouseY >= bodyY + bodyH) continue;
                int rowY = bodyY - col.scroll * (BTN_H + GAP);
                for (Module m : col.modules) {
                    if (mouseY >= rowY && mouseY < rowY + BTN_H && rowY >= bodyY && rowY + BTN_H <= bodyY + bodyH) {
                        ImperialClient.toggle(this.minecraft, m);
                        return true;
                    }
                    rowY += BTN_H + GAP;
                }
                return true; // swallow the click even on a gap/empty row inside a column, don't fall through
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        for (ColRect r : colRects) {
            if (mouseX >= r.x() && mouseX < r.x() + r.w() && mouseY >= r.y() && mouseY < r.y() + r.h()) {
                ColumnData col = columns.get(r.idx());
                int maxScroll = col.maxScroll(visibleRows);
                col.scroll = Math.max(0, Math.min(maxScroll, col.scroll - (int) Math.signum(scrollY)));
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
