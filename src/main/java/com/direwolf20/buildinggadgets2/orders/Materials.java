package com.direwolf20.buildinggadgets2.orders;

import appeng.api.config.Actionable;
import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.*;
import com.google.common.math.LongMath;
import com.direwolf20.buildinggadgets2.integration.CuriosIntegration;
import com.direwolf20.buildinggadgets2.util.*;
import net.minecraft.core.Direction;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.items.IItemHandler;
import top.theillusivec4.curios.api.CuriosApi;

import java.util.*;

final class Materials {
    final DimBlockPos bound;
    final IGrid grid;
    final Map<AEKey, Long> local = new HashMap<>();
    final Map<AEKey, Long> network = new HashMap<>();
    interface Source { ItemStack take(int count); }
    final Map<AEKey, List<Source>> sources = new HashMap<>();
    private final Set<IItemHandler> visited = Collections.newSetFromMap(new IdentityHashMap<>());

    static IWirelessAccessPoint access(ServerPlayer player, DimBlockPos bound) {
        if (bound == null) return null;
        var level = bound.getLevel(player.server);
        if (level == null || !level.hasChunkAt(bound.blockPos)) return null;
        return level.getBlockEntity(bound.blockPos) instanceof IWirelessAccessPoint ap ? ap : null;
    }

    Materials(ServerPlayer player, ItemStack tool, Collection<AEKey> keys) {
        bound = GadgetNBT.getBoundPos(tool);
        var ap = access(player, bound);
        grid = ap != null && ap.isActive() ? ap.getGrid() : null;
        Direction side = Direction.from3DDataValue(GadgetNBT.getToolValue(tool, "binddirection"));
        if (bound != null && bound.getLevel(player.server) != null && bound.getLevel(player.server).hasChunkAt(bound.blockPos))
            scan(BuildingUtils.getHandlerFromBound(player, bound, side));
        if (CuriosIntegration.isLoaded()) {
            CuriosApi.getCuriosHelper().getCuriosHandler(player).ifPresent(handler ->
                    handler.getCurios().values().forEach(slots -> {
                        for (int i = 0; i < slots.getSlots(); i++) {
                            ItemStack worn = slots.getStacks().getStackInSlot(i);
                            scan(worn.getCapability(ForgeCapabilities.ITEM_HANDLER).orElse(null));
                            scanFluid(worn);
                        }
                    }));
        }
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.isEmpty()) continue;
            scanFluid(stack);
            var nested = stack.getCapability(ForgeCapabilities.ITEM_HANDLER).orElse(null);
            if (nested != null) scan(nested);
            else {
                int slot = i;
                add(stack, amount -> inventory.removeItem(slot, amount));
            }
        }
        for (AEKey key : keys) {
            if (grid != null) {
                long count = grid.getStorageService().getInventory().extract(key, Long.MAX_VALUE,
                        Actionable.SIMULATE, IActionSource.ofPlayer(player));
                // Infinite cells satisfy the entire simulated request, even for fluids.
                if (key instanceof AEFluidKey && count != Long.MAX_VALUE) count = count / 1000 * 1000;
                network.put(key, count);
            }
        }
    }

    private void add(ItemStack stack, Source source) {
        var key = AEItemKey.of(stack);
        local.merge(key, (long)stack.getCount(), Long::sum);
        sources.computeIfAbsent(key, k -> new ArrayList<>()).add(source);
    }

    private void scanFluid(ItemStack stack) {
        stack.getCapability(ForgeCapabilities.FLUID_HANDLER_ITEM).ifPresent(handler -> {
            Set<AEKey> counted = new HashSet<>();
            for (int tank = 0; tank < handler.getTanks(); tank++) {
                FluidStack stored = handler.getFluidInTank(tank);
                if (stored.isEmpty()) continue;
                AEFluidKey key = AEFluidKey.of(stored);
                if (!counted.add(key)) continue;
                FluidStack fluid = handler.drain(key.toStack(Integer.MAX_VALUE), IFluidHandler.FluidAction.SIMULATE);
                long buckets = fluid.getAmount() / 1000;
                if (buckets > 0) local.merge(key, buckets * 1000L, Long::sum);
            }
        });
    }

    private void scan(IItemHandler handler) {
        if (handler == null || !visited.add(handler)) return;
        for (int i = 0; i < handler.getSlots(); i++) {
            ItemStack stack = handler.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            scanFluid(stack);
            var nested = stack.getCapability(ForgeCapabilities.ITEM_HANDLER).orElse(null);
            if (nested != null) scan(nested);
            else {
                ItemStack available = handler.extractItem(i, stack.getCount(), true);
                int slot = i;
                if (!available.isEmpty()) add(available, amount -> handler.extractItem(slot, amount, false));
            }
        }
    }

    long available(AEKey key) {
        return LongMath.saturatedAdd(local.getOrDefault(key, 0L), network.getOrDefault(key, 0L));
    }

    boolean enough(Map<AEKey, Long> needs) {
        return needs.entrySet().stream().allMatch(e -> available(e.getKey()) >= e.getValue());
    }

    static ListTag write(Map<AEKey, Long> map) {
        ListTag list = new ListTag();
        map.forEach((key, count) -> list.add(GenericStack.writeTag(new GenericStack(key, count))));
        return list;
    }

    static void read(ListTag list, Map<AEKey, Long> map) {
        for (Tag tag : list) {
            GenericStack stack = GenericStack.readTag((CompoundTag)tag);
            if (stack != null) map.put(stack.what(), stack.amount());
        }
    }
}
