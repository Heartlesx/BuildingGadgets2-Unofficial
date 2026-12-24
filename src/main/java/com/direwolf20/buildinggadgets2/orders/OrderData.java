package com.direwolf20.buildinggadgets2.orders;

import appeng.api.stacks.AEKey;
import com.direwolf20.buildinggadgets2.common.items.*;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;

import static com.direwolf20.buildinggadgets2.orders.MaterialOrder.Status.*;
import static com.direwolf20.buildinggadgets2.orders.MaterialOrder.tell;

public final class OrderData extends SavedData {
    private final MinecraftServer server;
    final Map<UUID, List<Placement>> plans = new HashMap<>();
    final Map<UUID, MaterialOrder> orders = new LinkedHashMap<>();
    final Map<UUID, BuildPayment> payments = new HashMap<>();
    final Map<UUID, Placement> confirm = new HashMap<>();
    final Map<UUID, Integer> clear = new HashMap<>();
    final Map<UUID, Integer> lastSync = new HashMap<>();
    private final Map<UUID, Blueprint> currentCopies = new WeakHashMap<>();
    private final Map<UUID, Integer> previews = new HashMap<>();
    void prune(UUID tool) {
        Set<UUID> linked = new HashSet<>();
        for (var p : plans.getOrDefault(tool, List.of())) linked.add(p.order);
        orders.values().removeIf(job -> job.tool.equals(tool) && job.planned && job.status == DONE
                && !linked.contains(job.id));
        setDirty();
    }

    public static OrderData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(tag -> new OrderData(server, tag),
                () -> new OrderData(server, new CompoundTag()), "buildinggadgets2_orders");
    }

    Blueprint current(ServerPlayer player, ItemStack tool) {
        UUID id = GadgetNBT.getUUID(tool);
        Blueprint current = currentCopies.get(id);
        UUID key = Blueprint.key(tool);
        if (current == null || !current.id.equals(key)) {
            current = plans.getOrDefault(id, List.of()).stream().map(p -> p.blueprint)
                    .filter(copy -> key.equals(copy.id)).findFirst().orElseGet(() -> new Blueprint(player, tool));
            currentCopies.put(id, current);
        }
        return current;
    }

    boolean previewAllowed(ServerPlayer player) {
        int now = server.getTickCount();
        if (now - previews.getOrDefault(player.getUUID(), -4) < 3) return false;
        previews.put(player.getUUID(), now);
        return true;
    }

    private OrderData(MinecraftServer server, CompoundTag tag) {
        this.server = server;
        for (Tag entry : tag.getList("payments", 10)) {
            CompoundTag payment = (CompoundTag)entry;
            payments.put(payment.getUUID("build"), new BuildPayment(payment));
        }
        Map<UUID, Blueprint> blueprints = new HashMap<>();
        for (Tag entry : tag.getList("copies", 10)) {
            Blueprint copy = new Blueprint((CompoundTag)entry);
            blueprints.put(copy.id, copy);
        }
        for (Tag entry : tag.getList("placements", 10)) {
            CompoundTag item = (CompoundTag)entry;
            plans.computeIfAbsent(item.getUUID("tool"), k -> new ArrayList<>()).add(new Placement(item, blueprints));
        }
        for (Tag entry : tag.getList("orders", 10)) {
            MaterialOrder order = new MaterialOrder((CompoundTag)entry);
            orders.put(order.id, order);
        }
        for (var list : plans.values()) {
            for (var p : list) {
                var job = orders.get(p.order);
                if (job != null) job.planned = true;
            }
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag copies = new ListTag(), placements = new ListTag(), jobs = new ListTag();
        Set<UUID> saved = new HashSet<>();
        plans.forEach((tool, list) -> {
            for (Placement plan : list) {
                if (saved.add(plan.blueprint.id)) copies.add(plan.blueprint.save());
                CompoundTag item = plan.save();
                item.putUUID("tool", tool);
                placements.add(item);
            }
        });
        orders.values().forEach(order -> jobs.add(order.save()));
        tag.put("copies", copies);
        tag.put("placements", placements);
        tag.put("orders", jobs);
        ListTag unspent = new ListTag();
        payments.forEach((id, payment) -> unspent.add(payment.save(id)));
        tag.put("payments", unspent);
        return tag;
    }

    public MaterialOrder active(UUID id) {
        MaterialOrder order = orders.get(id);
        return order != null && order.status == RUNNING ? order : null;
    }

    void release(MaterialOrder order) {
        for (Placement p : plans.getOrDefault(order.tool, List.of()))
            if (order.id.equals(p.order)) p.order = null;
        lastSync.remove(order.tool);
        setDirty();
    }

    public void finished(MaterialOrder order, boolean success) {
        order.status = success ? DONE : CANCELLED;
        if (!success) release(order);
        else prune(order.tool);
        lastSync.remove(order.tool);
        setDirty();
        tell(server.getPlayerList().getPlayer(order.owner), success ? "多方块材料包合成结束，正在返库" : "订单已取消，规划已保留");
    }

    void cancel(UUID tool, UUID id) {
        MaterialOrder job = orders.get(id);
        if (job == null || !tool.equals(job.tool) || job.status != QUEUED) return;
        job.close();
        job.status = CANCELLED;
        release(job);
    }

    boolean submit(ServerPlayer player, ItemStack gadget, List<Placement> batch, Map<AEKey, Long> needs, int groups) {
        UUID tool = GadgetNBT.getUUID(gadget);
        Materials stock = new Materials(player, gadget, needs.keySet());
        Map<AEKey, Long> allocated = new HashMap<>();
        Set<UUID> accounted = new HashSet<>();
        for (Placement p : plans.getOrDefault(tool, List.of())) {
            if (p.order == null || batch.contains(p) || p.building != null) continue;
            MaterialOrder existing = orders.get(p.order);
            if (existing == null) continue;
            accounted.add(existing.id);
            p.needs.forEach((key, amount) -> allocated.merge(key, amount, Long::sum));
        }
        for (UUID id : accounted) {
            MaterialOrder existing = orders.get(id);
            if (existing.status != RUNNING && existing.status != QUEUED) continue;
            existing.production.forEach((key, count) -> allocated.computeIfPresent(key, (k, n) -> Math.max(0L, n - count)));
        }
        Map<AEKey, Long> combined = new LinkedHashMap<>();
        needs.forEach((key, amount) -> combined.put(key, amount + allocated.getOrDefault(key, 0L)));
        if (!stock.enough(combined) && stock.grid == null) {
            tell(player, stock.bound == null ? "请先绑定 AE 无线访问点" : "无线访问点离线或无法访问");
            return false;
        }
        MaterialOrder job = new MaterialOrder(tool, player, stock.bound, groups);
        job.needs.putAll(needs);
        combined.forEach((key, amount) -> {
            if (amount <= stock.available(key)) return;
            if (!stock.grid.getCraftingService().isCraftable(key)) job.errors.put(key, "无合成样板");
            else job.production.put(key, amount - stock.local.getOrDefault(key, 0L));
        });
        if (job.production.isEmpty()) {
            if (!job.errors.isEmpty()) {
                job.status = FAILED;
                orders.put(job.id, job);
                setDirty();
                tell(player, "缺少合成样板，请查看备料清单");
                return false;
            }
            job.status = DONE;
            tell(player, "现有材料已满足 " + groups + " 组需求");
        } else tell(player, "正在计算 " + groups + " 组材料的合成计划");
        orders.put(job.id, job);
        job.planned = !batch.isEmpty();
        batch.forEach(p -> p.order = job.id);
        prune(tool);
        lastSync.remove(tool);
        return true;
    }

    public void tick() {
        if (server.getTickCount() % 5 != 0) return;
        if (server.getTickCount() % 20 == 0) {
            payments.entrySet().removeIf(entry -> {
                if (com.direwolf20.buildinggadgets2.common.events.ServerTickHandler.buildMap.containsKey(entry.getKey())) return false;
                ServerPlayer player = server.getPlayerList().getPlayer(entry.getValue().owner);
                if (player == null) return false;
                setDirty();
                return entry.getValue().refund(player);
            });
        }
        Set<UUID> busy = new HashSet<>();
        for (MaterialOrder order : orders.values()) {
            if (order.status != QUEUED || !busy.add(order.tool)) continue;
            ServerPlayer player = server.getPlayerList().getPlayer(order.owner);
            if (player != null) order.advance(player, this);
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ItemStack tool = BaseGadget.getGadget(player);
            if (!(tool.getItem() instanceof GadgetCopyPaste) || !tool.hasTag()) continue;
            UUID id = GadgetNBT.getUUID(tool);
            if (!plans.containsKey(id)) continue;
            Planner.verify(player, id, this, false);
            if (server.getTickCount() - lastSync.getOrDefault(id, -40) >= 40) {
                lastSync.put(id, server.getTickCount());
                Planner.sync(player, tool, this);
            }
        }
    }

    public void stop() {
        orders.values().forEach(MaterialOrder::close);
        payments.keySet().forEach(com.direwolf20.buildinggadgets2.common.events.ServerTickHandler.buildMap::remove);
    }

    public void spent(UUID id, net.minecraft.core.BlockPos pos) {
        BuildPayment payment = payments.get(id);
        if (payment != null) {
            payment.spend(pos);
            setDirty();
        }
    }
}
