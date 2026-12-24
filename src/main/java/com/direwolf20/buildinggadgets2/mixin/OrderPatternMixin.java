package com.direwolf20.buildinggadgets2.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.direwolf20.buildinggadgets2.orders.MaterialPattern;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;
import java.util.List;

@Pseudo
@Mixin(targets = "appeng.me.service.CraftingService", remap = false)
abstract class OrderPatternMixin {
    @Inject(method = "getCraftingFor", at = @At("HEAD"), cancellable = true)
    private void bg2$pattern(AEKey key, CallbackInfoReturnable<Collection<IPatternDetails>> result) {
        MaterialPattern pattern = MaterialPattern.lookup(this, key);
        if (pattern != null) result.setReturnValue(List.of(pattern));
    }
}
