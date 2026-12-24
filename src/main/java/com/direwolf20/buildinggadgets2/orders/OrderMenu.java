package com.direwolf20.buildinggadgets2.orders;

import appeng.api.stacks.AEKey;
import com.direwolf20.buildinggadgets2.common.network.PacketHandler;
import com.direwolf20.buildinggadgets2.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.*;

import static com.direwolf20.buildinggadgets2.orders.MaterialOrder.tell;
import static com.direwolf20.buildinggadgets2.orders.OrderPackets.*;

final class OrderMenu {
    static void handle(ServerPlayer player, ItemStack tool, Request request) {
        var data = OrderData.get(player.server);
        var id = request.tool();
        var list = data.plans.getOrDefault(id, new ArrayList<>());
        var pending = list.stream().filter(p -> p.order == null && p.building == null).toList();
        switch (request.action()) {
            case AUTO -> {
                if (!GadgetNBT.getSetting(tool, Planner.PLAN)) GadgetNBT.toggleSetting(tool, Planner.AUTO);
            }
            case UNDO -> {
                Planner.undo(player, tool);
                return;
            }
            case AIM_REMOVE -> {
                if (!GadgetNBT.getSetting(tool, Planner.PLAN) || GadgetNBT.getSetting(tool, "bind")
                        || !GadgetNBT.getMode(tool).getId().getPath().equals("paste")) return;
                Planner.remove(player, tool, request.order(), true);
            }
            case PLANS, REMOVE, VERIFY, REFRESH_PLANS -> {
                if (request.action() == Action.REMOVE) Planner.remove(player, tool, request.order(), false);
                if (request.action() == Action.VERIFY) Planner.verify(player, id, data, true);
                var tag = message(id, "plans");
                var rows = new ListTag();
                int number = 0;
                for (var plan : list) {
                    var row = new CompoundTag();
                    row.putUUID("id", plan.id);
                    row.putString("name", "#" + (++number) + " " + (plan.blueprint.missingCable ? "缺少 ME 部件数据" : plan.blueprint.name));
                    row.putString("location", plan.origin.levelKey.location() + "  " + plan.origin.blockPos.toShortString());
                    row.putBoolean("building", plan.building != null);
                    row.putBoolean("ordered", plan.order != null);
                    rows.add(row);
                }
                tag.put("rows", rows);
                tag.putBoolean("refresh", request.action() == Action.REFRESH_PLANS);
                tag.putInt("scroll", request.count());
                PacketHandler.sendTo(new Update(tag), player);
            }
            case PLAN -> GadgetNBT.toggleSetting(tool, Planner.PLAN);
            case RELEASE -> {
                if (data.confirm.containsKey(id)) released.add(player.getUUID());
                return;
            }
            case PREVIEW -> {
                if (data.previewAllowed(player) && (GadgetNBT.getSetting(tool, Planner.PLAN) || GadgetNBT.getSetting(tool, Planner.AUTO)))
                    preview(player, tool, id, data, list);
                return;
            }
            case CLEAR -> {
                int now = player.server.getTickCount();
                if (data.clear.getOrDefault(id, -1) < now) {
                    data.clear.put(id, now + 80);
                    tell(player, "4 秒内再次点击清空，清空未提交的规划");
                    return;
                }
                data.clear.remove(id);
                list.removeAll(pending);
                data.confirm.remove(id);
                Planner.measure(player, list);
                data.setDirty();
                tell(player, "已清空未提交的规划");
            }
            case SUBMIT -> {
                for (var p : pending) if (!p.blueprint.ready(player)) return;
                if (!pending.isEmpty() && data.submit(player, tool, pending, Planner.measure(player, pending), pending.size()))
                    GadgetNBT.setSetting(tool, Planner.PLAN, false);
            }
            case BATCH, BUY -> {
                int amount = request.action() == Action.BATCH ? 1 : request.count();
                if (amount < 1) return;
                var copy = data.current(player, tool);
                if (copy.blocks.isEmpty()) {
                    tell(player, "请先复制结构");
                    return;
                }
                if (!copy.ready(player)) return;
                Map<AEKey, Long> needs = new LinkedHashMap<>();
                copy.cells.forEach((pos, cell) -> cell.count(player, player.serverLevel(), player.blockPosition().offset(pos), needs, amount));
                if (request.action() == Action.BUY) {
                    data.submit(player, tool, List.of(), needs, amount);
                    return;
                }
                var tag = message(id, "batch");
                tag.put("rows", rows(player, tool, needs, Map.of()));
                PacketHandler.sendTo(new Update(tag), player);
                return;
            }
            case CANCEL, MANAGE, DELETE, CLEAR_HISTORY, REFRESH -> {
                Set<UUID> linked = new HashSet<>();
                for (var p : list) linked.add(p.order);
                if (request.action() == Action.DELETE || request.action() == Action.CLEAR_HISTORY) {
                    data.orders.values().removeIf(job -> job.tool.equals(id) && job.removable(linked.contains(job.id))
                            && (request.action() == Action.CLEAR_HISTORY || request.order().equals(job.id)));
                    data.setDirty();
                }
                if (request.action() == Action.CANCEL) data.cancel(id, request.order());
                var tag = message(id, "manage");
                tag.putBoolean("refresh", request.action() == Action.REFRESH);
                ListTag pages = new ListTag();
                var history = data.orders.values().stream().filter(job -> job.tool.equals(id)).toList();
                tag.putBoolean("canClear", history.stream().anyMatch(job -> job.removable(linked.contains(job.id))));
                int total = history.size() + (pending.isEmpty() ? 0 : 1);
                int index = total == 0 ? 0 : Math.floorMod(request.count(), total);
                tag.putInt("index", index);
                tag.putInt("total", total);
                if (!pending.isEmpty() && index == 0) {
                    var page = new CompoundTag();
                    page.putString("name", "待下单 · " + pending.size() + " 组");
                    page.put("rows", rows(player, tool, remaining(pending), Map.of()));
                    pages.add(page);
                } else if (total > 0) {
                    MaterialOrder order = history.get(total - index - 1);
                    var page = new CompoundTag();
                    String state = switch (order.status) {
                        case QUEUED -> "计算或等待 CPU";
                        case RUNNING -> "正在合成";
                        case DONE -> order.errors.isEmpty() ? "已完成" : "部分完成";
                        case CANCELLED -> "已取消";
                        case FAILED -> "未提交";
                    };
                    var related = list.stream().filter(p -> order.id.equals(p.order)).toList();
                    page.putBoolean("delete", order.removable(!related.isEmpty()));
                    if (related.isEmpty()) {
                        page.putString("name", state + " · " + order.groups + " 组");
                        page.putBoolean("history", order.status == MaterialOrder.Status.DONE && order.errors.isEmpty());
                        page.put("rows", rows(player, tool, order.needs, order.errors));
                    } else {
                        int totalPlans = order.groups - order.removed;
                        int completed = totalPlans - related.size();
                        var remaining = remaining(related);
                        var materials = rows(player, tool, remaining, order.errors);
                        if (related.stream().anyMatch(p -> p.building != null)) state = "施工中";
                        else if (related.stream().anyMatch(p -> p.incomplete)) state = "建造未完成";
                        else if (order.status == MaterialOrder.Status.DONE)
                            state = materials.stream().map(t -> (CompoundTag)t).allMatch(r -> r.getLong("have") >= r.getLong("need"))
                                    ? "材料齐全" : "材料不足";
                        page.putString("name", state + " · 已建 " + completed + "/" + totalPlans + " 组");
                        page.put("rows", materials);
                    }
                    page.putUUID("id", order.id);
                    page.putBoolean("cancel", order.status == MaterialOrder.Status.QUEUED);
                    pages.add(page);
                }
                tag.put("pages", pages);
                PacketHandler.sendTo(new Update(tag), player);
            }
        }
        if (request.action() != Action.REFRESH && request.action() != Action.REFRESH_PLANS)
            Planner.sync(player, tool, data);
    }

    private static Map<AEKey, Long> remaining(List<Placement> list) {
        Map<AEKey, Long> result = new LinkedHashMap<>();
        for (var p : list) {
            if (p.building == null) p.needs.forEach((key, count) -> result.merge(key, count, Long::sum));
        }
        return result;
    }

    private static ListTag rows(ServerPlayer player, ItemStack tool, Map<AEKey, Long> needs, Map<AEKey, String> errors) {
        var stock = new Materials(player, tool, needs.keySet());
        ListTag rows = new ListTag();
        needs.forEach((key, count) -> {
            var row = new CompoundTag();
            row.put("icon", key.wrapForDisplayOrFilter().save(new CompoundTag()));
            row.putString("name", key.getDisplayName().getString());
            row.putLong("need", count);
            row.putLong("have", stock.available(key));
            if (errors.containsKey(key)) row.putString("reason", errors.get(key));
            else if (stock.grid != null && !stock.grid.getCraftingService().isCraftable(key)) row.putString("reason", "无样板");
            rows.add(row);
        });
        return rows;
    }

    private static void preview(ServerPlayer player, ItemStack tool, UUID id, OrderData data, List<Placement> list) {
        var copy = data.current(player, tool);
        var pos = GadgetNBT.getAnchorPos(tool);
        if (pos.equals(GadgetNBT.nullPos)) pos = VectorHelper.getLookingAt(player, tool).getBlockPos();
        var offset = GadgetNBT.getRelativePaste(tool);
        var origin = new DimBlockPos(player.level(), pos.above().offset(offset));
        var box = new Placement(copy, origin, GadgetNBT.getPasteReplace(tool), offset);
        if (data.confirm.containsKey(id) && !data.confirm.get(id).same(box)) data.confirm.remove(id);
        if (copy.blocks.isEmpty()) return;
        Set<BlockPos> conflicts = new HashSet<>(), shared = new HashSet<>();
        Planner.inspect(player, box, list, conflicts, shared);
        var tag = message(id, "preview");
        tag.putLong("origin", origin.blockPos.asLong());
        tag.putLongArray("red", conflicts.stream().mapToLong(BlockPos::asLong).toArray());
        tag.putLongArray("purple", shared.stream().mapToLong(BlockPos::asLong).toArray());
        PacketHandler.sendTo(new Update(tag), player);
    }
}
