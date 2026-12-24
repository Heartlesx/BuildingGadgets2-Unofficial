package com.direwolf20.buildinggadgets2.mixin;

import appeng.api.stacks.*;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.direwolf20.buildinggadgets2.orders.*;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "appeng.crafting.execution.CraftingCpuLogic", remap = false)
abstract class OrderCpuMixin {
    @Shadow @Final CraftingCPUCluster cluster;
    @Shadow public abstract GenericStack getFinalJobOutput();
    @Shadow private void finishJob(boolean success) { throw new AssertionError(); }

    @Unique
    private MaterialOrder bg2$order() {
        GenericStack output = getFinalJobOutput();
        if (output == null || !(output.what() instanceof AEItemKey item) || item.getItem() != Items.PAPER
                || item.getTag() == null || !item.getTag().hasUUID(MaterialPattern.ID)) return null;
        return OrderData.get(cluster.getLevel().getServer()).active(item.getTag().getUUID(MaterialPattern.ID));
    }

    @Inject(method = "tickCraftingLogic", at = @At("TAIL"))
    private void bg2$release(CallbackInfo ci) {
        MaterialOrder order = bg2$order();
        if (order == null || cluster.getLevel().getGameTime() % 10 != 0 || !cluster.isActive()) return;
        if (!order.complete((CraftingCpuLogic)(Object)this)) return;
        finishJob(true);
        cluster.updateOutput(null);
        cluster.markDirty();
    }

    @Inject(method = "finishJob", at = @At("HEAD"))
    private void bg2$finished(boolean success, CallbackInfo ci) {
        MaterialOrder order = bg2$order();
        if (order != null) OrderData.get(cluster.getLevel().getServer()).finished(order, success);
    }
}
