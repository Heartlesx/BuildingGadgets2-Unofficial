package com.direwolf20.buildinggadgets2.client.screen;

import com.direwolf20.buildinggadgets2.common.network.PacketHandler;
import com.direwolf20.buildinggadgets2.orders.OrderPackets.Action;
import com.direwolf20.buildinggadgets2.orders.OrderPackets.Request;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;

import java.util.UUID;

public final class PlanScreen extends SupplyScreen {
    private final UUID tool;
    private final ListTag rows;
    UUID hovered;

    PlanScreen(CompoundTag tag) {
        super(Component.literal("规划管理"));
        tool = tag.getUUID("tool");
        rows = tag.getList("rows", 10);
        scroll = tag.getInt("scroll");
    }

    void refresh() {
        send(Action.REFRESH_PLANS, tool);
    }

    void update(CompoundTag tag) {
        rows.clear();
        rows.addAll(tag.getList("rows", 10));
        rebuildWidgets();
    }

    private void send(Action action, UUID id) {
        PacketHandler.sendToServer(new Request(action, tool, action == Action.MANAGE ? 0 : scroll, id));
    }

    @Override
    protected void init() {
        hovered = null;
        left = 10;
        right = Math.min(width - 10, left + 226);
        layout(rows.size(), 6, 30, 22, rows.isEmpty() ? 44 : 30);
        if (!rows.isEmpty()) action("检查完工", () -> send(Action.VERIFY, tool));
        action("备料管理", () -> send(Action.MANAGE, tool));
        action("关闭", this::onClose);
        centerActions(first + visible * 30 + (rows.isEmpty() ? 24 : 10));
        for (int i = 0; i < visible; i++) {
            var row = rows.getCompound(i + scroll);
            var remove = addRenderableWidget(Button.builder(Component.literal("×"),
                    b -> send(Action.REMOVE, row.getUUID("id")))
                    .bounds(right - 22, first + i * 30 + 5, 18, 18).build());
            remove.active = !row.getBoolean("building");
            String tip = !remove.active ? "施工中，暂时无法移除" : row.getBoolean("ordered")
                    ? "移除此规划，已提交的 AE 订单会继续执行" : "移除此规划";
            remove.setTooltip(Tooltip.create(Component.literal(tip)));
        }
    }

    @Override
    public boolean mouseScrolled(double x, double y, double delta) {
        int next = Math.max(0, Math.min(rows.size() - visible, scroll - (int)Math.signum(delta)));
        if (next != scroll) {
            scroll = next;
            rebuildWidgets();
        }
        return true;
    }

    private String location(CompoundTag row) {
        String location = row.getString("location");
        String here = minecraft.player.level().dimension().location() + "  ";
        return location.startsWith(here) ? location.substring(here.length()) : location;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        hovered = null;
        int center = (left + right) / 2;
        g.drawCenteredString(font, title, center, top, 0xffffff);
        if (rows.isEmpty()) g.drawCenteredString(font, "暂无规划", center, first, 0xcccccc);
        for (int i = 0; i < visible; i++) {
            var row = rows.getCompound(i + scroll);
            int y = first + i * 30;
            if (drawRow(g, y, 30, mx, my)) hovered = row.getUUID("id");
            int color = OrderScreen.planColor(tool, row);
            String state = switch (color) {
                case 0xb154ff -> "施工中";
                case 0x44ee65 -> "材料齐备";
                case 0xff4040 -> "需检查";
                case 0xffcc22 -> "备料中";
                default -> row.getBoolean("ordered") ? "已下单" : "待下单";
            };
            int statusX = right - 29 - font.width(state);
            MaterialListGUI.renderScrollingString(g, font, Component.literal(row.getString("name")),
                    left + 5, y + 4, statusX - 6, 0xffffff);
            g.drawString(font, state, statusX, y + 4, color);
            MaterialListGUI.renderScrollingString(g, font, Component.literal(location(row)),
                    left + 5, y + 16, right - 29, 0xbbbbbb);
        }
        drawScroll(g, rows.size(), 30);
        super.render(g, mx, my, partial);
    }
}
