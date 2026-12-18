package com.direwolf20.buildinggadgets2.common.network.packets;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Forces the client to recompute cached ModelData (render state) of cable buses whose
 * rendering depends on an adjacent cable whose type was changed in place.
 */
public class PacketRefreshAeCableRender {
    private final List<BlockPos> positions;

    public PacketRefreshAeCableRender(List<BlockPos> positions) {
        this.positions = positions;
    }

    public static void encode(PacketRefreshAeCableRender msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.positions.size());
        for (BlockPos pos : msg.positions) {
            buf.writeBlockPos(pos);
        }
    }

    public static PacketRefreshAeCableRender decode(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        List<BlockPos> positions = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            positions.add(buf.readBlockPos());
        }
        return new PacketRefreshAeCableRender(positions);
    }

    public static class Handler {
        public static void handle(PacketRefreshAeCableRender msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.runWhenOn(Dist.CLIENT, () -> () -> clientHandler(msg)));
            ctx.get().setPacketHandled(true);
        }
    }

    private static void clientHandler(PacketRefreshAeCableRender msg) {
        Level level = Minecraft.getInstance().level;
        if (level == null) return;
        for (BlockPos pos : msg.positions) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be == null) continue;
            be.requestModelDataUpdate();
            BlockState state = level.getBlockState(pos);
            level.sendBlockUpdated(pos, state, state, 0);
        }
    }
}
