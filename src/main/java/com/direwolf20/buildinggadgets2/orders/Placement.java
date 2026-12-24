package com.direwolf20.buildinggadgets2.orders;

import appeng.api.stacks.AEKey;
import com.direwolf20.buildinggadgets2.util.DimBlockPos;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.phys.AABB;

import java.util.*;

final class Placement {
    final Blueprint blueprint;
    final DimBlockPos origin;
    final boolean replace;
    final BlockPos offset;
    final Set<BlockPos> protect = new HashSet<>();
    final Map<AEKey, Long> needs = new LinkedHashMap<>();
    final Map<BlockPos, Map<AEKey, Long>> costs = new HashMap<>();
    final ArrayList<StatePos> build = new ArrayList<>();
    UUID order;
    UUID building;
    UUID id = UUID.randomUUID();
    int checkAt = Integer.MAX_VALUE;
    boolean incomplete;
    int shared;

    int color(boolean available, MaterialOrder job) {
        if (building != null) return 0xb154ff;
        if (incomplete || blueprint.missingCable) return 0xff4040;
        if (order == null) return 0x469aff;
        if (available) return 0x44ee65;
        if (job == null || job.status == MaterialOrder.Status.DONE
                || needs.keySet().stream().anyMatch(job.errors::containsKey)) return 0xff4040;
        return 0xffcc22;
    }

    // A missing chunk or a temporary animation block cannot establish completion.
    enum Result { WAIT, COMPLETE, MISSING }

    Result verify(ServerLevel level) {
        if (level == null) return Result.WAIT;
        boolean missing = false;
        for (var b : blueprint.blocks) {
            if (protect.contains(b.pos) || (!replace && b.state.isAir())) continue;
            var pos = origin.blockPos.offset(b.pos);
            if (!level.hasChunkAt(pos)) return Result.WAIT;
            var actual = level.getBlockState(pos);
            if (actual.getBlock() instanceof com.direwolf20.buildinggadgets2.common.blocks.RenderBlock)
                return Result.WAIT;
            // GT controllers and hatches can change their working state after assembly.
            if (actual.is(b.state.getBlock()) && com.direwolf20.buildinggadgets2.util.TileDataUtils.isGTCEu(b.state)) continue;
            if (!blueprint.cells.get(b.pos).matches(level, pos, true)) missing = true;
        }
        return missing ? Result.MISSING : Result.COMPLETE;
    }

    Placement(Blueprint blueprint, DimBlockPos origin, boolean replace, BlockPos offset) {
        this.blueprint = blueprint;
        this.origin = origin;
        this.replace = replace;
        this.offset = offset;
    }

    AABB bounds() {
        return new AABB(origin.blockPos.offset(blueprint.min), origin.blockPos.offset(blueprint.max).offset(1, 1, 1));
    }

    boolean same(Placement other) {
        return origin.equals(other.origin) && blueprint.id.equals(other.blueprint.id)
                && replace == other.replace && offset.equals(other.offset);
    }

    void measure(ServerPlayer player, Set<DimBlockPos> occupied, Map<AEKey, Long> totals, boolean prepareBuild) {
        ServerLevel level = player.server.getLevel(origin.levelKey);
        if (building != null) return;
        if (level == null) {
            needs.forEach((key, count) -> totals.merge(key, count, Long::sum));
            return;
        }
        shared = 0;
        needs.clear();
        costs.clear();
        build.clear();
        for (StatePos b : blueprint.blocks) {
            if (protect.contains(b.pos) || (!replace && b.state.isAir())) continue;
            var cell = blueprint.cells.get(b.pos);
            BlockPos pos = origin.blockPos.offset(b.pos);
            if (level.hasChunkAt(pos) && cell.matches(level, pos)) {
                if (!b.state.isAir()) shared++;
                continue;
            }
            if (prepareBuild) build.add(b);
            if (occupied.add(new DimBlockPos(level, pos))) {
                if (prepareBuild) {
                    Map<AEKey, Long> cost = new LinkedHashMap<>();
                    cell.count(player, level, pos, cost, 1);
                    costs.put(b.pos, cost);
                    cost.forEach((key, count) -> needs.merge(key, count, Long::sum));
                } else cell.count(player, level, pos, needs, 1);
            } else if (!b.state.isAir()) shared++;
        }
        needs.forEach((key, count) -> totals.merge(key, count, Long::sum));
    }

    Placement(CompoundTag tag, Map<UUID, Blueprint> blueprints) {
        this(blueprints.get(tag.getUUID("copy")), new DimBlockPos(tag.getCompound("origin")),
                tag.getBoolean("replace"), BlockPos.of(tag.getLong("offset")));
        if (tag.hasUUID("id")) id = tag.getUUID("id");
        checkAt = 0;
        if (tag.hasUUID("order")) order = tag.getUUID("order");
        for (long pos : tag.getLongArray("protected")) protect.add(BlockPos.of(pos));
        Materials.read(tag.getList("needs", 10), needs);
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", id);
        tag.putUUID("copy", blueprint.id);
        tag.put("origin", origin.toNBT());
        tag.putLong("offset", offset.asLong());
        tag.putBoolean("replace", replace);
        if (order != null) tag.putUUID("order", order);
        tag.putLongArray("protected", protect.stream().mapToLong(BlockPos::asLong).toArray());
        tag.put("needs", Materials.write(needs));
        return tag;
    }
}
