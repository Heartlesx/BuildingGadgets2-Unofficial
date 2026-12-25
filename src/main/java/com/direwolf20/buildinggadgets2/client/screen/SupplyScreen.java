package com.direwolf20.buildinggadgets2.client.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

abstract class SupplyScreen extends Screen {
    protected int left, right, top, first, visible, scroll;
    private final List<AbstractButton> actions = new ArrayList<>();

    SupplyScreen(Component title) {
        super(title);
    }

    protected void layout(int size, int limit, int rowHeight, int header, int footer) {
        actions.clear();
        int capacity = size == 0 ? 0 : Math.max(1, (height - header - footer - 12) / rowHeight);
        visible = Math.min(size, Math.min(limit, capacity));
        scroll = Math.max(0, Math.min(scroll, size - visible));
        top = (height - header - visible * rowHeight - footer) / 2;
        first = top + header;
    }

    protected CopyGUI.CenteredButton action(String name, Runnable click) {
        var button = new CopyGUI.CenteredButton(0, Math.max(50, font.width(name) + 18),
                Component.literal(name), b -> click.run());
        actions.add(button);
        return addRenderableWidget(button);
    }

    protected void centerActions(int y) {
        for (var button : actions) button.setY(y);
        CopyGUI.CenteredButton.centerButtonList(actions, (left + right) / 2);
    }

    protected boolean drawRow(GuiGraphics g, int y, int height, int mx, int my) {
        boolean hover = mx >= left && mx < right && my >= y && my < y + height - 1;
        g.fill(left, y, right, y + height - 1, hover ? 0xa53e3e3e : 0x9c000000);
        return hover;
    }

    protected void drawScroll(GuiGraphics g, int size, int rowHeight) {
        if (size <= visible) return;
        int track = visible * rowHeight - 1;
        int thumb = Math.max(8, track * visible / size);
        int y = first + (track - thumb) * scroll / (size - visible);
        g.fill(right + 1, first, right + 4, first + track, 0x99000000);
        g.fill(right + 1, y, right + 4, y + thumb, 0xffc0c0c0);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
