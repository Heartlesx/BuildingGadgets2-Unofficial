package com.direwolf20.buildinggadgets2.util.modes;

import com.direwolf20.buildinggadgets2.BuildingGadgets2;
import com.direwolf20.buildinggadgets2.common.blocks.RenderBlock;
import com.direwolf20.buildinggadgets2.common.items.BaseGadget;
import com.direwolf20.buildinggadgets2.common.items.GadgetExchanger;
import com.direwolf20.buildinggadgets2.integration.AE2CableBusHandler;
import com.direwolf20.buildinggadgets2.integration.AE2Integration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.GadgetUtils;
import com.direwolf20.buildinggadgets2.util.VectorHelper;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.NotNull;

import java.util.*;
import java.util.stream.Collectors;

public abstract class BaseMode implements Comparable<BaseMode> {
    public boolean isExchanging;

    public BaseMode(boolean isExchanging) {
        this.isExchanging = isExchanging;
    }

    /**
     * Collects a list of blocks that should be used when building and rendering the mode - Checks for an Anchor first
     */
    public final ArrayList<StatePos> collect(Direction hitSide, Player player, BlockPos start, BlockState state) {
        ItemStack gadget = BaseGadget.getGadget(player);
        final ArrayList<StatePos> buildList = new ArrayList<>();
        if (!player.mayBuild())
            return buildList;
        ArrayList<BlockPos> anchorList = GadgetNBT.getAnchorList(gadget);
        if (anchorList.isEmpty()) {
            //if (!isExchanging || !player.level().getBlockState(start).equals(state))
                buildList.addAll(collectWorld(hitSide, player, start, state));
        } else {
            ArrayList<BlockPos> posList = GadgetNBT.getAnchorList(gadget);
            posList.forEach(e -> buildList.add(new StatePos(state, e)));
        }
        return buildList;
    }

    public static long areaSize(BlockPos areaStart, BlockPos areaEnd) {
        int maxSize = 100000;
        long size = 1;
        for (long dim : new long[]{
                Math.abs((long) areaStart.getX() - areaEnd.getX()) + 1,
                Math.abs((long) areaStart.getY() - areaEnd.getY()) + 1,
                Math.abs((long) areaStart.getZ() - areaEnd.getZ()) + 1}) {
            if (dim > maxSize || size > maxSize / dim) {
                return maxSize + 1L;
            }
            size *= dim;
        }
        return size;
    }

    public static boolean isAreaTooLarge(BlockPos areaStart, BlockPos areaEnd) {
        return areaSize(areaStart, areaEnd) > 100000;
    }

    public ArrayList<StatePos> collectArea(Player player, ItemStack gadget) {
        ArrayList<StatePos> buildList = new ArrayList<>();
        if (!player.mayBuild()) return buildList;
        Level level = player.level();
        BlockPos areaStart = GadgetNBT.getAreaStartPos(gadget);
        BlockPos areaEnd = GadgetNBT.getAreaEndPos(gadget);
        if (areaStart.equals(GadgetNBT.nullPos) || areaEnd.equals(GadgetNBT.nullPos)) return buildList;
        BlockState oldState = GadgetNBT.getAreaOldBlockState(gadget);
        BlockState newState = GadgetNBT.getGadgetBlockState(gadget);
        String oldCable = AE2Integration.isLoaded() ? GadgetNBT.getAreaOldCable(gadget) : null;
        String newCable = AE2Integration.isLoaded() ? GadgetNBT.getAeCable(gadget) : null;
        boolean aeCableMode = oldCable != null;
        if (aeCableMode) {
            if (newCable == null) return buildList;
        } else {
            if (oldState.isAir() || newState.isAir() || newCable != null) return buildList;
        }
        if (isAreaTooLarge(areaStart, areaEnd)) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.translatable("buildinggadgets2.messages.areatoolarge", 100000, areaSize(areaStart, areaEnd)), false);
            }
            return buildList;
        }
        boolean affectTiles = GadgetNBT.getSetting(gadget, "affecttiles");
        AABB area = new AABB(areaStart, areaEnd);
        BlockPos.betweenClosedStream(area).map(BlockPos::immutable).forEach(pos -> {
            if (pos.getY() >= level.getMaxBuildHeight() || pos.getY() < level.getMinBuildHeight()) return;
            BlockState posState = level.getBlockState(pos);
            if (posState.isAir()) return;
            if (aeCableMode) {
                String posCable = AE2CableBusHandler.getCablePartId(level, pos);
                if (posCable == null || !posCable.equals(oldCable) || posCable.equals(newCable)) return;
            } else {
                if (!GadgetUtils.isValidBlockState(posState, level, pos)) return;
                if (posState.hasBlockEntity() && !affectTiles) return;
                if (posState.getBlock() != oldState.getBlock()) return;
            }
            if (!newState.canSurvive(level, pos)) return;
            if (!level.mayInteract(player, pos)) return;
            buildList.add(new StatePos(newState, pos.subtract(areaStart)));
        });
        return buildList;
    }

    public abstract ArrayList<StatePos> collectWorld(Direction hitSide, Player player, BlockPos start, BlockState state);

    public abstract ResourceLocation getId();

    /**
     * Used for translations
     */
    public String i18n() {
        return BuildingGadgets2.MODID + ".modes." + this.getId().getPath();
    }

    /**
     * Used when displaying the mode selection wheel
     */
    public ResourceLocation icon() {
        return new ResourceLocation(BuildingGadgets2.MODID, "textures/gui/mode/" + getId().getPath() + ".png");
    }

    public boolean isPosValid(Level level, Player player, BlockPos blockPos, BlockState blockState) {
        ItemStack gadget = BaseGadget.getGadget(player);
        if (!isExchangingValid(level, player, blockPos, gadget)) return false;
        if ((blockPos.getY() >= level.getMaxBuildHeight() || blockPos.getY() < level.getMinBuildHeight()))
            return false;
        if (!blockState.canSurvive(level, blockPos)) return false; //Seeds on tilled earth, cactus, sugarcane, etc
        if (!level.mayInteract(player, blockPos)) return false; //Chunk Protection like spawn and FTB Utils
        if (!isExchanging) {
            if (!level.getBlockState(blockPos).canBeReplaced())
                return false;
        }
        return true;
    }

    public ArrayList<StatePos> removeUnConnected(Level level, Player player, BlockPos startAt, ArrayList<StatePos> coordinates, Direction hitSide) {
        if (coordinates.isEmpty()) return coordinates;
        Map<BlockPos, BlockState> coordinatesPositions = coordinates.stream().collect(Collectors.toMap(e -> e.pos, e -> e.state));
        Set<StatePos> visitedBlocks = new HashSet<>(); //Blocks we've checked
        Queue<BlockPos> blocksToVisit = new LinkedList<>(); //Blocks we need to check
        blocksToVisit.offer(startAt); //Add the starting block to 'need to check'

        while (!blocksToVisit.isEmpty()) {
            BlockPos currentPos = blocksToVisit.poll(); //Get the current block to check

            if (!visitedBlocks.contains(new StatePos(coordinatesPositions.get(currentPos), currentPos)) && coordinatesPositions.containsKey(currentPos)) { //If we haven't added it already its in our list of coords we might place in
                visitedBlocks.add(new StatePos(coordinatesPositions.get(currentPos), currentPos)); //This is a list of blocks that we considered valid

                for (Direction direction : Direction.stream().filter(e -> !e.getAxis().equals(hitSide.getAxis())).toList()) { //Grab all the blocks around this one based on hitSide and add to the list to check out
                    BlockPos nextPos = currentPos.relative(direction);
                    if (coordinatesPositions.containsKey(nextPos)) { //Only if its inside our list of coords to check.
                        blocksToVisit.offer(nextPos);
                    }
                }
            }
        }
        return new ArrayList<>(visitedBlocks);
    }

    public boolean isExchangingValid(Level level, Player player, BlockPos pos, ItemStack gadget) {
        if (!isExchanging) return true; //Don't do these checks if we're not exchanging
        BlockState oldState = level.getBlockState(pos);
        if (oldState.isAir())
            return false;
        if (AE2Integration.isLoaded() && gadget.getItem() instanceof GadgetExchanger && GadgetNBT.getAeCable(gadget) != null) {
            BlockHitResult lookingAt = VectorHelper.getLookingAt(player, gadget);
            String lookAtCable = AE2CableBusHandler.getCablePartId(level, lookingAt.getBlockPos());
            String posCable = AE2CableBusHandler.getCablePartId(level, pos);
            return posCable != null && posCable.equals(lookAtCable) && !posCable.equals(GadgetNBT.getAeCable(gadget));
        }
        if (!GadgetUtils.isValidBlockState(oldState, level, pos))
            return false;
        boolean fuzzy = GadgetNBT.getSetting(gadget, GadgetNBT.NBTValues.FUZZY.value);
        if (oldState.hasBlockEntity() && !GadgetNBT.getSetting(gadget, "affecttiles"))
            return false;
        if (fuzzy) {
            if (oldState.isAir()) return false;
            if (oldState.equals(GadgetNBT.getGadgetBlockState(gadget))) return false;
            if (oldState.getBlock() instanceof RenderBlock) return false;
        } else {
            BlockHitResult lookingAt = VectorHelper.getLookingAt(player, gadget);
            BlockState compareState = level.getBlockState(lookingAt.getBlockPos());
            if (!oldState.equals(compareState)) return false;
        }
        return true;
    }

    // TODO: implement the correct comparator
    @Override
    public int compareTo(@NotNull BaseMode o) {
        return this.getId().compareTo(o.getId());
    }
}
