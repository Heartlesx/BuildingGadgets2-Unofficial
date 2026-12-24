package com.direwolf20.buildinggadgets2.orders;

import appeng.api.stacks.*;
import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.integration.AE2CableBusHandler;
import com.direwolf20.buildinggadgets2.util.*;
import com.direwolf20.buildinggadgets2.util.datatypes.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fluids.FluidStack;

import java.util.*;

final class Blueprint {
    final UUID id;
    final ArrayList<StatePos> blocks = new ArrayList<>();
    final ArrayList<TagPos> ae = new ArrayList<>(), machines = new ArrayList<>();
    final Map<BlockPos, Cell> cells = new LinkedHashMap<>();
    BlockPos min, max;
    boolean missingCable;
    private boolean copySettings;
    String name = "结构";

    private void findController() {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("gtceu")) return;
        try {
            var machine = Class.forName("com.gregtechceu.gtceu.api.block.MetaMachineBlock");
            var controller = Class.forName("com.gregtechceu.gtceu.api.machine.MultiblockMachineDefinition");
            var definition = machine.getField("definition");
            for (var cell : blocks) {
                var block = cell.state.getBlock();
                if (machine.isInstance(block) && controller.isInstance(definition.get(block))) {
                    name = block.getName().getString();
                    return;
                }
            }
        } catch (ReflectiveOperationException ignored) {
            // Other GT versions can still display coordinates and the plan number.
        }
    }

    record Cell(BlockState state, CompoundTag cable, CompoundTag machine, boolean ignoreSettings) {
        boolean matches(ServerLevel level, BlockPos pos) {
            return matches(level, pos, false);
        }

        boolean matches(ServerLevel level, BlockPos pos, boolean verifying) {
            if (!GadgetUtils.cleanBlockState(level.getBlockState(pos)).equals(state)) return false;
            if (machine == null && cable == null) return !AE2CableBusHandler.isCableBus(state);
            var single = new ArrayList<>(List.of(new StatePos(state, BlockPos.ZERO)));
            var tags = cable != null ? AE2CableBusHandler.captureArea(level, pos, single)
                    : TileDataUtils.captureCopySettings(level, pos, single);
            if (tags.isEmpty()) return false;
            var actual = tags.get(0).tag;
            if (cable != null && (ignoreSettings || verifying)) return AE2CableBusHandler.sameHardware(cable, actual);
            return actual.equals(cable != null ? cable : machine);
        }

        void count(ServerPlayer player, ServerLevel level, BlockPos pos, Map<AEKey, Long> result, long copies) {
            if (state.isAir()) return;
            if (cable == null && AE2CableBusHandler.isCableBus(state)) return;
            var fluid = state.getFluidState();
            if (cable == null && !fluid.isEmpty()) {
                if (fluid.isSource()) result.merge(AEFluidKey.of(new FluidStack(fluid.getType(), 1000)), 1000L * copies, Long::sum);
                return;
            }
            for (ItemStack stack : BuildingUtils.getNeededItems(level, pos, state, player, cable)) {
                if (!stack.isEmpty()) result.merge(AEItemKey.of(stack), copies * stack.getCount(), Long::sum);
            }
        }
    }

    static UUID key(ItemStack tool) {
        return key(GadgetNBT.getCopyUUID(tool), GadgetNBT.getAeCopy(tool));
    }

    private static UUID key(UUID copy, boolean settings) {
        return settings ? copy : new UUID(copy.getMostSignificantBits() ^ 1, copy.getLeastSignificantBits());
    }

    Blueprint(ServerPlayer player, ItemStack tool) {
        UUID toolId = GadgetNBT.getUUID(tool);
        id = key(tool);
        var data = BG2Data.get(player.server.overworld());
        var list = data.getCopyPasteList(toolId, false);
        if (list != null) list.forEach(b -> blocks.add(new StatePos(b.state, b.pos)));
        copySettings = GadgetNBT.getAeCopy(tool);
        ae.addAll(AE2CableBusHandler.forPaste(data.peekAEMap(toolId), copySettings));
        copyTags(data.peekTEMap(toolId), machines);
        index();
    }

    boolean repair(ServerPlayer player, ItemStack tool) {
        if (!missingCable || !GadgetNBT.hasCopyUUID(tool)) return false;
        UUID copy = GadgetNBT.getCopyUUID(tool);
        if (!id.equals(key(copy, false)) && !id.equals(copy)) return false;
        var original = BG2Data.get(player.server.overworld()).peekAEMap(GadgetNBT.getUUID(tool));
        if (original == null || original.isEmpty()) return false;
        copySettings = id.equals(copy);
        var restored = AE2CableBusHandler.forPaste(original, copySettings);
        var positions = new HashSet<BlockPos>();
        for (var entry : restored) {
            if (!AE2CableBusHandler.hasMaterials(entry.tag)) return false;
            positions.add(entry.pos);
        }
        for (var b : blocks)
            if (AE2CableBusHandler.isCableBus(b.state) && !positions.contains(b.pos)) return false;
        ae.clear();
        ae.addAll(restored);
        index();
        return !missingCable;
    }

    boolean ready(ServerPlayer player) {
        if (missingCable) MaterialOrder.tell(player, "缺少 ME 线缆或总线的部件数据，请重新复制原结构");
        return !missingCable;
    }

    private static void copyTags(List<TagPos> source, List<TagPos> target) {
        if (source != null) source.forEach(t -> target.add(new TagPos(t.tag.copy(), t.pos)));
    }

    private void index() {
        findController();
        missingCable = false;
        Map<BlockPos, CompoundTag> cables = new HashMap<>(), settings = new HashMap<>();
        ae.forEach(t -> cables.put(t.pos, t.tag));
        machines.forEach(t -> settings.put(t.pos, t.tag));
        for (StatePos b : blocks) {
            var cable = cables.get(b.pos);
            if (AE2CableBusHandler.isCableBus(b.state) && !AE2CableBusHandler.hasMaterials(cable)) missingCable = true;
            cells.put(b.pos, new Cell(b.state, cable, settings.get(b.pos), cable != null && !copySettings));
            if (min == null) min = max = b.pos;
            min = new BlockPos(Math.min(min.getX(), b.pos.getX()), Math.min(min.getY(), b.pos.getY()), Math.min(min.getZ(), b.pos.getZ()));
            max = new BlockPos(Math.max(max.getX(), b.pos.getX()), Math.max(max.getY(), b.pos.getY()), Math.max(max.getZ(), b.pos.getZ()));
        }
    }

    Blueprint(CompoundTag tag) {
        id = tag.getUUID("id");
        copySettings = !tag.contains("copySettings") || tag.getBoolean("copySettings");
        var palette = StatePos.getBlockStateMapFromNBT(tag.getList("states", 10));
        tag.getList("blocks", 10).forEach(t -> blocks.add(new StatePos((CompoundTag)t, palette)));
        tag.getList("ae", 10).forEach(t -> ae.add(new TagPos((CompoundTag)t)));
        tag.getList("machines", 10).forEach(t -> machines.add(new TagPos((CompoundTag)t)));
        index();
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putUUID("id", id);
        tag.putBoolean("copySettings", copySettings);
        var palette = StatePos.getBlockStateMap(blocks);
        tag.put("states", StatePos.getBlockStateNBT(palette));
        ListTag positions = new ListTag(), cables = new ListTag(), settings = new ListTag();
        blocks.forEach(b -> positions.add(b.getTag(palette)));
        ae.forEach(t -> cables.add(t.getTag()));
        machines.forEach(t -> settings.add(t.getTag()));
        tag.put("blocks", positions);
        tag.put("ae", cables);
        tag.put("machines", settings);
        return tag;
    }
}
