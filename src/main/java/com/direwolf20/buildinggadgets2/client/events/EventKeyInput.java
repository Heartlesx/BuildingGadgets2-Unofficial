package com.direwolf20.buildinggadgets2.client.events;

import com.direwolf20.buildinggadgets2.BuildingGadgets2;
import com.direwolf20.buildinggadgets2.client.KeyBindings;
import com.direwolf20.buildinggadgets2.client.screen.DestructionGUI;
import com.direwolf20.buildinggadgets2.client.screen.ModeRadialMenu;
import com.direwolf20.buildinggadgets2.client.screen.OrderScreen;
import com.direwolf20.buildinggadgets2.common.items.GadgetCopyPaste;
import com.direwolf20.buildinggadgets2.orders.OrderPackets;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import com.direwolf20.buildinggadgets2.common.items.BaseGadget;
import com.direwolf20.buildinggadgets2.common.items.GadgetDestruction;
import com.direwolf20.buildinggadgets2.common.network.PacketHandler;
import com.direwolf20.buildinggadgets2.common.network.packets.PacketAnchor;
import com.direwolf20.buildinggadgets2.common.network.packets.PacketRangeChange;
import com.direwolf20.buildinggadgets2.common.network.packets.PacketUndo;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.event.TickEvent.Phase;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

@EventBusSubscriber(modid = BuildingGadgets2.MODID, value = Dist.CLIENT)
public class EventKeyInput {
    private static boolean removing;

    private static boolean planning(ItemStack tool) {
        return tool.getItem() instanceof GadgetCopyPaste && GadgetNBT.getSetting(tool, "bg2_plan")
                && GadgetNBT.getMode(tool).getId().getPath().equals("paste");
    }

    @SubscribeEvent
    public static void usePlan(InputEvent.InteractionKeyMappingTriggered event) {
        var player = Minecraft.getInstance().player;
        if (!event.isUseItem() || player == null) return;
        var tool = player.getItemInHand(event.getHand());
        if (!planning(tool) || !OrderScreen.deleting(player, tool)) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (removing) return;
        removing = true;
        var box = OrderScreen.target(player, tool);
        if (box != null && !box.getBoolean("building"))
            PacketHandler.sendToServer(new OrderPackets.Request(OrderPackets.Action.AIM_REMOVE,
                    GadgetNBT.getUUID(tool), 0, box.getUUID("id")));
    }

    @SubscribeEvent
    public static void drawPlanHud(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;
        var tool = BaseGadget.getGadget(mc.player);
        if (planning(tool)) OrderScreen.hud(event.getGuiGraphics(), mc.player, tool);
    }

    @SubscribeEvent
    public static void handleEventInput(ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || event.phase == Phase.START)
            return;

        if (!mc.options.keyUse.isDown()) removing = false;

        /*if (KeyBindings.materialList.consumeClick()) {
            GuiMod.MATERIAL_LIST.openScreen(mc.player);
            return;
        }*/

        ItemStack tool = BaseGadget.getGadget(mc.player);
        if (tool.isEmpty())
            return;

        KeyMapping mode = KeyBindings.menuSettings;
        if (!(mc.screen instanceof ModeRadialMenu) && mode.consumeClick() && ((mode.getKeyModifier() == KeyModifier.NONE
                && KeyModifier.getActiveModifier() == KeyModifier.NONE) || mode.getKeyModifier() != KeyModifier.NONE)) {
            if (tool.getItem() instanceof GadgetDestruction)
                mc.setScreen(new DestructionGUI(tool, true));
            else
                mc.setScreen(new ModeRadialMenu(tool));
        } else if (KeyBindings.undo.consumeClick()) {
            PacketHandler.sendToServer(new PacketUndo());
        } else if (KeyBindings.anchor.consumeClick()) {
            PacketHandler.sendToServer(new PacketAnchor());
        } else if (KeyBindings.range.consumeClick()) {
            int oldRange = GadgetNBT.getToolRange(tool);
            int newRange = oldRange + 1 > 15 ? 1 : oldRange + 1;
            PacketHandler.sendToServer(new PacketRangeChange(newRange));
        }/*else if (KeyBindings.rotateMirror.consumeClick()) {
            PacketHandler.sendToServer(new PacketRotateMirror());
        } else if (KeyBindings.undo.consumeClick()) {
            PacketHandler.sendToServer(new PacketUndo());
        } else if (KeyBindings.anchor.consumeClick()) {
            PacketHandler.sendToServer(new PacketAnchor());
        } else if (KeyBindings.fuzzy.consumeClick()) {
            PacketHandler.sendToServer(new PacketToggleFuzzy());
        } else if (KeyBindings.connectedArea.consumeClick()) {
            PacketHandler.sendToServer(new PacketToggleConnectedArea());
        }*/
    }
}
