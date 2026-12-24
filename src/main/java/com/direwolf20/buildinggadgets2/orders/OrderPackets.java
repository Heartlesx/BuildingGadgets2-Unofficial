package com.direwolf20.buildinggadgets2.orders;

import com.direwolf20.buildinggadgets2.client.screen.OrderScreen;
import com.direwolf20.buildinggadgets2.common.items.*;
import com.direwolf20.buildinggadgets2.common.network.PacketHandler;
import com.direwolf20.buildinggadgets2.integration.AE2Integration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import net.minecraft.nbt.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.*;
import java.util.function.Supplier;

public final class OrderPackets {
    static final Set<UUID> released = new HashSet<>();
    public enum Action { AUTO, PLAN, SUBMIT, CLEAR, BATCH, MANAGE, BUY, CANCEL, RELEASE, PREVIEW,
        PLANS, REMOVE, AIM_REMOVE, UNDO, VERIFY, DELETE, CLEAR_HISTORY, REFRESH, REFRESH_PLANS }

    public record Request(Action action, UUID tool, int count, UUID order) {
        public Request(FriendlyByteBuf buf) {
            this(buf.readEnum(Action.class), buf.readUUID(), buf.readVarInt(), buf.readUUID());
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeEnum(action);
            buf.writeUUID(tool);
            buf.writeVarInt(count);
            buf.writeUUID(order);
        }

        public void handle(Supplier<NetworkEvent.Context> ctx) {
            var player = ctx.get().getSender();
            if (player != null && AE2Integration.isLoaded()) ctx.get().enqueueWork(() -> {
                var stack = BaseGadget.getGadget(player);
                if (!(stack.getItem() instanceof GadgetCopyPaste)) return;
                UUID actual = GadgetNBT.getUUID(stack);
                if (actual.equals(tool) || action == Action.AUTO || action == Action.PLAN)
                    OrderMenu.handle(player, stack, new Request(action, actual, count, order));
            });
            ctx.get().setPacketHandled(true);
        }
    }

    public record Update(CompoundTag tag) {
        public Update(FriendlyByteBuf buf) { this(buf.readNbt()); }
        public void encode(FriendlyByteBuf buf) { buf.writeNbt(tag); }
        public void handle(Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> OrderScreen.receive(tag));
            ctx.get().setPacketHandled(true);
        }
    }

    static CompoundTag message(UUID tool, String type) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("tool", tool);
        tag.putString("type", type);
        return tag;
    }

    static void boxes(ServerPlayer player, UUID tool, ListTag boxes) {
        var tag = message(tool, "boxes");
        tag.put("boxes", boxes);
        tag.putString("dim", player.level().dimension().location().toString());
        PacketHandler.sendTo(new Update(tag), player);
    }

    static void confirm(ServerPlayer player, UUID tool) {
        PacketHandler.sendTo(new Update(message(tool, "confirm")), player);
    }
}
