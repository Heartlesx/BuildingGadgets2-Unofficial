package com.direwolf20.buildinggadgets2.orders;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.*;
import appeng.crafting.CraftingPlan;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Only visible to the AE calculation for this exact, unique output. */
public final class MaterialPattern implements IPatternDetails {
    public static final String ID = "bg2_material_order";
    private static final Map<AEKey, MaterialPattern> pending = new ConcurrentHashMap<>();
    private final AEItemKey paper;
    private final IInput[] inputs;
    private final Object service;

    public MaterialPattern(UUID id, Object service, Map<AEKey, Long> amounts) {
        this.service = service;
        ItemStack stack = new ItemStack(Items.PAPER);
        stack.setHoverName(Component.literal("多方块材料包"));
        stack.getOrCreateTag().putUUID(ID, id);
        paper = AEItemKey.of(stack);
        inputs = amounts.entrySet().stream().map(e -> new Input(e.getKey(), e.getValue())).toArray(IInput[]::new);
    }

    public static MaterialPattern lookup(Object service, AEKey key) {
        MaterialPattern pattern = pending.get(key);
        return pattern != null && pattern.service == service ? pattern : null;
    }

    public void register() { pending.put(paper, this); }
    public void close() { pending.remove(paper, this); }

    public ICraftingPlan production(ICraftingPlan plan) {
        var tasks = new HashMap<>(plan.patternTimes());
        if (!paper.equals(plan.finalOutput().what()) || plan.simulation() || !Long.valueOf(1).equals(tasks.remove(this)))
            throw new IllegalStateException("Unexpected material plan");
        // The CPU keeps the ingredients. Never dispatch or serialize the virtual recipe.
        return new CraftingPlan(plan.finalOutput(), plan.bytes(), false, plan.multiplePaths(),
                plan.usedItems(), plan.emittedItems(), plan.missingItems(), tasks);
    }

    public AEItemKey getDefinition() { return paper; }
    public IInput[] getInputs() { return inputs; }
    public GenericStack[] getOutputs() { return new GenericStack[]{new GenericStack(paper, 1)}; }

    private record Input(AEKey key, long count) implements IInput {
        public GenericStack[] getPossibleInputs() { return new GenericStack[]{new GenericStack(key, 1)}; }
        public long getMultiplier() { return count; }
        public boolean isValid(AEKey candidate, Level level) { return key.equals(candidate); }
        public AEKey getRemainingKey(AEKey input) { return null; }
    }
}
