package com.goodcontent.seasonalfoliage.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;

/** Remove vine attachments lost with a seasonal leaf, not all vines near the tree. */
final class CanopyVines {
    private static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    // The pinned addon generates at most 20 vanilla segments. Longer player-grown
    // columns keep the leaf attachment if a complete bounded plan cannot be made.

    record Edit(BlockPos pos, BlockState state) {}
    record Plan(List<Edit> edits, boolean complete) {
        private static Plan incomplete() { return new Plan(List.of(), false); }
    }

    private CanopyVines() {}

    private static boolean hasHangingVines(ResourceLocation species) {
        if (species == null) return false;
        if (species.getNamespace().equals("dtru")) {
            return switch (species.getPath()) {
                case "kapok", "cypress", "mega_cypress" -> true;
                default -> false;
            };
        }
        return species.getNamespace().equals("dtnatures_spirit")
                && switch (species.getPath()) {
                    case "willow", "blue_wisteria", "pink_wisteria", "purple_wisteria", "white_wisteria" -> true;
                    default -> false;
                };
    }

    private static boolean hangingBlock(ResourceLocation species, ResourceLocation block) {
        if (block == null) return false;
        if (species.getNamespace().equals("dtru")) {
            String vine = species.getPath().equals("kapok") ? "kapok_vines" : "spanish_moss";
            return block.getNamespace().equals("regions_unexplored")
                    && (block.getPath().equals(vine) || block.getPath().equals(vine + "_plant"));
        }
        return block.getNamespace().equals("natures_spirit")
                && (block.getPath().equals(species.getPath() + "_vines")
                    || block.getPath().equals(species.getPath() + "_vines_plant"));
    }

    /** Plan before removing the leaf; null reads are unknown and never count as air. */
    static List<Edit> plan(ResourceLocation species, BlockPos leaf, Function<BlockPos, BlockState> read) {
        return detailedPlan(species, leaf, read).edits();
    }

    static List<Edit> plan(ResourceLocation species, BlockPos leaf, Function<BlockPos, BlockState> read,
                           Function<BlockState, ResourceLocation> blockId) {
        return detailedPlan(species, leaf, read, blockId).edits();
    }

    static Plan detailedPlan(ResourceLocation species, BlockPos leaf, Function<BlockPos, BlockState> read) {
        return detailedPlan(species, leaf, read, state -> ForgeRegistries.BLOCKS.getKey(state.getBlock()));
    }

    static Plan detailedPlan(ResourceLocation species, BlockPos leaf, Function<BlockPos, BlockState> read,
                             Function<BlockState, ResourceLocation> blockId) {
        return detailedPlan(species, leaf, read, blockId, pos -> true);
    }

    /** At promotion only local faces are ours to edit. An out-of-chunk side is not
     * an incomplete local column, and must not veto every edge leaf's removal. */
    static Plan publicationPlan(ResourceLocation species, BlockPos leaf, Function<BlockPos, BlockState> read,
                                java.util.function.Predicate<BlockPos> local) {
        return detailedPlan(species, leaf, read, state -> ForgeRegistries.BLOCKS.getKey(state.getBlock()), local);
    }

    private static Plan detailedPlan(ResourceLocation species, BlockPos leaf, Function<BlockPos, BlockState> read,
                                     Function<BlockState, ResourceLocation> blockId,
                                     java.util.function.Predicate<BlockPos> local) {
        List<Edit> edits = new ArrayList<>();
        var staged = new java.util.HashMap<BlockPos, BlockState>();
        staged.put(leaf, Blocks.AIR.defaultBlockState());
        Function<BlockPos, BlockState> plannedRead = pos -> staged.containsKey(pos) ? staged.get(pos) : read.apply(pos);
        BlockPos below = leaf.below();
        BlockState first = read.apply(below);
        if (first == null) return Plan.incomplete();
        if (first.is(Blocks.VINE) && first.getValue(VineBlock.UP)) {
            BlockState next = withoutFace(first, Direction.UP);
            edits.add(new Edit(below, next));
            staged.put(below, next);
        } else if (hasHangingVines(species) && hangingBlock(species, blockId.apply(first))) {
            var column = VineColumn.<Edit>walk(depth -> {
                BlockPos pos = below.below(depth);
                BlockState state = depth == 0 ? first : read.apply(pos);
                if (state == null) return new VineColumn.Step<>(VineColumn.Admission.UNKNOWN, null);
                if (!hangingBlock(species, blockId.apply(state))) return new VineColumn.Step<>(VineColumn.Admission.END, null);
                return new VineColumn.Step<>(VineColumn.Admission.EDIT, new Edit(pos, Blocks.AIR.defaultBlockState()));
            });
            if (!column.complete()) return Plan.incomplete();
            edits.addAll(column.edits());
            column.edits().forEach(edit -> staged.put(edit.pos(), edit.state()));
        }
        for (Direction side : SIDES) {
            BlockPos pos = leaf.relative(side);
            if (!local.test(pos)) continue;
            Direction face = side.getOpposite();
            BlockState state = plannedRead.apply(pos);
            if (state == null) return Plan.incomplete();
            if (!hasFace(state, face)) continue;
            BlockState above = plannedRead.apply(pos.above());
            if (above == null) return Plan.incomplete();
            if (hasFace(above, face)) continue;
            // The first cell loses the leaf-facing side. Descendants only lose the
            // inherited side if they have no separate block next to that face.
            var column = VineColumn.<Edit>walk(depth -> {
                BlockPos cell = pos.below(depth);
                BlockState vine = depth == 0 ? state : plannedRead.apply(cell);
                if (vine == null) return new VineColumn.Step<>(VineColumn.Admission.UNKNOWN, null);
                if (!hasFace(vine, face)) return new VineColumn.Step<>(VineColumn.Admission.END, null);
                if (depth > 0) {
                    BlockPos supportPos = cell.relative(face);
                    BlockState support = plannedRead.apply(supportPos);
                    if (support == null || support.getBlock().hasDynamicShape())
                        return new VineColumn.Step<>(VineColumn.Admission.UNKNOWN, null);
                    try {
                        if (net.minecraft.world.level.block.MultifaceBlock.canAttachTo(
                                net.minecraft.world.level.EmptyBlockGetter.INSTANCE, face, supportPos, support))
                            return new VineColumn.Step<>(VineColumn.Admission.END, null);
                    } catch (RuntimeException unsafeShape) { return new VineColumn.Step<>(VineColumn.Admission.UNKNOWN, null); }
                }
                return new VineColumn.Step<>(VineColumn.Admission.EDIT, new Edit(cell, withoutFace(vine, face)));
            });
            if (!column.complete()) return Plan.incomplete();
            edits.addAll(column.edits());
            column.edits().forEach(edit -> staged.put(edit.pos(), edit.state()));
        }
        return new Plan(List.copyOf(edits), true);
    }

    private static boolean hasFace(BlockState state, Direction face) {
        return state != null && state.is(Blocks.VINE) && state.getValue(VineBlock.getPropertyForFace(face));
    }

    private static BlockState withoutFace(BlockState state, Direction face) {
        BlockState remaining = state.setValue(VineBlock.getPropertyForFace(face), false);
        return VineBlock.PROPERTY_BY_DIRECTION.values().stream().anyMatch(remaining::getValue)
                ? remaining : Blocks.AIR.defaultBlockState();
    }
}
