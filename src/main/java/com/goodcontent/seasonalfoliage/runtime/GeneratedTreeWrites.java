package com.goodcontent.seasonalfoliage.runtime;

import java.util.Deque;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import com.goodcontent.seasonalfoliage.catalogue.SeasonalCatalogue;
import com.goodcontent.seasonalfoliage.catalogue.SpeciesProfile;
import com.ferreusveritas.dynamictrees.block.branch.BranchBlock;
import com.ferreusveritas.dynamictrees.block.leaves.DynamicLeavesBlock;
import com.ferreusveritas.dynamictrees.event.SpeciesPostGenerationEvent;
import com.ferreusveritas.dynamictrees.worldgen.GenerationContext;
import com.ferreusveritas.dynamictrees.worldgen.JoCode;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.block.state.BlockState;

/** Exact worldgen writes of one JoCode, never foliage discovered on later chunk load. */
public final class GeneratedTreeWrites {
    // Unique positions are bounded by WorldGenRegion's writable chunks and the level's finite height.
    private static final GenerationScopes<Scope> SCOPES = new GenerationScopes<>();
    private static final class Scope {
        final GenerationContext context;
        final Set<BlockPos> writes = new HashSet<>();
        final Map<BlockPos, BlockState> firstStates = new HashMap<>();
        final Set<BlockPos> nestedWrites = new HashSet<>();
        Scope(GenerationContext context) { this.context = context; }
    }
    private GeneratedTreeWrites() {}

    public static void generate(JoCode code, GenerationContext context) {
        if (!(context.level() instanceof WorldGenRegion)) { code.generate(context); return; }
        SCOPES.run(new Scope(context), () -> code.generate(context));
    }
    private static Scope owner(WorldGenRegion region) {
        Deque<Scope> scopes = SCOPES.current();
        if (scopes != null) for (Scope scope : scopes) if (scope.context.level() == region) return scope;
        return null;
    }
    public static boolean active(WorldGenRegion region) { return owner(region) != null; }
    public static void beforeWrite(WorldGenRegion region, BlockPos pos, BlockState previous) {
        Scope scope = owner(region);
        if (scope != null) scope.firstStates.putIfAbsent(pos.immutable(), previous);
    }
    public static void wrote(WorldGenRegion region, BlockPos pos, BlockState state, boolean success) {
        if (!success) return;
        var stack = SCOPES.current();
        if (stack == null) return;
        Scope scope = null;
        BlockPos key = pos.immutable();
        for (Scope candidate : stack) {
            if (candidate.context.level() != region) continue;
            if (scope == null) scope = candidate;
            else {
                // An outer write cannot reclaim a cell touched by nested generation,
                // even when the outer scope observed its original non-tree state.
                candidate.writes.remove(key);
                candidate.nestedWrites.add(key);
            }
        }
        if (scope == null || scope.nestedWrites.contains(key)) return;
        BlockState original = scope.firstStates.get(pos);
        // Rewriting older native leaves OR branches does not create this tree's own cell/support.
        if (original != null && !(original.getBlock() instanceof DynamicLeavesBlock)
                && !(original.getBlock() instanceof BranchBlock))
            scope.writes.add(pos.immutable());
    }
    public static void afterGeneration(SpeciesPostGenerationEvent event) {
        if (!(event.getLevel() instanceof WorldGenRegion region)) return;
        Scope scope = owner(region);
        if (scope == null || scope.context.species() != event.getSpecies()
                || !scope.context.rootPos().equals(event.getRootPos())
                || event.getSpecies().getRegistryName() == null) return;
        SpeciesProfile profile = SeasonalCatalogue.profile(event.getSpecies().getRegistryName());
        if (profile == null || profile.habit() != SpeciesProfile.Habit.TEMPERATE
                && profile.habit() != SpeciesProfile.Habit.TROPICAL) return;
        // The scope includes alternate postGeneration feature writes. Never infer leaves by
        // walking a neighboring mature tree merely because its canopy touches this one.
        GenerationCanopyData.stage(region, event.getRootPos().immutable(), event.getSpecies(), scope.writes);
    }
}
