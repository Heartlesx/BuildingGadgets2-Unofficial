package com.direwolf20.buildinggadgets2.common.network.packets;

import com.direwolf20.buildinggadgets2.client.screen.AreaExchangeGUI;
import com.direwolf20.buildinggadgets2.common.items.BaseGadget;
import com.direwolf20.buildinggadgets2.common.items.GadgetExchanger;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class PacketOpenAreaGUI {
    private final CompoundTag tag;

    public PacketOpenAreaGUI(CompoundTag tag) {
        this.tag = tag;
    }

    public static void encode(PacketOpenAreaGUI msg, FriendlyByteBuf buffer) {
        buffer.writeNbt(msg.tag);
    }

    public static PacketOpenAreaGUI decode(FriendlyByteBuf buffer) {
        CompoundTag tag = buffer.readNbt();
        return new PacketOpenAreaGUI(tag == null ? new CompoundTag() : tag);
    }

    public static class Handler {
        public static void handle(PacketOpenAreaGUI msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.runWhenOn(Dist.CLIENT, () -> () -> clientPacketHandler(msg)));
            ctx.get().setPacketHandled(true);
        }
    }

    public static void clientPacketHandler(PacketOpenAreaGUI msg) {
        Player player = Minecraft.getInstance().player;
        if (player == null) return;
        ItemStack gadget = BaseGadget.getGadget(player);
        if (gadget.isEmpty() || !(gadget.getItem() instanceof GadgetExchanger)) return;
        CompoundTag tag = gadget.getOrCreateTag();
        for (String key : GadgetExchanger.AREA_KEYS) {
            tag.remove(key);
        }
        tag.merge(msg.tag);
        Minecraft.getInstance().setScreen(new AreaExchangeGUI(gadget));
    }
}
