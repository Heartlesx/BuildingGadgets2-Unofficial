package com.direwolf20.buildinggadgets2.orders;

import appeng.api.stacks.AEKey;
import com.direwolf20.buildinggadgets2.common.events.ServerTickHandler;
import com.direwolf20.buildinggadgets2.common.events.ServerBuildList.BuildType;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.direwolf20.buildinggadgets2.common.items.*;
import com.direwolf20.buildinggadgets2.util.*;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.*;

import static com.direwolf20.buildinggadgets2.orders.MaterialOrder.Status.*;
import static com.direwolf20.buildinggadgets2.orders.MaterialOrder.tell;

public final class Planner {
    public static final String AUTO = "bg2_supply", PLAN = "bg2_plan";

    public static boolean targetsBox(net.minecraft.world.entity.player.Player player, ItemStack tool) {
        if (!(player instanceof ServerPlayer serverPlayer) || GadgetNBT.getSetting(tool, PLAN)
                || !GadgetNBT.getMode(tool).getId().getPath().equals("paste")) return false;
        var list = OrderData.get(serverPlayer.server).plans.getOrDefault(GadgetNBT.getUUID(tool), List.of());
        return target(serverPlayer, tool, list) != null;
    }

    private static Placement target(ServerPlayer player, ItemStack tool, List<Placement> list) {
        if (list.isEmpty()) return null;
        Vec3 eye = player.getEyePosition();
        Vec3 end = VectorHelper.getLookingAt(player, tool).getLocation();
        double distance = eye.distanceToSqr(end) + 0.001;
        Placement target = null;
        for (Placement p : list) {
            if (p.origin.levelKey != player.level().dimension()) continue;
            var box = p.bounds();
            Vec3 hit = box.contains(eye) ? eye : box.clip(eye, end).orElse(null);
            if (hit != null && hit.distanceToSqr(eye) < distance) {
                distance = hit.distanceToSqr(eye);
                target = p;
            }
        }
        return target;
    }

    public static boolean paste(ItemActionContext context) {
        ItemStack tool = context.stack();
        if (!(context.player() instanceof ServerPlayer player) || !GadgetNBT.getMode(tool).getId().getPath().equals("paste")) return false;
        boolean planning = GadgetNBT.getSetting(tool, PLAN);
        UUID id = GadgetNBT.getUUID(tool);
        OrderData data = OrderData.get(player.server);
        List<Placement> list = data.plans.getOrDefault(id, List.of());
        Placement box = planning ? null : target(player, tool, list);
        if (box != null && box.building != null) {
            tell(player, "该规划正在施工或核对方块");
            return true;
        }
        if (box == null && !planning && !GadgetNBT.getSetting(tool, AUTO)) return false;
        if (ServerTickHandler.gadgetWorking(id)) {
            tell(player, "请等待当前建造完成");
            return true;
        }
        list = data.plans.computeIfAbsent(id, k -> new ArrayList<>());
        if (box == null) {
            Blueprint blueprint = data.current(player, tool);
            if (blueprint.blocks.isEmpty()) {
                tell(player, "请先复制结构");
                return true;
            }
            BlockPos offset = GadgetNBT.getRelativePaste(tool);
            var origin = new DimBlockPos(player.level(), BaseGadget.getHitPos(context).above().offset(offset));
            box = new Placement(blueprint, origin, GadgetNBT.getPasteReplace(tool), offset);
            for (Placement existing : list) {
                if (!existing.same(box)) continue;
                if (planning || existing.building != null) {
                    tell(player, "此位置已记录");
                    return true;
                }
                box = existing;
                break;
            }
        }
        if (!box.blueprint.ready(player)) return true;
        Set<BlockPos> conflicts = new HashSet<>(), shared = new HashSet<>();
        inspect(player, box, list, conflicts, shared);
        if (!conflicts.isEmpty()) {
            Placement previous = data.confirm.get(id);
            if (previous == null || !previous.same(box) || !previous.protect.equals(conflicts)
                    || !OrderPackets.released.remove(player.getUUID())) {
                Placement pending = new Placement(box.blueprint, box.origin, box.replace, box.offset);
                pending.protect.addAll(conflicts);
                data.confirm.put(id, pending);
                OrderPackets.released.remove(player.getUUID());
                tell(player, conflicts.size() + " 个位置冲突，松开再右键保留原方块");
                OrderPackets.confirm(player, id);
                return true;
            }
            box.protect.addAll(conflicts);
        }
        data.confirm.remove(id);
        if (planning) {
            list.add(box);
            measure(player, list);
            tell(player, "已累计 " + list.stream().filter(p -> p.order == null).count() + " 组，共用 " + shared.size() + " 格");
        } else {
            build(player, tool, data, list, box);
        }
        data.setDirty();
        sync(player, tool, data);
        return true;
    }

    static void inspect(ServerPlayer player, Placement box, List<Placement> list, Set<BlockPos> conflicts, Set<BlockPos> shared) {
        var level = player.serverLevel();
        var bounds = box.bounds();
        var neighbors = list.stream().filter(p -> p != box && p.origin.levelKey == level.dimension()
                && p.bounds().intersects(bounds)).toList();
        for (var entry : box.blueprint.cells.entrySet()) {
            var cell = entry.getValue();
            BlockPos rel = entry.getKey();
            if (box.protect.contains(rel) || (cell.state().isAir() && !box.replace)) continue;
            BlockPos pos = box.origin.blockPos.offset(rel);
            for (Placement other : neighbors) {
                BlockPos local = pos.subtract(other.origin.blockPos);
                var previous = other.blueprint.cells.get(local);
                if (previous == null || other.protect.contains(local) || previous.state().isAir()) continue;
                if (previous.equals(cell)) shared.add(rel);
                else conflicts.add(rel);
            }
            if (!level.hasChunkAt(pos)) continue;
            var old = level.getBlockState(pos);
            if (old.getBlock() instanceof com.direwolf20.buildinggadgets2.common.blocks.RenderBlock) continue;
            if (old.isAir() || old.canBeReplaced()) continue;
            if (cell.matches(level, pos)) shared.add(rel);
            else if (!box.replace || old.is(cell.state().getBlock())
                    || TileDataUtils.isGTCEu(old) && TileDataUtils.isGTCEu(cell.state())) conflicts.add(rel);
        }
    }

    static Map<AEKey, Long> measure(ServerPlayer player, List<Placement> list) {
        Map<AEKey, Long> needs = new LinkedHashMap<>();
        Set<DimBlockPos> occupied = new HashSet<>();
        for (var p : list) {
            if (p.building == null) continue;
            for (var block : p.build) {
                if (!block.state.isAir())
                    occupied.add(new DimBlockPos(p.origin.levelKey, p.origin.blockPos.offset(block.pos)));
            }
        }
        for (Placement p : list) {
            if (p.building == null) p.measure(player, occupied, needs, false);
        }
        return needs;
    }

    private static void build(ServerPlayer player, ItemStack tool, OrderData data, List<Placement> list, Placement box) {
        Map<AEKey, Long> needs = new LinkedHashMap<>();
        box.measure(player, new HashSet<>(), needs, true);
        if (box.build.isEmpty()) {
            list.remove(box);
            data.prune(GadgetNBT.getUUID(tool));
            tell(player, "该位置已满足规划");
            return;
        }
        var level = player.serverLevel();
        for (var b : box.build) {
            var pos = box.origin.blockPos.offset(b.pos);
            if (level.hasChunkAt(pos) && level.getBlockState(pos).getBlock() instanceof com.direwolf20.buildinggadgets2.common.blocks.RenderBlock) {
                tell(player, "共用位置仍在施工，请稍后重试");
                return;
            }
            if (!level.hasChunkAt(pos) || level.isOutsideBuildHeight(pos)
                    || !(box.replace ? EventHelpers.mayExchange(level, player, pos) && GadgetUtils.isValidBlockState(level.getBlockState(pos), level, pos)
                    : EventHelpers.mayPlace(level, player, pos) && level.getBlockState(pos).canBeReplaced())) {
                tell(player, "位置无法建造 " + pos.toShortString());
                return;
            }
        }
        long cost = (long)BuildingUtils.getEnergyCost(tool) * box.build.size();
        boolean low = !player.isCreative() && cost > BuildingUtils.getEnergyStored(tool);
        Materials stock = new Materials(player, tool, needs.keySet());
        if (!player.isCreative() && !stock.enough(needs)) {
            MaterialOrder job = data.orders.get(box.order);
            if (job != null && (job.status == QUEUED || job.status == RUNNING)) {
                tell(player, "此位置正在备料");
                return;
            }
            if (!GadgetNBT.getSetting(tool, AUTO)) {
                tell(player, "材料不足，请重新下单");
                box.order = null;
                data.prune(GadgetNBT.getUUID(tool));
                return;
            }
            if (!list.contains(box)) list.add(box);
            box.build.clear();
            box.costs.clear();
            var covered = new HashSet<DimBlockPos>();
            for (var other : list) {
                if (other == box || other.order == null || other.origin.levelKey != box.origin.levelKey
                        || !other.bounds().intersects(box.bounds())) continue;
                for (var cell : other.blueprint.blocks) {
                    if (!cell.state.isAir() && !other.protect.contains(cell.pos))
                        covered.add(new DimBlockPos(level, other.origin.blockPos.offset(cell.pos)));
                }
            }
            needs.clear();
            box.measure(player, covered, needs, false);
            data.submit(player, tool, List.of(box), needs, 1);
            if (low) tell(player, "缺料且电量不足，需要 " + cost + " FE");
            return;
        }
        if (low) {
            tell(player, "电量不足，需要 " + cost + " FE，当前 " + BuildingUtils.getEnergyStored(tool) + " FE");
            return;
        }
        var copy = box.blueprint;
        for (var cell : box.build) {
            if (!player.isCreative() && !cell.state.isAir() && box.costs.get(cell.pos).isEmpty()) {
                tell(player, "无法确定建造材料 " + cell.state.getBlock().getName().getString());
                return;
            }
        }
        var world = new FakeRenderingWorld(level, box.build, box.origin.blockPos);
        UUID build = UUID.randomUUID();
        if (!player.isCreative()) {
            BuildPayment payment = new BuildPayment(player, stock, box);
            data.payments.put(build, payment);
            data.setDirty();
            if (!payment.collect(player, stock, needs)) {
                tell(player, "取料不足，已暂停建造并安排退料");
                return;
            }
        }
        var type = box.replace ? BuildType.EXCHANGE : BuildType.BUILD;
        for (var block : box.build) {
            if (!player.isCreative()) BuildingUtils.useEnergy(tool);
            var state = new StatePos(world.getBlockStateWithoutReal(block.pos), block.pos);
            ServerTickHandler.addToMap(build, state, level, GadgetNBT.getRenderTypeByte(tool), player,
                    false, false, tool, type, true, box.origin.blockPos);
        }
        ServerTickHandler.buildMap.get(build).prepaid = !player.isCreative();
        ServerTickHandler.addAEData(build, copy.ae);
        ServerTickHandler.addCopyTEData(build, copy.machines);
        GadgetUtils.addToUndoList(level, tool, new ArrayList<>(), build);
        box.building = build;
        box.checkAt = Integer.MAX_VALUE;
        box.incomplete = false;
        if (list.size() > 1) measure(player, list);
    }

    public static void built(MinecraftServer server, UUID tool, UUID build) {
        var data = OrderData.get(server);
        for (var p : data.plans.getOrDefault(tool, List.of())) {
            if (build.equals(p.building)) {
                p.checkAt = server.getTickCount() + 5;
                break;
            }
        }
    }

    static void verify(ServerPlayer player, UUID tool, OrderData data, boolean manual) {
        var list = data.plans.get(tool);
        if (list == null) return;
        int now = player.server.getTickCount();
        boolean changed = false;
        int cleared = 0;
        for (var it = list.iterator(); it.hasNext();) {
            var p = it.next();
            if (p.checkAt > now && (!manual || p.building != null)) continue;
            if (p.blueprint.missingCable && !p.blueprint.repair(player, BaseGadget.getGadget(player))) {
                p.checkAt = Integer.MAX_VALUE;
                p.blueprint.ready(player);
                continue;
            }
            var result = p.verify(player.server.getLevel(p.origin.levelKey));
            if (result == Placement.Result.WAIT) {
                p.checkAt = now + (p.building == null ? 100 : 10);
                continue;
            }
            if (result == Placement.Result.COMPLETE) {
                it.remove();
                cleared++;
            } else {
                if (p.building != null) {
                    p.incomplete = true;
                    tell(player, "建造未完成，请检查 " + p.origin.blockPos.toShortString() + " 附近的缺失方块");
                }
                p.building = null;
                p.checkAt = Integer.MAX_VALUE;
            }
            changed = true;
        }
        if (changed) {
            measure(player, list);
            data.prune(tool);
            data.lastSync.remove(tool);
        }
        if (manual) tell(player, "已清理 " + cleared + " 个完成的规划");
    }

    static void remove(ServerPlayer player, ItemStack tool, UUID plan, boolean aimed) {
        var id = GadgetNBT.getUUID(tool);
        var data = OrderData.get(player.server);
        var list = data.plans.getOrDefault(id, List.of());
        var box = aimed ? target(player, tool, list) : list.stream().filter(p -> p.id.equals(plan)).findFirst().orElse(null);
        if (box == null || !box.id.equals(plan) || box.building != null) return;
        list.remove(box);
        var order = data.orders.get(box.order);
        if (order != null) order.removed++;
        data.confirm.remove(id);
        measure(player, list);
        data.prune(id);
        tell(player, order != null && (order.status == QUEUED || order.status == RUNNING)
                ? "已移除规划，AE 订单继续执行" : "已移除规划");
    }

    public static boolean undo(ServerPlayer player, ItemStack tool) {
        if (!(tool.getItem() instanceof GadgetCopyPaste) || !GadgetNBT.getSetting(tool, PLAN)) return false;
        OrderData data = OrderData.get(player.server);
        List<Placement> list = data.plans.getOrDefault(GadgetNBT.getUUID(tool), List.of());
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).order != null || list.get(i).building != null) continue;
            list.remove(i);
            measure(player, list);
            data.setDirty();
            sync(player, tool, data);
            tell(player, "已撤销最后一次累计");
            return true;
        }
        tell(player, "没有待提交的规划");
        return true;
    }

    static void sync(ServerPlayer player, ItemStack tool, OrderData data) {
        UUID id = GadgetNBT.getUUID(tool);
        var list = data.plans.getOrDefault(id, List.of());
        var keys = new HashSet<AEKey>();
        for (var p : list) if (p.building == null) keys.addAll(p.needs.keySet());
        var stock = new Materials(player, tool, keys);
        Map<AEKey, Long> allocated = new HashMap<>();
        ListTag boxes = new ListTag();
        int number = 0;
        int shared = 0;
        int count = 0;
        for (Placement p : list) {
            var job = data.orders.get(p.order);
            boolean available = true;
            number++;
            if (p.building == null) {
                for (var e : p.needs.entrySet())
                    if (allocated.merge(e.getKey(), e.getValue(), Long::sum) > stock.available(e.getKey())) available = false;
                if (p.order == null) {
                    count++;
                    shared += p.shared;
                }
            }
            if (p.origin.levelKey != player.level().dimension()) continue;
            var tag = new CompoundTag();
            tag.putLong("min", p.origin.blockPos.offset(p.blueprint.min).asLong());
            tag.putLong("max", p.origin.blockPos.offset(p.blueprint.max).asLong());
            tag.putUUID("id", p.id);
            tag.putInt("number", number);
            tag.putBoolean("building", p.building != null);
            tag.putInt("color", p.color(available, job));
            boxes.add(tag);
        }
        tool.getOrCreateTag().putInt("bg2_count", count);
        tool.getOrCreateTag().putInt("bg2_shared", shared);
        if (list.isEmpty()) data.plans.remove(id);
        OrderPackets.boxes(player, id, boxes);
    }
}
