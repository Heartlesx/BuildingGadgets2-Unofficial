package com.direwolf20.buildinggadgets2.client.screen;

import com.direwolf20.buildinggadgets2.common.network.PacketHandler;
import com.direwolf20.buildinggadgets2.common.network.packets.PacketAreaAction;
import com.direwolf20.buildinggadgets2.util.BuildingUtils;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

public class AreaExchangeGUI extends Screen {
    private static final int BUTTON_WIDTH = 68;
    private static final int BUTTON_HEIGHT = 20;
    private static final int MAX_VOLUME = 100000;

    private final ItemStack tool;

    private BlockPos areaStart;
    private BlockPos areaEnd;
    private BlockState oldState;
    private String oldCable;
    private BlockState newState;
    private String newCable;

    public AreaExchangeGUI(ItemStack tool) {
        super(Component.translatable("buildinggadgets2.screen.areaheading"));
        this.tool = tool;
    }

    private void readTool() {
        areaStart = GadgetNBT.getAreaStartPos(tool);
        areaEnd = GadgetNBT.getAreaEndPos(tool);
        oldState = GadgetNBT.getAreaOldBlockState(tool);
        oldCable = GadgetNBT.getAreaOldCable(tool);
        newState = GadgetNBT.getGadgetBlockState(tool);
        newCable = GadgetNBT.getAeCable(tool);
    }

    private boolean hasA() {
        return !areaStart.equals(GadgetNBT.nullPos);
    }

    private boolean hasB() {
        return !areaEnd.equals(GadgetNBT.nullPos);
    }

    private boolean hasOld() {
        return oldCable != null || !oldState.isAir();
    }

    private boolean hasNew() {
        return newCable != null || !newState.isAir();
    }

    private boolean isCableMismatch() {
        return hasOld() && hasNew() && ((oldCable != null) != (newCable != null));
    }

    private boolean isReady() {
        return hasA() && hasB() && hasOld() && hasNew() && !isCableMismatch();
    }

    private boolean isVolumeTooLarge() {
        if (!hasA() || !hasB()) return false;
        long size = 1;
        long[] dims = {
                Math.abs((long) areaStart.getX() - areaEnd.getX()) + 1,
                Math.abs((long) areaStart.getY() - areaEnd.getY()) + 1,
                Math.abs((long) areaStart.getZ() - areaEnd.getZ()) + 1
        };
        for (long dim : dims) {
            if (dim > MAX_VOLUME || size > MAX_VOLUME / dim) return true;
            size *= dim;
        }
        return false;
    }

    private long getVolume() {
        long size = 1;
        size *= Math.abs((long) areaStart.getX() - areaEnd.getX()) + 1;
        size *= Math.abs((long) areaStart.getY() - areaEnd.getY()) + 1;
        size *= Math.abs((long) areaStart.getZ() - areaEnd.getZ()) + 1;
        return size;
    }

    @Override
    public void init() {
        super.init();
        readTool();

        int x = width / 2;
        int y = height / 2;
        int buttonX = x + 105;

        addRenderableWidget(Button.builder(Component.translatable("buildinggadgets2.screen.select"), b -> {
            PacketHandler.sendToServer(new PacketAreaAction("old"));
            onClose();
        }).pos(buttonX, y - 56).size(BUTTON_WIDTH, BUTTON_HEIGHT).build());

        addRenderableWidget(Button.builder(Component.translatable("buildinggadgets2.screen.select"), b -> {
            PacketHandler.sendToServer(new PacketAreaAction("new"));
            onClose();
        }).pos(buttonX, y - 32).size(BUTTON_WIDTH, BUTTON_HEIGHT).build());

        addRenderableWidget(Button.builder(Component.translatable("buildinggadgets2.screen.selecta"), b -> {
            PacketHandler.sendToServer(new PacketAreaAction("a"));
            onClose();
        }).pos(buttonX, y - 8).size(BUTTON_WIDTH, BUTTON_HEIGHT).build());

        addRenderableWidget(Button.builder(Component.translatable("buildinggadgets2.screen.selectb"), b -> {
            PacketHandler.sendToServer(new PacketAreaAction("b"));
            onClose();
        }).pos(buttonX, y + 16).size(BUTTON_WIDTH, BUTTON_HEIGHT).build());

        addRenderableWidget(Button.builder(Component.translatable("buildinggadgets2.screen.clear"), b -> {
            PacketHandler.sendToServer(new PacketAreaAction("clear_area"));
        }).pos(buttonX, y + 40).size(BUTTON_WIDTH, BUTTON_HEIGHT).build());

        Button executeButton = Button.builder(Component.translatable("buildinggadgets2.screen.areaexecute"), b -> {
            PacketHandler.sendToServer(new PacketAreaAction("execute"));
            onClose();
        }).pos(x - 72, y + 92).size(70, BUTTON_HEIGHT).build();
        executeButton.active = isReady() && !isVolumeTooLarge();
        addRenderableWidget(executeButton);

        addRenderableWidget(Button.builder(Component.translatable("buildinggadgets2.screen.close"), b -> onClose())
                .pos(x + 2, y + 92).size(70, BUTTON_HEIGHT).build());
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks) {
        int x = width / 2;
        int y = height / 2;
        int left = x - 170;

        guiGraphics.drawCenteredString(font, Component.translatable("buildinggadgets2.screen.areaheading"), x, y - 86, 0xFFFFFF);

        drawBlockRow(guiGraphics, x, y - 56, Component.translatable("buildinggadgets2.screen.oldblock").append(": "), oldState, oldCable);
        drawBlockRow(guiGraphics, x, y - 32, Component.translatable("buildinggadgets2.screen.newblock").append(": "), newState, newCable);

        drawPosRow(guiGraphics, left, y - 8, "buildinggadgets2.screen.posa", areaStart, hasA());
        drawPosRow(guiGraphics, left, y + 16, "buildinggadgets2.screen.posb", areaEnd, hasB());

        if (hasA() && hasB()) {
            if (isVolumeTooLarge()) {
                guiGraphics.drawString(font, Component.translatable("buildinggadgets2.screen.areavolumeover", MAX_VOLUME), left, y + 46, 0xFF5555);
            } else {
                guiGraphics.drawString(font, Component.translatable("buildinggadgets2.screen.areavolume", getVolume()), left, y + 46, 0xFFFFFF);
            }
        }

        if (isCableMismatch()) {
            guiGraphics.drawString(font, Component.translatable("buildinggadgets2.screen.areamismatch"), left, y + 70, 0xFF5555);
        } else if (!isReady()) {
            List<String> missing = new ArrayList<>();
            if (!hasOld()) missing.add(Component.translatable("buildinggadgets2.screen.oldblock").getString());
            if (!hasNew()) missing.add(Component.translatable("buildinggadgets2.screen.newblock").getString());
            if (!hasA()) missing.add(Component.translatable("buildinggadgets2.screen.posa").getString());
            if (!hasB()) missing.add(Component.translatable("buildinggadgets2.screen.posb").getString());
            guiGraphics.drawString(font, Component.translatable("buildinggadgets2.screen.areamissing", String.join(", ", missing)), left, y + 70, 0xFFFF55);
        } else if (oldCable == null && oldState.hasBlockEntity() && !GadgetNBT.getSetting(tool, "affecttiles")) {
            guiGraphics.drawString(font, Component.translatable("buildinggadgets2.screen.areaoldbehint"), left, y + 70, 0xFFFF55);
        } else {
            guiGraphics.drawString(font, Component.translatable("buildinggadgets2.screen.areaready"), left, y + 70, 0x55FF55);
        }

        super.render(guiGraphics, mouseX, mouseY, partialTicks);
    }

    private void drawBlockRow(GuiGraphics guiGraphics, int x, int rowY, Component label, BlockState state, String cableId) {
        int left = x - 170;
        guiGraphics.drawString(font, label, left, rowY + 6, 0xFFFFFF);
        boolean selected = cableId != null || !state.isAir();
        if (!selected) {
            guiGraphics.drawString(font, Component.translatable("buildinggadgets2.screen.areanotset"), x - 28, rowY + 6, 0xAAAAAA);
            return;
        }
        ItemStack icon = getIcon(state, cableId);
        if (!icon.isEmpty()) {
            guiGraphics.renderItem(icon, x - 48, rowY + 2);
        }
        String name = font.plainSubstrByWidth(getName(state, cableId), 122);
        guiGraphics.drawString(font, name, x - 28, rowY + 6, 0xFFFFFF);
    }

    private void drawPosRow(GuiGraphics guiGraphics, int left, int rowY, String labelKey, BlockPos pos, boolean set) {
        Component value = set ? Component.literal(pos.toShortString()) : Component.translatable("buildinggadgets2.screen.areanotset");
        guiGraphics.drawString(font, Component.translatable(labelKey).append(": ").append(value), left, rowY + 6, set ? 0xFFFFFF : 0xAAAAAA);
    }

    private ItemStack getIcon(BlockState state, String cableId) {
        if (cableId != null) return BuildingUtils.getAeCableStack(cableId);
        return new ItemStack(state.getBlock().asItem());
    }

    private String getName(BlockState state, String cableId) {
        if (cableId != null) {
            ItemStack stack = BuildingUtils.getAeCableStack(cableId);
            return stack.isEmpty() ? cableId : stack.getHoverName().getString();
        }
        return state.getBlock().getName().getString();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
