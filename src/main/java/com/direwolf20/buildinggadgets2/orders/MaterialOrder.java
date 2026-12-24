package com.direwolf20.buildinggadgets2.orders;

import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.*;
import appeng.api.networking.crafting.*;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.*;
import appeng.crafting.execution.CraftingCpuLogic;
import com.direwolf20.buildinggadgets2.util.DimBlockPos;
import com.mojang.logging.LogUtils;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;
import java.util.concurrent.Future;

public final class MaterialOrder {
    enum Status { QUEUED, RUNNING, DONE, CANCELLED, FAILED }
    final UUID id, tool, owner;
    final DimBlockPos access;
    final int groups;
    boolean planned;
    int removed;

    boolean removable(boolean linked) {
        return !linked && status != Status.QUEUED && status != Status.RUNNING;
    }
    Status status = Status.QUEUED;
    final Map<AEKey, Long> needs = new LinkedHashMap<>();
    public final Map<AEKey, Long> production = new LinkedHashMap<>();
    final Map<AEKey, String> errors = new LinkedHashMap<>();
    private MaterialPattern pattern;
    private Future<ICraftingPlan> future;
    private ICraftingService service;
    private ICraftingPlan ready;
    private final Deque<AEKey> candidates = new ArrayDeque<>();
    private final Map<AEKey, Long> accepted = new LinkedHashMap<>();
    private AEKey probe;
    private boolean reducing;
    private boolean waiting;

    MaterialOrder(UUID tool, ServerPlayer player, DimBlockPos access, int groups) {
        id = UUID.randomUUID();
        this.tool = tool;
        owner = player.getUUID();
        this.access = access;
        this.groups = groups;
    }

    MaterialOrder(CompoundTag tag) {
        id = tag.getUUID("id");
        tool = tag.getUUID("tool");
        owner = tag.getUUID("owner");
        access = tag.contains("access") ? new DimBlockPos(tag.getCompound("access")) : null;
        groups = tag.getInt("groups");
        planned = tag.getBoolean("planned");
        removed = tag.getInt("removed");
        status = Status.valueOf(tag.getString("status"));
        Materials.read(tag.getList("needs", 10), needs);
        Materials.read(tag.getList("production", 10), production);
        for (Tag entry : tag.getList("errors", 10)) {
            CompoundTag error = (CompoundTag) entry;
            AEKey key = AEKey.fromTagGeneric(error.getCompound("key"));
            if (key != null) errors.put(key, error.getString("reason"));
        }
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", id);
        tag.putUUID("tool", tool);
        tag.putUUID("owner", owner);
        if (access != null) tag.put("access", access.toNBT());
        tag.putInt("groups", groups);
        tag.putBoolean("planned", planned);
        tag.putInt("removed", removed);
        tag.putString("status", status.name());
        tag.put("needs", Materials.write(needs));
        tag.put("production", Materials.write(production));
        ListTag failures = new ListTag();
        errors.forEach((key, reason) -> {
            CompoundTag error = new CompoundTag();
            error.put("key", key.toTagGeneric());
            error.putString("reason", reason);
            failures.add(error);
        });
        tag.put("errors", failures);
        return tag;
    }

    void close() {
        if (future != null) future.cancel(true);
        if (pattern != null) pattern.close();
        future = null;
        pattern = null;
        ready = null;
        service = null;
        candidates.clear();
        accepted.clear();
    }

    public boolean complete(CraftingCpuLogic cpu) {
        if (production.isEmpty()) return false;
        for (var entry : production.entrySet()) {
            if (cpu.getStored(entry.getKey()) < entry.getValue()) return false;
        }
        Set<AEKey> waitingFor = new HashSet<>();
        cpu.getAllWaitingFor(waitingFor);
        if (!waitingFor.isEmpty()) return false;
        KeyCounter items = new KeyCounter();
        cpu.getAllItems(items);
        for (var item : items) {
            if (cpu.getPendingOutputs(item.getKey()) > 0) return false;
        }
        return true;
    }

    private void calculate(ServerPlayer player, IGridNode node, Map<AEKey, Long> requested) {
        pattern = new MaterialPattern(id, service, requested);
        pattern.register();
        var source = IActionSource.ofPlayer(player);
        var requester = new ICraftingSimulationRequester() {
            public IActionSource getActionSource() { return source; }
            public IGridNode getGridNode() { return node; }
        };
        future = service.beginCraftingCalculation(access.getLevel(player.server), requester,
                pattern.getDefinition(), 1, CalculationStrategy.REPORT_MISSING_ITEMS);
    }

    void advance(ServerPlayer player, OrderData data) {
        try {
            IWirelessAccessPoint point = Materials.access(player, access);
            if (point == null || !point.isActive() || point.getGrid() == null) {
                fail(player, data, "无线访问点离线");
                return;
            }
            ICraftingService current = point.getGrid().getCraftingService();
            if (service != null && service != current) {
                fail(player, data, "网络已改变，请重新下单");
                return;
            }
            service = current;
            if (future == null && ready == null) {
                calculate(player, point.getActionableNode(), production);
                return;
            }
            if (future != null) {
                if (!future.isDone()) return;
                ICraftingPlan plan = future.get();
                future = null;
                pattern.close();
                if (plan.simulation() || reducing) {
                    reduce(player, point.getActionableNode(), plan, data);
                    return;
                }
                ready = pattern.production(plan);
            }
            if (waiting) {
                if (player.server.getTickCount() % 40 != 0 || service.getCpus().stream()
                        .noneMatch(cpu -> !cpu.isBusy() && cpu.getAvailableStorage() >= ready.bytes())) return;
                waiting = false;
                ready = null;
                calculate(player, point.getActionableNode(), production);
                return;
            }
            var result = service.submitJob(ready, null, null, true, IActionSource.ofPlayer(player));
            if (result.successful()) {
                status = Status.RUNNING;
                data.setDirty();
                close();
                tell(player, "已提交多方块材料包，" + groups + " 组，" + production.size() + " 种材料"
                        + (errors.isEmpty() ? "" : "，另有 " + errors.size() + " 种无法合成"));
            } else if (result.errorCode() == CraftingSubmitErrorCode.CPU_BUSY
                    || result.errorCode() == CraftingSubmitErrorCode.NO_CPU_FOUND
                    || result.errorCode() == CraftingSubmitErrorCode.NO_SUITABLE_CPU_FOUND) {
                if (!waiting) tell(player, "等待可用的 AE 合成 CPU，需要 " + ready.bytes() + " 字节");
                waiting = true;
            } else fail(player, data, "提交失败，请检查库存和访问权限：" + result.errorCode());
        } catch (Exception ex) {
            LogUtils.getLogger().error("Material order {} failed", id, ex);
            fail(player, data, "合成计划计算失败，已保留规划");
        }
    }

    // Retry only after a failed combined simulation. Each new ingredient must fit
    // together with all previously accepted ingredients, including shared raw materials.
    private void reduce(ServerPlayer player, IGridNode node, ICraftingPlan plan, OrderData data) {
        if (!reducing) {
            accepted.clear();
            reducing = true;
            candidates.addAll(production.keySet());
        } else if (plan.simulation()) {
            StringJoiner missing = new StringJoiner("、");
            for (var entry : plan.missingItems())
                missing.add(entry.getKey().getDisplayName().getString() + " ×" + entry.getLongValue());
            errors.put(probe, "缺原料 " + missing);
        } else accepted.put(probe, production.get(probe));

        if (!candidates.isEmpty()) {
            probe = candidates.removeFirst();
            var next = new LinkedHashMap<>(accepted);
            next.put(probe, production.get(probe));
            calculate(player, node, next);
        } else if (accepted.isEmpty() || accepted.equals(production)) {
            fail(player, data, "原料不足，请查看备料清单");
        } else {
            production.clear();
            production.putAll(accepted);
            reducing = false;
            data.setDirty();
            calculate(player, node, production);
        }
    }

    void fail(ServerPlayer player, OrderData data, String reason) {
        close();
        status = Status.FAILED;
        data.release(this);
        tell(player, reason);
    }

    static void tell(ServerPlayer player, String message) {
        if (player != null) player.displayClientMessage(Component.literal(message), true);
    }
}
