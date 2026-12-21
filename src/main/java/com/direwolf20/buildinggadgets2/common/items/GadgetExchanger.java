package com.direwolf20.buildinggadgets2.common.items;

import com.direwolf20.buildinggadgets2.api.gadgets.GadgetTarget;
import com.direwolf20.buildinggadgets2.common.blocks.RenderBlock;
import com.direwolf20.buildinggadgets2.common.events.ServerBuildList;
import com.direwolf20.buildinggadgets2.common.events.ServerTickHandler;
import com.direwolf20.buildinggadgets2.common.network.PacketHandler;
import com.direwolf20.buildinggadgets2.common.network.packets.PacketOpenAreaGUI;
import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.integration.AE2CableBusHandler;
import com.direwolf20.buildinggadgets2.integration.AE2Integration;
import com.direwolf20.buildinggadgets2.setup.Config;
import com.direwolf20.buildinggadgets2.util.BuildingUtils;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.GadgetUtils;
import com.direwolf20.buildinggadgets2.util.Styles;
import com.direwolf20.buildinggadgets2.util.VectorHelper;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.direwolf20.buildinggadgets2.util.modes.BaseMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import javax.annotation.Nullable;
import java.util.*;

import static com.direwolf20.buildinggadgets2.util.BuildingUtils.hasEnoughEnergy;
import static com.direwolf20.buildinggadgets2.util.BuildingUtils.useEnergy;

public class GadgetExchanger extends BaseGadget {
    public GadgetExchanger() {
        super();
    }

    @Override
    public int getEnergyMax() {
        return Config.EXCHANGINGGADGET_MAXPOWER.get();
    }

    @Override
    public int getEnergyCost() {
        return Config.EXCHANGINGGADGET_COST.get();
    }

    @OnlyIn(Dist.CLIENT)
    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        Minecraft mc = Minecraft.getInstance();

        if (level == null || mc.player == null) {
            return;
        }

        boolean sneakPressed = Screen.hasShiftDown();

        if (sneakPressed) {
            BaseMode mode = GadgetNBT.getMode(stack);
            tooltip.add(Component.translatable("buildinggadgets2.tooltips.mode", Component.translatable(mode.i18n())).setStyle(Styles.AQUA));
            tooltip.add(Component.translatable("buildinggadgets2.tooltips.range", GadgetNBT.getToolRange(stack)).setStyle(Styles.LT_PURPLE));
            String cableId = GadgetNBT.getAeCable(stack);
            if (cableId != null && AE2Integration.isLoaded()) {
                tooltip.add(Component.translatable("buildinggadgets2.tooltips.blockstate", BuildingUtils.getAeCableStack(cableId).getHoverName()).setStyle(Styles.DK_GREEN));
            } else {
                tooltip.add(Component.translatable("buildinggadgets2.tooltips.blockstate", GadgetNBT.getGadgetBlockState(stack).getBlock().getName()).setStyle(Styles.DK_GREEN));
            }
        }
    }

    public static final String[] AREA_KEYS = {"areastart", "areaend", "areaoldstate", "areaoldcable", "blockstate", "ae2cable"};

    public static void sendAreaSnapshot(ServerPlayer player, ItemStack gadget) {
        CompoundTag full = gadget.getOrCreateTag();
        CompoundTag snapshot = new CompoundTag();
        for (String key : AREA_KEYS) {
            if (full.contains(key)) snapshot.put(key, full.get(key).copy());
        }
        PacketHandler.sendTo(new PacketOpenAreaGUI(snapshot), player);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack gadget = player.getItemInHand(hand);
        if (level.isClientSide()) {
            return InteractionResultHolder.success(gadget);
        }
        String pick = GadgetNBT.getAreaPick(gadget);
        if (pick.isEmpty()) {
            return super.use(level, player, hand);
        }

        if (player.isShiftKeyDown()) {
            GadgetNBT.setAreaPick(gadget, null);
            player.displayClientMessage(Component.translatable("buildinggadgets2.messages.areapickcancel"), true);
            sendAreaSnapshot((ServerPlayer) player, gadget);
            return InteractionResultHolder.success(gadget);
        }

        BlockHitResult lookingAt = VectorHelper.getLookingAt(player, gadget);
        BlockPos pos = lookingAt.getBlockPos();
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getBlock() instanceof RenderBlock) {
            player.displayClientMessage(Component.translatable("buildinggadgets2.messages.invalidblock"), true);
            return InteractionResultHolder.success(gadget);
        }

        boolean validBlock = GadgetUtils.isValidBlockState(state, level, pos) && !(state.getBlock() instanceof RenderBlock);
        String cableId = AE2Integration.isLoaded() ? AE2CableBusHandler.getCablePartId(level, pos) : null;
        switch (pick) {
            case "a" -> {
                GadgetNBT.setAreaStartPos(gadget, pos);
                player.displayClientMessage(Component.translatable("buildinggadgets2.messages.areaposaset", pos.toShortString()), true);
            }
            case "b" -> {
                GadgetNBT.setAreaEndPos(gadget, pos);
                player.displayClientMessage(Component.translatable("buildinggadgets2.messages.areaposbset", pos.toShortString()), true);
            }
            case "old" -> {
                if (!validBlock) {
                    player.displayClientMessage(Component.translatable("buildinggadgets2.messages.invalidblock"), true);
                    return InteractionResultHolder.success(gadget);
                }
                GadgetNBT.setAreaOldBlockState(gadget, GadgetUtils.cleanBlockState(state));
                GadgetNBT.setAreaOldCable(gadget, cableId);
                Component name = cableId != null ? BuildingUtils.getAeCableStack(cableId).getHoverName() : state.getBlock().getName();
                player.displayClientMessage(Component.translatable("buildinggadgets2.messages.areaoldset", name), true);
            }
            case "new" -> {
                if (!validBlock) {
                    player.displayClientMessage(Component.translatable("buildinggadgets2.messages.invalidblock"), true);
                    return InteractionResultHolder.success(gadget);
                }
                GadgetUtils.setBlockState(gadget, state);
                GadgetNBT.setAeCable(gadget, cableId);
                Component name = cableId != null ? BuildingUtils.getAeCableStack(cableId).getHoverName() : state.getBlock().getName();
                player.displayClientMessage(Component.translatable("buildinggadgets2.messages.areanewset", name), true);
            }
            default -> {
            }
        }

        GadgetNBT.setAreaPick(gadget, null);
        sendAreaSnapshot((ServerPlayer) player, gadget);
        return InteractionResultHolder.success(gadget);
    }

    public void executeAreaExchange(ServerPlayer player, ItemStack gadget) {
        BlockPos areaStart = GadgetNBT.getAreaStartPos(gadget);
        BlockPos areaEnd = GadgetNBT.getAreaEndPos(gadget);
        BlockState oldState = GadgetNBT.getAreaOldBlockState(gadget);
        BlockState newState = GadgetNBT.getGadgetBlockState(gadget);
        String oldCable = AE2Integration.isLoaded() ? GadgetNBT.getAreaOldCable(gadget) : null;
        String newCable = AE2Integration.isLoaded() ? GadgetNBT.getAeCable(gadget) : null;
        boolean hasOld = oldCable != null || !oldState.isAir();
        boolean hasNew = newCable != null || !newState.isAir();
        if (areaStart.equals(GadgetNBT.nullPos) || areaEnd.equals(GadgetNBT.nullPos)
                || !hasOld || !hasNew || ((oldCable != null) != (newCable != null))) {
            return;
        }

        BaseMode mode = GadgetNBT.getMode(gadget);
        ArrayList<StatePos> buildList = mode.collectArea(player, gadget);
        if (buildList.isEmpty()) {
            if (!BaseMode.isAreaTooLarge(areaStart, areaEnd)) {
                player.displayClientMessage(Component.translatable("buildinggadgets2.messages.areaempty"), true);
            }
            return;
        }

        UUID buildUUID;
        if (oldCable != null) {
            buildUUID = BuildingUtils.swapAeCables(player.level(), player, buildList, areaStart, gadget, oldCable, newCable);
        } else {
            buildUUID = BuildingUtils.exchange(player.level(), player, buildList, areaStart, gadget, true, true);
        }
        GadgetUtils.addToUndoList(player.level(), gadget, new ArrayList<>(), buildUUID);
        GadgetNBT.clearAnchorPos(gadget);
    }

    @Override
    InteractionResultHolder<ItemStack> onAction(ItemActionContext context) {
        var gadget = context.stack();
        BlockPos hitPos = getHitPos(context);

        if (AE2Integration.isLoaded() && GadgetNBT.getAeCable(gadget) != null) {
            return aeCableAction(context, hitPos);
        }

        BlockState setState = GadgetNBT.getGadgetBlockState(gadget);
        if (setState.isAir()) return InteractionResultHolder.pass(gadget);

        var mode = GadgetNBT.getMode(gadget);
        ArrayList<StatePos> buildList = mode.collect(context.hitResult().getDirection(), context.player(), hitPos, setState);

        UUID buildUUID = BuildingUtils.exchange(context.level(), context.player(), buildList, hitPos, gadget, true, true);
        GadgetUtils.addToUndoList(context.level(), gadget, new ArrayList<>(), buildUUID);
        GadgetNBT.clearAnchorPos(gadget);
        return InteractionResultHolder.success(gadget);
    }

    private InteractionResultHolder<ItemStack> aeCableAction(ItemActionContext context, BlockPos hitPos) {
        var gadget = context.stack();
        String newCableId = GadgetNBT.getAeCable(gadget);
        String oldCableId = AE2CableBusHandler.getCablePartId(context.level(), hitPos);
        if (oldCableId == null) {
            context.player().displayClientMessage(Component.translatable("buildinggadgets2.messages.invalidblock"), true);
            return InteractionResultHolder.success(gadget);
        }
        if (oldCableId.equals(newCableId)) return InteractionResultHolder.success(gadget);

        var mode = GadgetNBT.getMode(gadget);
        ArrayList<StatePos> buildList = mode.collect(context.hitResult().getDirection(), context.player(), hitPos, GadgetNBT.getGadgetBlockState(gadget));
        UUID buildUUID = BuildingUtils.swapAeCables(context.level(), context.player(), buildList, hitPos, gadget, oldCableId, newCableId);
        GadgetUtils.addToUndoList(context.level(), gadget, new ArrayList<>(), buildUUID);
        GadgetNBT.clearAnchorPos(gadget);
        return InteractionResultHolder.success(gadget);
    }

    /**
     * Selects the block assuming you're actually looking at one
     */
    @Override
    InteractionResultHolder<ItemStack> onShiftAction(ItemActionContext context) {
        BlockState blockState = context.level().getBlockState(context.pos());
        if (!GadgetUtils.isValidBlockState(blockState, context.level(), context.pos()) || blockState.getBlock() instanceof RenderBlock) {
            context.player().displayClientMessage(Component.translatable("buildinggadgets2.messages.invalidblock"), true);
            return super.onShiftAction(context);
        }
        String cableId = AE2Integration.isLoaded() ? AE2CableBusHandler.getCablePartId(context.level(), context.pos()) : null;
        if (GadgetUtils.setBlockState(context.stack(), blockState)) {
            GadgetNBT.setAeCable(context.stack(), cableId);
            return InteractionResultHolder.success(context.stack());
        }

        return super.onShiftAction(context);
    }

    /**
     * Undo is handled differently for exchanger - we want to look at what the blocks that were replaced were previously, and grab them from the players inventory to undo it.
     */
    @Override
    public void undo(Level level, Player player, ItemStack gadget) {
        if (!canUndo(level, player, gadget)) return;
        BG2Data bg2Data = BG2Data.get(Objects.requireNonNull(level.getServer()).overworld());
        UUID buildUUID = GadgetNBT.popUndoList(gadget);
        ServerTickHandler.stopBuilding(buildUUID);
        ArrayList<StatePos> undoList = bg2Data.popUndoList(buildUUID);
        if (undoList == null || undoList.isEmpty()) return;
        String[] aeSwap = AE2Integration.isLoaded() ? bg2Data.popAeCableUndo(buildUUID) : null;
        Collections.reverse(undoList);
        UUID newBuildUUID = UUID.randomUUID();

        for (StatePos pos : undoList) {
            if (pos.state.isAir()) continue; //Since we store air now
            if (!pos.state.canSurvive(level, pos.pos)) continue;
            if (!player.isCreative() && !hasEnoughEnergy(gadget)) {
                player.displayClientMessage(Component.translatable("buildinggadgets2.messages.outofpower"), true);
                break; //Break out if we're out of power
            }
            if (!player.isCreative())
                useEnergy(gadget);
            if (aeSwap != null)
                ServerTickHandler.addToMap(newBuildUUID, new StatePos(pos.state, pos.pos), level, GadgetNBT.getRenderTypeByte(gadget), player, true, true, gadget, ServerBuildList.BuildType.AE_CABLE_SWAP, true, GadgetNBT.nullPos);
            else
                ServerTickHandler.addToMap(newBuildUUID, new StatePos(pos.state, pos.pos), level, GadgetNBT.getRenderTypeByte(gadget), player, true, true, gadget, ServerBuildList.BuildType.EXCHANGE, true, GadgetNBT.nullPos);
        }
        if (aeSwap != null)
            ServerTickHandler.addAeCableSwap(newBuildUUID, aeSwap[1], aeSwap[0]);
    }

    /**
     * Used to retrieve the correct building modes in various places
     */
    @Override
    public GadgetTarget gadgetTarget() {
        return GadgetTarget.EXCHANGING;
    }

    /**
     * For Silk Touch
     */
    @Override
    public int getEnchantmentValue(ItemStack stack) {
        return 3;
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return true;
    }

    @Override
    public boolean isBookEnchantable(ItemStack stack, ItemStack book) {
        return EnchantmentHelper.getEnchantments(book).containsKey(Enchantments.SILK_TOUCH) || super.isBookEnchantable(stack, book);
    }

    @Override
    public boolean canApplyAtEnchantingTable(ItemStack stack, Enchantment enchantment) {
        return enchantment == Enchantments.SILK_TOUCH || super.canApplyAtEnchantingTable(stack, enchantment);
    }
}
