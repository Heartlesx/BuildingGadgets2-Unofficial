package com.direwolf20.buildinggadgets2.integration;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.direwolf20.buildinggadgets2.util.datatypes.TagPos;
import com.direwolf20.buildinggadgets2.util.BuildingUtils;
import com.direwolf20.buildinggadgets2.util.DimBlockPos;
import appeng.api.implementations.parts.ICablePart;
import appeng.api.parts.IFacadeContainer;
import appeng.api.parts.IFacadePart;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartItem;
import appeng.api.parts.PartHelper;
import appeng.blockentity.networking.CableBusBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.items.parts.FacadeItem;
import appeng.util.SettingsFrom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * Copies and restores the settings of AE2 cable buses (cable, parts, facades).
 */
public class AE2CableBusHandler {
    private static final String CABLE = "cable";
    private static final String PARTS = "parts";
    private static final String FACADES = "facades";
    private static final String SIDE = "side";
    private static final String ID = "id";
    private static final String SETTINGS = "settings";
    private static final String ITEM = "item";

    private AE2CableBusHandler() {
    }

    public static boolean isCableBus(BlockState state) {
        return state.getBlock() == AEBlocks.CABLE_BUS.block();
    }

    /**
     * The part item id of the center cable, or null if the block is not a cable bus with a cable part.
     */
    public static String getCablePartId(BlockGetter level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof CableBusBlockEntity cableBus)) return null;
        IPart cable = cableBus.getPart(null);
        if (!(cable instanceof ICablePart)) return null;
        return IPartItem.getId(cable.getPartItem()).toString();
    }

    /**
     * Swaps only the center cable part in place, keeping all other parts, facades and settings.
     */
    public static boolean swapCable(ServerLevel level, BlockPos pos, String fromId, String toId, Player player) {
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof CableBusBlockEntity cableBus)) return false;
        IPart oldCable = cableBus.getPart(null);
        if (!(oldCable instanceof ICablePart) || !IPartItem.getId(oldCable.getPartItem()).toString().equals(fromId))
            return false;
        ResourceLocation key = ResourceLocation.tryParse(toId);
        IPartItem<?> newItem = key == null ? null : IPartItem.byId(key);
        if (newItem == null) return false;
        IPart newPart = newItem.createPart();
        if (!(newPart instanceof ICablePart newCable)) return false;
        for (Direction side : Direction.values()) {
            IPart part = cableBus.getPart(side);
            if (part != null && !part.canBePlacedOn(newCable.supportsBuses())) return false;
        }
        return PartHelper.setPart(level, pos, null, player, newItem) != null;
    }

    /**
     * Captures the cable bus at every cable bus position of the given (relative) copy list.
     */
    public static ArrayList<TagPos> captureArea(Level level, BlockPos origin, ArrayList<StatePos> list) {
        ArrayList<TagPos> result = new ArrayList<>();
        for (StatePos statePos : list) {
            if (!isCableBus(statePos.state)) continue;
            BlockEntity be = level.getBlockEntity(origin.offset(statePos.pos));
            if (!(be instanceof CableBusBlockEntity cableBus)) continue;
            result.add(new TagPos(capture(cableBus), statePos.pos));
        }
        return result;
    }

    public static CompoundTag capture(CableBusBlockEntity cableBus) {
        CompoundTag snapshot = new CompoundTag();
        IPart cable = cableBus.getPart(null);
        if (cable != null) {
            snapshot.putString(CABLE, IPartItem.getId(cable.getPartItem()).toString());
        }
        ListTag parts = new ListTag();
        for (Direction side : Direction.values()) {
            IPart part = cableBus.getPart(side);
            if (part == null) continue;
            CompoundTag partTag = new CompoundTag();
            partTag.putString(SIDE, side.getSerializedName());
            partTag.putString(ID, IPartItem.getId(part.getPartItem()).toString());
            CompoundTag settings = new CompoundTag();
            part.exportSettings(SettingsFrom.MEMORY_CARD, settings);
            if (!settings.isEmpty()) {
                partTag.put(SETTINGS, settings);
            }
            parts.add(partTag);
        }
        snapshot.put(PARTS, parts);
        ListTag facades = new ListTag();
        IFacadeContainer facadeContainer = cableBus.getFacadeContainer();
        for (Direction side : Direction.values()) {
            IFacadePart facade = facadeContainer.getFacade(side);
            if (facade == null) continue;
            ItemStack facadeItem = facade.getItemStack();
            if (facadeItem.isEmpty()) continue;
            CompoundTag facadeTag = new CompoundTag();
            facadeTag.putString(SIDE, side.getSerializedName());
            facadeTag.put(ITEM, facadeItem.save(new CompoundTag()));
            facades.add(facadeTag);
        }
        snapshot.put(FACADES, facades);
        return snapshot;
    }

    public static ArrayList<TagPos> forPaste(List<TagPos> source, boolean copySettings) {
        var result = new ArrayList<TagPos>();
        if (source == null) return result;
        for (var entry : source) {
            var snapshot = entry.tag.copy();
            if (!copySettings) clearSettings(snapshot);
            result.add(new TagPos(snapshot, entry.pos));
        }
        return result;
    }

    private static void clearSettings(CompoundTag snapshot) {
        for (Tag part : snapshot.getList(PARTS, Tag.TAG_COMPOUND))
            ((CompoundTag)part).remove(SETTINGS);
    }

    public static boolean sameHardware(CompoundTag expected, CompoundTag actual) {
        var left = expected.copy();
        var right = actual.copy();
        clearSettings(left);
        clearSettings(right);
        // Rotating a blueprint changes side names without reordering the NBT lists.
        for (var key : List.of(PARTS, FACADES)) {
            var a = left.getList(key, Tag.TAG_COMPOUND);
            var b = right.getList(key, Tag.TAG_COMPOUND);
            if (a.size() != b.size() || !a.containsAll(b)) return false;
        }
        return left.getString(CABLE).equals(right.getString(CABLE));
    }

    public static boolean hasMaterials(CompoundTag snapshot) {
        if (snapshot == null) return false;
        int components = snapshot.getList(PARTS, Tag.TAG_COMPOUND).size()
                + snapshot.getList(FACADES, Tag.TAG_COMPOUND).size();
        if (!snapshot.getString(CABLE).isEmpty()) components++;
        return components > 0 && getPlaceItems(snapshot).size() == components;
    }

    public static boolean apply(Level level, BlockPos pos, CompoundTag snapshot, Player player) {
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof CableBusBlockEntity cableBus)) return false;

        String cableId = snapshot.getString(CABLE);
        if (!cableId.isEmpty()) {
            ResourceLocation cableKey = ResourceLocation.tryParse(cableId);
            IPartItem<?> cableItem = cableKey == null ? null : IPartItem.byId(cableKey);
            if (cableItem != null) {
                cableBus.addPart(cableItem, null, null);
            }
        }

        ListTag parts = snapshot.getList(PARTS, Tag.TAG_COMPOUND);
        for (int i = 0; i < parts.size(); i++) {
            CompoundTag partTag = parts.getCompound(i);
            Direction side = Direction.byName(partTag.getString(SIDE));
            if (side == null) continue;
            ResourceLocation partKey = ResourceLocation.tryParse(partTag.getString(ID));
            IPartItem<?> partItem = partKey == null ? null : IPartItem.byId(partKey);
            if (partItem == null) continue;
            IPart part = cableBus.addPart(partItem, side, null);
            if (part != null && partTag.contains(SETTINGS, Tag.TAG_COMPOUND)) {
                part.importSettings(SettingsFrom.MEMORY_CARD, partTag.getCompound(SETTINGS), player);
            }
        }

        IFacadeContainer facadeContainer = cableBus.getFacadeContainer();
        ListTag facades = snapshot.getList(FACADES, Tag.TAG_COMPOUND);
        for (int i = 0; i < facades.size(); i++) {
            CompoundTag facadeTag = facades.getCompound(i);
            Direction side = Direction.byName(facadeTag.getString(SIDE));
            if (side == null) continue;
            ItemStack facadeItem = ItemStack.of(facadeTag.getCompound(ITEM));
            if (facadeItem.isEmpty()) continue;
            IFacadePart facade = FacadeItem.createFacade(facadeItem, side);
            if (facade != null) {
                facadeContainer.addFacade(facade);
            }
        }

        cableBus.markForSave();
        cableBus.markForUpdate();
        return true;
    }

    /**
     * The items a player has to provide to paste this snapshot (cable, parts and facades).
     * Upgrade cards are optional, see {@link #payUpgrades}.
     */
    public static List<ItemStack> getPlaceItems(CompoundTag snapshot) {
        return getItems(snapshot, false);
    }

    /**
     * Pays as many upgrade cards as the player can afford and returns the snapshot to apply:
     * a copy whose part settings only keep the upgrades that were actually paid for.
     */
    public static CompoundTag payUpgrades(CompoundTag snapshot, Player player, DimBlockPos boundInventory, Direction direction) {
        CompoundTag result = snapshot.copy();
        ListTag parts = result.getList(PARTS, Tag.TAG_COMPOUND);
        for (int i = 0; i < parts.size(); i++) {
            CompoundTag upgrades = parts.getCompound(i).getCompound(SETTINGS).getCompound("upgrades");
            if (upgrades.isEmpty()) continue;
            for (String id : new ArrayList<>(upgrades.getAllKeys())) {
                int paid = payUpgrade(player, id, upgrades.getInt(id), boundInventory, direction);
                if (paid > 0) upgrades.putInt(id, paid);
                else upgrades.remove(id);
            }
        }
        return result;
    }

    private static int payUpgrade(Player player, String id, int wanted, DimBlockPos boundInventory, Direction direction) {
        ResourceLocation itemId = ResourceLocation.tryParse(id);
        Item item = itemId == null ? Items.AIR : BuiltInRegistries.ITEM.get(itemId);
        if (item == Items.AIR) return 0;
        for (int count = wanted; count > 0; count--) {
            List<ItemStack> stacks = new ArrayList<>();
            stacks.add(new ItemStack(item, count));
            if (BuildingUtils.removeStacksFromInventory(player, stacks, true, boundInventory, direction)) {
                BuildingUtils.removeStacksFromInventory(player, stacks, false, boundInventory, direction);
                return count;
            }
        }
        return 0;
    }

    /**
     * Everything a snapshot was made of, including the upgrade cards installed in its parts.
     */
    public static List<ItemStack> getSnapshotRefund(CompoundTag snapshot) {
        return getItems(snapshot, true);
    }

    /**
     * Everything a live cable bus is made of, including the upgrade cards installed in its parts.
     */
    public static List<ItemStack> getBlockRefund(BlockEntity be) {
        if (!(be instanceof CableBusBlockEntity cableBus)) return null;
        List<ItemStack> items = new ArrayList<>();
        IPart cable = cableBus.getPart(null);
        if (cable != null) {
            items.add(new ItemStack(cable.getPartItem().asItem()));
        }
        for (Direction side : Direction.values()) {
            IPart part = cableBus.getPart(side);
            if (part == null) continue;
            items.add(new ItemStack(part.getPartItem().asItem()));
            CompoundTag settings = new CompoundTag();
            part.exportSettings(SettingsFrom.MEMORY_CARD, settings);
            addUpgrades(items, settings);
        }
        IFacadeContainer facadeContainer = cableBus.getFacadeContainer();
        for (Direction side : Direction.values()) {
            IFacadePart facade = facadeContainer.getFacade(side);
            if (facade == null) continue;
            ItemStack facadeItem = facade.getItemStack();
            if (!facadeItem.isEmpty()) items.add(facadeItem.copy());
        }
        return items;
    }

    private static List<ItemStack> getItems(CompoundTag snapshot, boolean withUpgrades) {
        List<ItemStack> items = new ArrayList<>();
        String cableId = snapshot.getString(CABLE);
        if (!cableId.isEmpty()) addItem(items, cableId, 1);
        ListTag parts = snapshot.getList(PARTS, Tag.TAG_COMPOUND);
        for (int i = 0; i < parts.size(); i++) {
            CompoundTag partTag = parts.getCompound(i);
            addItem(items, partTag.getString(ID), 1);
            if (withUpgrades && partTag.contains(SETTINGS, Tag.TAG_COMPOUND)) {
                addUpgrades(items, partTag.getCompound(SETTINGS));
            }
        }
        ListTag facades = snapshot.getList(FACADES, Tag.TAG_COMPOUND);
        for (int i = 0; i < facades.size(); i++) {
            ItemStack facadeItem = ItemStack.of(facades.getCompound(i).getCompound(ITEM));
            if (!facadeItem.isEmpty()) items.add(facadeItem.copy());
        }
        return items;
    }

    private static void addUpgrades(List<ItemStack> items, CompoundTag settings) {
        CompoundTag upgrades = settings.getCompound("upgrades");
        for (String id : upgrades.getAllKeys()) {
            addItem(items, id, upgrades.getInt(id));
        }
    }

    private static void addItem(List<ItemStack> items, String id, int count) {
        if (count <= 0) return;
        ResourceLocation itemId = ResourceLocation.tryParse(id);
        if (itemId == null) return;
        Item item = BuiltInRegistries.ITEM.get(itemId);
        if (item == Items.AIR) return;
        items.add(new ItemStack(item, count));
    }
}
