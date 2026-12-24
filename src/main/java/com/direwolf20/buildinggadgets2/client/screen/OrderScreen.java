package com.direwolf20.buildinggadgets2.client.screen;

import com.direwolf20.buildinggadgets2.client.renderer.MyRenderMethods;
import com.direwolf20.buildinggadgets2.client.screen.widgets.DireButton;
import com.direwolf20.buildinggadgets2.client.screen.widgets.GuiTextFieldBase;
import com.direwolf20.buildinggadgets2.common.items.*;
import com.direwolf20.buildinggadgets2.common.network.PacketHandler;
import com.direwolf20.buildinggadgets2.orders.OrderPackets.*;
import com.direwolf20.buildinggadgets2.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.client.event.RenderLevelStageEvent;

import java.awt.Color;
import java.util.*;

public final class OrderScreen extends SupplyScreen {
    private static CompoundTag aimed;
    private static CompoundTag boxes = new CompoundTag(), preview = new CompoundTag();
    private static boolean confirm;
    private static BlockPos previous;
    private static UUID copyId;
    private static long lastPreview;
    private final boolean batch;
    private boolean canClear;
    private int refreshTicks;
    private final ListTag pages;
    private final UUID tool;
    private int page, total;
    private Button submit;

    public static void request(ItemStack tool, Action action) {
        UUID id = GadgetNBT.getUUID(tool);
        PacketHandler.sendToServer(new Request(action, id, 0, id));
    }

    public static void receive(CompoundTag tag) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        ItemStack tool = BaseGadget.getGadget(mc.player);
        if (!(tool.getItem() instanceof GadgetCopyPaste) || !GadgetNBT.getUUID(tool).equals(tag.getUUID("tool"))) return;
        if (tag.getBoolean("refresh")) {
            if (tag.getString("type").equals("plans") && mc.screen instanceof PlanScreen plans)
                plans.update(tag);
            if (tag.getString("type").equals("manage") && mc.screen instanceof OrderScreen screen && !screen.batch) {
                screen.page = tag.getInt("index");
                screen.total = tag.getInt("total");
                screen.canClear = tag.getBoolean("canClear");
                screen.pages.clear();
                screen.pages.addAll(tag.getList("pages", 10));
                screen.rebuildWidgets();
            }
            return;
        }
        switch (tag.getString("type")) {
            case "boxes" -> {
                if (mc.screen instanceof PlanScreen plans && !boxes.equals(tag)) plans.refresh();
                boxes = tag;
                previous = null;
            }
            case "plans" -> mc.setScreen(new PlanScreen(tag));
            case "preview" -> preview = tag;
            case "confirm" -> confirm = true;
            case "batch", "manage" -> mc.setScreen(new OrderScreen(tag));
        }
    }

    public static boolean deleting(Player player, ItemStack tool) {
        return player.isShiftKeyDown() && GadgetNBT.getSetting(tool, "bg2_plan") && !GadgetNBT.getSetting(tool, "bind");
    }

    public static CompoundTag target(Player player, ItemStack tool) {
        if (!boxes.hasUUID("tool") || !boxes.getUUID("tool").equals(GadgetNBT.getUUID(tool))
                || !boxes.getString("dim").equals(player.level().dimension().location().toString())) return null;
        var eye = player.getEyePosition();
        var end = VectorHelper.getLookingAt(player, tool).getLocation();
        double distance = eye.distanceToSqr(end) + 0.001;
        CompoundTag closest = null;
        for (Tag entry : boxes.getList("boxes", 10)) {
            var box = (CompoundTag)entry;
            var bounds = new AABB(BlockPos.of(box.getLong("min")), BlockPos.of(box.getLong("max")).offset(1, 1, 1));
            var hit = bounds.contains(eye) ? eye : bounds.clip(eye, end).orElse(null);
            if (hit != null && hit.distanceToSqr(eye) < distance) {
                distance = hit.distanceToSqr(eye);
                closest = box;
            }
        }
        return closest;
    }

    public static void hud(GuiGraphics g, Player player, ItemStack tool) {
        var font = Minecraft.getInstance().font;
        int y = g.guiHeight() / 2 - 27;
        g.fill(4, y - 18, 132, y + 40, 0x99141920);
        g.drawString(font, "共用 " + tool.getOrCreateTag().getInt("bg2_shared") + " 格", 9, y - 13, 0xc2c9cf);
        g.drawString(font, "累计规划 · " + tool.getOrCreateTag().getInt("bg2_count") + " 组", 9, y, 0x9dccff);
        if (deleting(player, tool) && aimed != null) {
            g.drawString(font, "选中规划 #" + aimed.getInt("number"), 9, y + 13, 0xffffff);
            g.drawString(font, aimed.getBoolean("building") ? "施工中" : "右键删除此规划", 9, y + 26, 0xff8585);
        } else {
            g.drawString(font, "右键  添加规划", 9, y + 13, 0xffffff);
            g.drawString(font, "Shift + 右键  删除规划", 9, y + 26, 0xffffff);
        }
    }

    public static void drawPlans(RenderLevelStageEvent event, Player player, ItemStack tool) {
        Minecraft mc = Minecraft.getInstance();
        if (!tool.hasTag() || !tool.getTag().hasUUID("uuid")) return;
        UUID id = GadgetNBT.getUUID(tool);
        if (confirm && !mc.options.keyUse.isDown()) {
            request(tool, Action.RELEASE);
            confirm = false;
        }
        aimed = target(player, tool);
        boolean deleting = deleting(player, tool);
        var matrix = event.getPoseStack();
        var eye = event.getCamera().getPosition();
        matrix.pushPose();
        matrix.translate(-eye.x, -eye.y, -eye.z);
        if (boxes.hasUUID("tool") && boxes.getUUID("tool").equals(id)
                && boxes.getString("dim").equals(player.level().dimension().location().toString())) {
            for (Tag entry : boxes.getList("boxes", 10)) {
                var box = (CompoundTag)entry;
                BlockPos min = BlockPos.of(box.getLong("min")), max = BlockPos.of(box.getLong("max"));
                var bounds = new AABB(min, max.offset(1, 1, 1));
                if (!event.getFrustum().isVisible(bounds)) continue;
                boolean selected = mc.screen instanceof PlanScreen screen
                        ? box.getUUID("id").equals(screen.hovered) : box == aimed;
                var color = new Color(box.getInt("color"));
                if (selected && !box.getBoolean("building"))
                    color = deleting && mc.screen == null ? Color.RED : Color.WHITE;
                if (!selected && mc.screen instanceof PlanScreen plans && plans.hovered != null)
                    color = color.darker();
                MyRenderMethods.renderCopy(matrix, min, max, color);
                var buffers = mc.renderBuffers().bufferSource();
                if (selected) {
                    var lines = buffers.getBuffer(com.direwolf20.buildinggadgets2.client.renderer.OurRenderTypes.XRAY_LINES);
                    net.minecraft.client.renderer.LevelRenderer.renderLineBox(matrix, lines, bounds.inflate(0.035),
                            color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, 1f);
                }
                String label = "#" + box.getInt("number");
                matrix.pushPose();
                matrix.translate(bounds.getCenter().x, bounds.maxY + 0.42, bounds.getCenter().z);
                matrix.mulPose(event.getCamera().rotation());
                float scale = selected ? 0.045f : 0.03f;
                matrix.scale(-scale, -scale, scale);
                mc.font.drawInBatch(label, -mc.font.width(label) / 2f, 0, color.getRGB(), true,
                        matrix.last().pose(), buffers, net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH,
                        0x88000000, 15728880);
                matrix.popPose();
            }
        }
        if (!deleting && !(mc.screen instanceof PlanScreen) && (GadgetNBT.getSetting(tool, "bg2_plan") || GadgetNBT.getSetting(tool, "bg2_supply")) && GadgetNBT.hasCopyUUID(tool)) {
            var pos = GadgetNBT.getAnchorPos(tool);
            if (pos.equals(GadgetNBT.nullPos)) pos = VectorHelper.getLookingAt(player, tool).getBlockPos();
            var origin = pos.above().offset(GadgetNBT.getRelativePaste(tool));
            long now = player.level().getGameTime();
            UUID copy = GadgetNBT.getCopyUUID(tool);
            if ((!origin.equals(previous) || !copy.equals(copyId)) && Math.abs(now - lastPreview) >= 4) {
                previous = origin;
                copyId = copy;
                lastPreview = now;
                request(tool, Action.PREVIEW);
            }
            if (preview.hasUUID("tool") && id.equals(preview.getUUID("tool")) && origin.asLong() == preview.getLong("origin")) {
                for (long posKey : preview.getLongArray("purple")) {
                    BlockPos p = origin.offset(BlockPos.of(posKey));
                    MyRenderMethods.renderCopy(matrix, p, p, new Color(0xb154ff));
                }
                for (long posKey : preview.getLongArray("red")) {
                    BlockPos p = origin.offset(BlockPos.of(posKey));
                    MyRenderMethods.renderCopy(matrix, p, p, Color.RED);
                }
            }
        }
        matrix.popPose();
    }

    private OrderScreen(CompoundTag tag) {
        super(Component.literal(tag.getString("type").equals("batch") ? "批量备料" : "备料管理"));
        tool = tag.getUUID("tool");
        canClear = tag.getBoolean("canClear");
        batch = tag.getString("type").equals("batch");
        page = tag.getInt("index");
        total = tag.getInt("total");
        pages = tag.getList("pages", 10);
        if (batch) pages.add(tag);
    }

    private CompoundTag current() { return pages.getCompound(0); }

    static int planColor(UUID tool, CompoundTag row) {
        if (row.getBoolean("building")) return 0xb154ff;
        if (boxes.hasUUID("tool") && tool.equals(boxes.getUUID("tool"))
                && boxes.getString("dim").equals(Minecraft.getInstance().player.level().dimension().location().toString())) {
            for (Tag entry : boxes.getList("boxes", 10)) {
                var box = (CompoundTag)entry;
                if (box.getUUID("id").equals(row.getUUID("id"))) return box.getInt("color");
            }
        }
        return row.getBoolean("ordered") ? 0xffcc22 : 0x469aff;
    }

    private final List<CompoundTag> materials = new ArrayList<>();
    private int quantity = 1, shortages;
    private boolean history, clearing;
    private GuiTextFieldBase amount;

    private long missing(CompoundTag row) {
        return Math.max(0L, row.getLong("need") * quantity - row.getLong("have"));
    }

    private int priority(CompoundTag row) {
        if (missing(row) == 0) return 2;
        return row.contains("reason") ? 0 : 1;
    }

    private void updateMaterials() {
        materials.clear();
        shortages = 0;
        for (Tag entry : current().getList("rows", 10)) {
            var row = (CompoundTag)entry;
            materials.add(row);
            if (!history && missing(row) > 0) shortages++;
        }
        if (!history) materials.sort(Comparator.comparingInt(this::priority));
        if (batch) submit.active = quantity > 0 && !materials.isEmpty();
    }

    private void adjust(int direction) {
        long step = Screen.hasShiftDown() ? 10 : 1;
        amount.setValue(Long.toString(Math.max(1, Math.min(Integer.MAX_VALUE, quantity + direction * step))));
    }

    private void quantityControls() {
        int x = width / 2 - 120 + 26;
        int y = top + 21;
        amount = addRenderableWidget(new GuiTextFieldBase(font, x + 13, y, 40));
        amount.setMaxLength(10);
        amount.setFilter(s -> s.isEmpty() || s.matches("[0-9]+") && Long.parseLong(s) <= Integer.MAX_VALUE);
        amount.setValue(quantity == 0 ? "" : Integer.toString(quantity));
        amount.setResponder(s -> {
            quantity = amount.getInt();
            scroll = 0;
            updateMaterials();
        });
        addRenderableWidget(new DireButton(x, y - 1, 12, 17, Component.literal("-"), b -> adjust(-1)));
        addRenderableWidget(new DireButton(x + 54, y - 1, 12, 17, Component.literal("+"), b -> adjust(1)));
        x += 76;
        for (String preset : List.of("1", "5", "10", "32", "64")) {
            addRenderableWidget(Button.builder(Component.literal(preset), b -> amount.setValue(preset))
                    .bounds(x, y - 2, 24, 19).build());
            x += 28;
        }
    }

    @Override
    protected void init() {
        left = Math.max(10, (width - 332) / 2);
        right = width - left;
        history = current().getBoolean("history");
        if (clearing) {
            layout(0, 0, 0, 0, 65);
            action("取消", () -> confirmClear(false));
            action("确认清空", () -> confirmClear(true));
            centerActions(top + 45);
            return;
        }
        int size = current().getList("rows", 10).size();
        int header = pages.isEmpty() ? 22 : batch || total > 1 ? 46 : 37;
        layout(size, 10, 21, header + (size > 0 ? 14 : 0), 49);
        if (batch) {
            action("取消", this::onClose);
            submit = action("确认下单", () -> {
                PacketHandler.sendToServer(new Request(Action.BUY, tool, quantity, tool));
                onClose();
            });
            quantityControls();
        } else {
            if (total > 1) {
                int mid = width / 2;
                addRenderableWidget(Button.builder(Component.literal("<"), b -> turn(-1))
                        .bounds(mid - 120, top + 16, 20, 19).build());
                addRenderableWidget(Button.builder(Component.literal(">"), b -> turn(1))
                        .bounds(mid + 100, top + 16, 20, 19).build());
            }
            action("规划列表", () -> send(Action.PLANS, tool));
            if (current().getBoolean("cancel")) action("取消等待", () -> {
                send(Action.CANCEL, current().getUUID("id"));
                onClose();
            });
            if (current().getBoolean("delete"))
                action("删除本条", () -> send(Action.DELETE, current().getUUID("id")));
            if (canClear) action("清空历史", () -> {
                clearing = true;
                rebuildWidgets();
            });
            action("关闭", this::onClose);
        }
        updateMaterials();
        centerActions(first + visible * 21 + 29);
    }

    private void confirmClear(boolean yes) {
        clearing = false;
        rebuildWidgets();
        if (yes) send(Action.CLEAR_HISTORY, tool);
    }

    @Override
    public void onClose() {
        if (clearing) confirmClear(false);
        else super.onClose();
    }

    private void send(Action action, UUID id) {
        PacketHandler.sendToServer(new Request(action, tool, action == Action.PLANS ? 0 : page, id));
    }

    @Override
    public void tick() {
        if (!batch && !clearing && ++refreshTicks >= 40) {
            refreshTicks = 0;
            send(Action.REFRESH, tool);
        }
    }

    private void turn(int step) {
        PacketHandler.sendToServer(new Request(Action.MANAGE, tool, page + step, tool));
    }

    @Override
    public boolean mouseScrolled(double x, double y, double delta) {
        if (!clearing) scroll = Math.max(0, Math.min(materials.size() - visible, scroll - (int)Math.signum(delta)));
        return true;
    }

    private void rightText(GuiGraphics g, String text, int x, int y, int color) {
        g.drawString(font, text, x - font.width(text), y, color);
    }

    private String number(long value) {
        return value <= 99999999 ? Long.toString(value) : String.format(Locale.ROOT, "%.2g", (double)value);
    }

    private void summary(GuiGraphics g, int y) {
        String text = "共 " + materials.size() + " 种材料";
        int color = 0xffffff;
        if (pages.isEmpty()) text = "暂无记录";
        else if (materials.isEmpty()) text = batch ? "暂无材料" : "暂无剩余需求";
        else if (quantity == 0) text = "请输入数量";
        else if (!history && shortages == 0) {
            text = "材料已齐备";
            color = 0x55ff55;
        } else if (!history) text += "，§e缺少 " + shortages + " 种";
        g.drawCenteredString(font, text, width / 2, y, color);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        int mid = width / 2;
        if (clearing) {
            g.drawCenteredString(font, "清空历史？", mid, top, 0xffffff);
            g.drawCenteredString(font, "仅清理已结束且没有关联规划的记录", mid, top + 19, 0xffffff);
            super.render(g, mx, my, partial);
            return;
        }
        g.drawCenteredString(font, title, mid, top, 0xffffff);
        if (batch) g.drawString(font, "数量", mid - 120, top + 25, 0xffffff);
        else if (!pages.isEmpty()) {
            String label = current().getString("name");
            if (total > 1) label += "   " + (page + 1) + "/" + total;
            g.drawCenteredString(font, label, mid, top + (total > 1 ? 22 : 18), 0xffffff);
        }
        super.render(g, mx, my, partial);
        int end = right - 6;
        int column = 52;
        int needX = history ? end : end - 2 * column;
        if (visible > 0) {
            g.drawString(font, "材料", left + 5, first - 12, 0xffffff);
            rightText(g, history ? "原需求" : "需求", needX, first - 12, 0xffffff);
            if (!history) {
                rightText(g, "库存", end - column, first - 12, 0xffffff);
                rightText(g, "缺少", end, first - 12, 0xffffff);
            }
        }
        CompoundTag hover = null;
        for (int i = 0; i < visible; i++) {
            var row = materials.get(scroll + i);
            int y = first + i * 21;
            if (drawRow(g, y, 21, mx, my)) hover = row;
            g.renderItem(ItemStack.of(row.getCompound("icon")), left + 4, y + 2);
            MaterialListGUI.renderScrollingString(g, font, Component.literal(row.getString("name")),
                    left + 24, y + 6, needX - column, 0xffffff);
            rightText(g, number(row.getLong("need") * quantity), needX, y + 6, 0xffffff);
            if (history) continue;
            long have = row.getLong("have");
            boolean infinite = have == Long.MAX_VALUE;
            rightText(g, infinite ? "∞" : number(have), end - column, y + 6, infinite ? 0x55ff55 : 0xffffff);
            long gap = missing(row);
            int color = gap == 0 ? 0x999999 : row.contains("reason") ? 0xff5555 : 0xffff55;
            rightText(g, gap == 0 ? "—" : number(gap), end, y + 6, color);
        }
        drawScroll(g, materials.size(), 21);
        summary(g, first + visible * 21 + 7);
        if (hover != null) {
            var stack = ItemStack.of(hover.getCompound("icon"));
            var lines = new ArrayList<>(getTooltipFromItem(minecraft, stack));
            if (!history && missing(hover) > 0 && hover.contains("reason"))
                lines.add(Component.literal(hover.getString("reason")).withStyle(net.minecraft.ChatFormatting.RED));
            g.renderComponentTooltip(font, lines, mx, my);
        }
    }
}
