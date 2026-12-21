package com.direwolf20.buildinggadgets2.common.network.packets;

import com.direwolf20.buildinggadgets2.common.items.BaseGadget;
import com.direwolf20.buildinggadgets2.common.items.GadgetExchanger;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class PacketAreaAction {
    String action;

    public PacketAreaAction(String action) {
        this.action = action == null ? "" : action;
    }

    public static PacketAreaAction decode(FriendlyByteBuf buf) {
        return new PacketAreaAction(buf.readUtf());
    }

    public static void encode(PacketAreaAction message, FriendlyByteBuf buf) {
        buf.writeUtf(message.action);
    }

    public static void handle(PacketAreaAction message, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> {
            ServerPlayer sender = context.get().getSender();
            if (sender == null) {
                return;
            }

            ItemStack gadget = BaseGadget.getGadget(sender);
            if (gadget.isEmpty() || !(gadget.getItem() instanceof GadgetExchanger exchanger)) {
                return;
            }

            switch (message.action) {
                case "old", "new", "a", "b" -> {
                    GadgetNBT.setAreaPick(gadget, message.action);
                    sender.displayClientMessage(Component.translatable("buildinggadgets2.messages.areapick" + message.action), true);
                }
                case "clear_area" -> {
                    GadgetNBT.clearAreaPos(gadget);
                    GadgetNBT.setAreaPick(gadget, null);
                    GadgetExchanger.sendAreaSnapshot(sender, gadget);
                }
                case "execute" -> exchanger.executeAreaExchange(sender, gadget);
                default -> GadgetNBT.setAreaPick(gadget, null);
            }
        });

        context.get().setPacketHandled(true);
    }
}
