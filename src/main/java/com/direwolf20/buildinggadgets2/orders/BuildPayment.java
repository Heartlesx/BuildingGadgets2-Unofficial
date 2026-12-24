package com.direwolf20.buildinggadgets2.orders;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.*;
import com.direwolf20.buildinggadgets2.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** Unspent materials belong to the initiating player, including across disconnects. */
final class BuildPayment {
    final UUID owner;
    private final DimBlockPos bound;
    private final Map<AEKey, Long> held = new LinkedHashMap<>();
    private final Map<BlockPos, Map<AEKey, Long>> costs;

    BuildPayment(ServerPlayer player, Materials stock, Placement box) {
        owner = player.getUUID();
        bound = stock.bound;
        costs = new HashMap<>(box.costs);
    }

    BuildPayment(CompoundTag tag) {
        owner = tag.getUUID("owner");
        bound = tag.contains("bound") ? new DimBlockPos(tag.getCompound("bound")) : null;
        Materials.read(tag.getList("held", 10), held);
        costs = new HashMap<>();
    }

    CompoundTag save(UUID build) {
        var tag = new CompoundTag();
        tag.putUUID("build", build);
        tag.putUUID("owner", owner);
        if (bound != null) tag.put("bound", bound.toNBT());
        tag.put("held", Materials.write(held));
        return tag;
    }

    boolean collect(ServerPlayer player, Materials stock, Map<AEKey, Long> needs) {
        for (var entry : needs.entrySet()) {
            AEKey key = entry.getKey();
            long count = entry.getValue();
            long paid = 0;
            if (stock.grid != null) {
                long requested = Math.min(count, stock.network.getOrDefault(key, 0L));
                if (requested > 0) paid = stock.grid.getStorageService().getInventory().extract(key, requested,
                        Actionable.MODULATE, IActionSource.ofPlayer(player));
            }
            held.put(key, paid);
            if (key instanceof AEItemKey item && paid < count) {
                for (var slot : stock.sources.getOrDefault(item, List.of())) {
                    long missing = count - held.get(key);
                    if (missing == 0) break;
                    ItemStack extracted = slot.take((int)Math.min(Integer.MAX_VALUE, missing));
                    if (extracted.isEmpty()) continue;
                    AEItemKey actual = AEItemKey.of(extracted);
                    held.merge(actual, (long)extracted.getCount(), Long::sum);
                    if (!item.equals(actual)) return false;
                }
            } else if (key instanceof AEFluidKey fluid) {
                while (held.get(key) < count) {
                    var bucket = fluid.toStack(1000);
                    if (count - held.get(key) < 1000 || !BuildingUtils.removeFluidStacksFromInventory(player, bucket, false, null, null))
                        return false;
                    held.merge(key, 1000L, Long::sum);
                }
            }
            if (held.get(key) != count) return false;
        }
        return true;
    }

    void spend(BlockPos relative) {
        var spent = costs.remove(relative);
        if (spent != null) spent.forEach((key, n) -> held.merge(key, -n, Long::sum));
    }

    boolean refund(ServerPlayer player) {
        var access = Materials.access(player, bound);
        for (var entry : held.entrySet()) {
            AEKey key = entry.getKey();
            long count = entry.getValue();
            if (count <= 0) continue;
            if (access != null && access.isActive() && access.getGrid() != null) {
                count -= access.getGrid().getStorageService().getInventory().insert(key, count,
                        Actionable.MODULATE, IActionSource.ofPlayer(player));
                entry.setValue(count);
            }
            if (key instanceof AEItemKey item) {
                while (count > 0) {
                    int amount = (int)Math.min(item.toStack().getMaxStackSize(), count);
                    player.getInventory().placeItemBackInInventory(item.toStack(amount));
                    count -= amount;
                    entry.setValue(count);
                }
            } else if (key instanceof AEFluidKey fluid && count >= 1000) {
                while (count >= 1000) {
                    var bucket = fluid.toStack(1000);
                    BuildingUtils.giveFluidToPlayer(player, bucket, null, null);
                    if (!bucket.isEmpty()) break;
                    count -= 1000;
                    entry.setValue(count);
                }
            }
        }
        return held.values().stream().noneMatch(n -> n > 0);
    }
}
