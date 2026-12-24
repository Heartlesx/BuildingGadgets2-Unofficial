package com.direwolf20.buildinggadgets2.util;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.direwolf20.buildinggadgets2.util.datatypes.TagPos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;

public class TileDataUtils {
    private static final String GTCEU_NAMESPACE = "gtceu";

    public static boolean isGTCEu(BlockState state) {
        var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (id.getNamespace().equals(GTCEU_NAMESPACE)) return true;
        if (!id.getNamespace().equals("gtmutils")) return false;
        return switch (id.getPath()) {
            case "expanded_me_pattern_buffer", "expanded_me_pattern_buffer_proxy",
                    "me_tag_stocking_input_bus", "me_tag_stocking_input_hatch",
                    "me_enlarged_stocking_input_bus", "me_enlarged_stocking_input_hatch",
                    "me_enlarged_tag_stocking_input_bus", "me_enlarged_tag_stocking_input_hatch",
                    "sterile_cleaning_maintenance_hatch" -> true;
            default -> false;
        };
    }

    public static ArrayList<TagPos> captureCopySettings(Level level, BlockPos copyStart, ArrayList<StatePos> buildList) {
        ArrayList<TagPos> teData = new ArrayList<>();
        if (buildList == null || buildList.isEmpty()) return teData;
        for (StatePos statePos : buildList) {
            if (statePos.state.isAir()) continue;
            BlockPos pos = copyStart.offset(statePos.pos);
            BlockState blockState = level.getBlockState(pos);
            if (!isGTCEu(blockState)) continue;
            BlockEntity blockEntity = level.getBlockEntity(pos);
            if (blockEntity == null) continue;
            CompoundTag tag = blockEntity.saveWithFullMetadata();
            tag.remove("id");
            tag.remove("x");
            tag.remove("y");
            tag.remove("z");
            cleanGTCEuSettingsForCopy(tag);
            if (!tag.isEmpty())
                teData.add(new TagPos(tag, statePos.pos));
        }
        return teData;
    }

    public static void cleanGTCEuSettingsForCopy(CompoundTag tag) {
        // ME output queues and pattern buffer contents are real resources.
        tag.remove("internalBuffer");
        tag.remove("patternInventory");
        tag.remove("shareInventory");
        tag.remove("shareTank");
        tag.remove("internalInventory");
        tag.remove("proxies"); // The proxy retains bufferPos and registers itself on load.

        // Physical attachments, ownership, grid connection and runtime state - not copied
        tag.remove("renderState");
        tag.remove("cover");
        tag.remove("ownerUUID");
        tag.remove("nodeHolder");
        tag.remove("energyContainer");
        tag.remove("recipeLogic");
        tag.remove("chance_cache");
        tag.remove("chargerInventory");
        tag.remove("importItems");
        tag.remove("exportItems");
        tag.remove("importFluids");
        tag.remove("exportFluids");
        tag.remove("importComputation");
        tag.remove("exportComputation");
        tag.remove("needsVenting");
        tag.remove("isFormed");

        // Real item storage: normal buses hold storage; ME buses hold config (markings) + stock (cached items)
        CompoundTag inventory = tag.getCompound("inventory");
        if (!inventory.isEmpty()) {
            if (inventory.contains("inventory", Tag.TAG_LIST)) {
                stripStock(inventory.getList("inventory", Tag.TAG_COMPOUND));
                CompoundTag cleaned = new CompoundTag();
                cleaned.put("inventory", inventory.get("inventory"));
                tag.put("inventory", cleaned);
            } else {
                tag.remove("inventory");
            }
        }

        // Real fluid storage: normal hatches hold storages (+ lockedFluid config); ME hatches hold config + stock
        CompoundTag tank = tag.getCompound("tank");
        if (!tank.isEmpty()) {
            CompoundTag cleaned = new CompoundTag();
            if (tank.contains("inventory", Tag.TAG_LIST)) {
                stripStock(tank.getList("inventory", Tag.TAG_COMPOUND));
                cleaned.put("inventory", tank.get("inventory"));
            }
            if (tank.contains("lockedFluid"))
                cleaned.put("lockedFluid", tank.getCompound("lockedFluid"));
            if (cleaned.isEmpty())
                tag.remove("tank");
            else
                tag.put("tank", cleaned);
        }
    }

    private static void stripStock(ListTag slots) {
        for (int i = 0; i < slots.size(); i++) {
            CompoundTag slot = slots.getCompound(i);
            CompoundTag data = slot.contains("p", Tag.TAG_COMPOUND) ? slot.getCompound("p") : slot;
            data.remove("stock");
            if (data != slot)
                slot.put("p", data);
        }
    }

    public static void refreshAfterRestore(Level level, BlockPos pos, BlockState state, BlockEntity blockEntity) {
        if (level == null || blockEntity == null || !isGTCEu(state)) return;
        blockEntity.clearRemoved();
        blockEntity.onLoad();
        blockEntity.invalidateCaps();
        blockEntity.setChanged();
        level.sendBlockUpdated(pos, state, state, 3);
    }
}
