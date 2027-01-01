package com.goodcontent.seasonalfoliage.runtime;

import com.ferreusveritas.dynamictrees.block.branch.BranchBlock;
import com.ferreusveritas.dynamictrees.block.rooty.RootyBlock;
import com.ferreusveritas.dynamictrees.init.DTConfigs;
import com.goodcontent.seasonalfoliage.catalogue.SeasonalCatalogue;
import com.goodcontent.seasonalfoliage.catalogue.SpeciesProfile;
import com.goodcontent.seasonalfoliage.scheduler.MissedGrowth;
import com.goodcontent.seasonalfoliage.scheduler.MissedGrowth.Window;
import com.goodcontent.seasonalfoliage.scheduler.SeasonClock;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.*;
import net.minecraftforge.event.level.ChunkDataEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Opt-in juvenile growth. The immutable saved snapshot belongs to the same chunk
 * as the woody structure, never a second independently saved world ledger. */
public final class ReturnGrowth {
    static final String KEY = "seasonal_foliage:return_growth_v1";
    private static final int MAX_ROOTS = 16, MAX_BRANCHES = 24;
    private static final Set<String> SUPPORTED = Set.of("oak", "birch", "cherry", "acacia", "apple_oak");
    private static final Map<ChunkAccess, List<Receipt>> DATA = Collections.synchronizedMap(new WeakHashMap<>());
    private record Candidate(LevelChunk chunk, Receipt receipt, double priority) {}
    private static Candidate ready;
    private static long admitted, charged, deferred, failed, exhausted;
    public record Counts(long admitted, long charged, long deferred, long failed, long exhausted) {}
    public static Counts counts() { return new Counts(admitted, charged, deferred, failed, exhausted); }
    private ReturnGrowth() {}

    private record Receipt(BlockPos root, ResourceLocation species, long incarnation, Window last,
                           long seed, int cursor, int count) {
        CompoundTag save() {
            var tag = new CompoundTag();
            tag.putString("dimension", "minecraft:overworld"); tag.putString("species", species.toString());
            tag.putLong("root", root.asLong()); tag.putLong("identity", incarnation);
            tag.putLong("tick", last.tick()); tag.putInt("season", last.season()); tag.putInt("period", last.period());
            tag.putInt("speed", last.speed()); tag.putInt("fold", last.folding()); tag.putDouble("rate", last.multiplier());
            tag.putLong("seed", seed); tag.putInt("cursor", cursor); tag.putInt("count", count);
            return tag;
        }
        Receipt charge() { return new Receipt(root, species, incarnation, last, seed, cursor + 1, count); }
    }
    private static ChunkAccess carrier(ChunkAccess chunk) {
        return chunk instanceof ImposterProtoChunk wrapper ? wrapper.getWrapped() : chunk;
    }
    public static void transfer(ChunkAccess from, LevelChunk to) {
        var receipts = DATA.get(carrier(from));
        if (receipts != null) DATA.put(to, receipts);
    }
    @SubscribeEvent public static void save(ChunkDataEvent.Save event) {
        var rows = new ListTag();
        for (var r : DATA.getOrDefault(carrier(event.getChunk()), List.of())) if (r.last != null) rows.add(r.save());
        if (rows.isEmpty()) event.getData().remove(KEY); else event.getData().put(KEY, rows);
    }
    @SubscribeEvent public static void load(ChunkDataEvent.Load event) {
        var rows = event.getData().getList(KEY, Tag.TAG_COMPOUND);
        var chunk = carrier(event.getChunk());
        DATA.remove(chunk);
        if (rows.isEmpty() || rows.size() > MAX_ROOTS) return;
        var receipts = new ArrayList<Receipt>();
        var seen = new HashSet<BlockPos>();
        for (int i = 0; i < rows.size(); i++) {
            var t = rows.getCompound(i);
            var species = ResourceLocation.tryParse(t.getString("species"));
            var root = BlockPos.of(t.getLong("root"));
            int cursor = t.getInt("cursor"), count = t.getInt("count");
            if (!"minecraft:overworld".equals(t.getString("dimension")) || !supported(species) || !seen.add(root)
                    || !interior(root, 4) || !chunk.getPos().equals(new net.minecraft.world.level.ChunkPos(root))
                    || chunk.isOutsideBuildHeight(root) || cursor < 0 || cursor > count || count > MissedGrowth.MAX_WORK
                    || !t.contains("identity", 4) || !t.contains("seed", 4) || !t.contains("tick", 4)
                    || !t.contains("cursor", 3) || !t.contains("count", 3) || !t.contains("root", 4)
                    || !t.contains("season", 3) || !t.contains("period", 3) || !t.contains("speed", 3)
                    || !t.contains("fold", 3) || !t.contains("rate", 6)) return;
            var last = new Window(t.getLong("tick"), t.getInt("season"), t.getInt("period"), t.getInt("speed"),
                    t.getInt("fold"), t.getDouble("rate"));
            receipts.add(new Receipt(root, species, t.getLong("identity"), last, t.getLong("seed"), cursor, count));
        }
        DATA.put(chunk, List.copyOf(receipts));
    }
    private static boolean supported(ResourceLocation id) {
        return id != null && id.getNamespace().equals("dynamictrees") && SUPPORTED.contains(id.getPath());
    }
    // The pack disables visual seasons on fruit trees. Only apple oak has
    // a tested structural path; do not turn on foliage work for the orchard.
    static boolean nativeApple(SpeciesProfile profile) {
        return profile != null && profile.habit() == SpeciesProfile.Habit.UNCHANGED
                && profile.speciesId().getNamespace().equals("dynamictrees")
                && profile.speciesId().getPath().equals("apple_oak");
    }
    private static boolean interior(BlockPos pos, int margin) {
        int x = pos.getX() & 15, z = pos.getZ() & 15;
        return x >= margin && x < 16 - margin && z >= margin && z < 16 - margin;
    }
    static void observe(ServerLevel level, LevelChunk chunk, BlockPos root, ResourceLocation species) {
        if (level.dimension() != Level.OVERWORLD || !interior(root, 4) || !supported(species)
                || SeasonalRuntimeConfig.returnLimit() == 0) return;
        var rows = DATA.getOrDefault(chunk, List.of());
        if (rows.size() >= MAX_ROOTS || rows.stream().anyMatch(r -> r.root.equals(root))) return;
        var next = new ArrayList<>(rows);
        next.add(new Receipt(root.immutable(), species, UUID.randomUUID().getLeastSignificantBits(), null, 0, 0, 0));
        DATA.put(chunk, List.copyOf(next));
    }
    static void invalidate(ServerLevel level, BlockPos pos, boolean branch) {
        if (!level.getServer().isSameThread() || DATA.isEmpty()) return;
        var chunk = GenerationCanopyData.publishedChunk(level, pos);
        if (chunk == null) return;
        var rows = DATA.get(chunk);
        if (rows == null) return;
        // A removed root has an exact identity. A severed branch can disconnect
        // the path to its root, so invalidate potentially affected wood conservatively.
        var kept = rows.stream().filter(r -> branch ? !r.root.closerThan(pos, MAX_BRANCHES + 1) : !r.root.equals(pos)).toList();
        if (kept.size() == rows.size()) return;
        if (kept.isEmpty()) DATA.remove(chunk); else DATA.put(chunk, kept);
        chunk.setUnsaved(true);
    }
    /** Only a real tickChunk advances the watermark. Never credit an unknown season,
     * paused simulation, first observation, altered rate or calendar discontinuity. */
    public static void simulated(ServerLevel level, LevelChunk chunk, int speed) {
        if (level.dimension() != Level.OVERWORLD) return;
        var rows = DATA.get(chunk);
        if (rows == null) return;
        int limit = SeasonalRuntimeConfig.returnLimit();
        var clock = SeasonClock.read(level);
        if (limit == 0 || clock == null || speed <= 0) { DATA.remove(chunk); chunk.setUnsaved(true); return; }
        var now = new Window(level.getGameTime(), clock.cycleTick(), clock.cycleDuration(), speed,
                DTConfigs.TREE_GROWTH_FOLDING.get(), DTConfigs.TREE_GROWTH_MULTIPLIER.get());
        var next = new ArrayList<Receipt>(rows.size());
        for (var r : rows) {
            var profile = SeasonalCatalogue.profile(r.species);
            boolean orchard = nativeApple(profile);
            if (profile == null || !orchard && profile.habit() != SpeciesProfile.Habit.TEMPERATE
                    && profile.habit() != SpeciesProfile.Habit.TROPICAL) continue;
            Window local = now;
            if (profile.habit() == SpeciesProfile.Habit.TROPICAL) {
                int phase = (now.season() + now.period() / 4) % now.period();
                local = new Window(now.tick(), phase, now.period(), speed, now.folding(), now.multiplier());
            }
            if (local.equals(r.last)) { next.add(r); continue; }
            long seed = r.seed;
            int cursor = r.cursor, count = r.count;
            double start = orchard ? 0 : profile.leafOutStart() + profile.leafOutDuration();
            double end = orchard ? 12 : profile.shedStart();
            double phase = local.season() * 12.0 / local.period();
            boolean continuity = r.last != null && (cursor < count ? r.last.canResume(local) : r.last.compatible(local));
            if (!continuity || phase < start || phase >= end) {
                cursor = count = 0;
            } else if (cursor == count && local.tick() > r.last.tick() + 1) {
                count = MissedGrowth.opportunities(r.last, local, r.incarnation, limit, start, end);
                seed = MissedGrowth.seed(r.incarnation, r.last.tick(), local.tick());
                cursor = 0;
                if (count > 0) admitted++;
            }
            var updated = new Receipt(r.root, r.species, r.incarnation, local, seed, cursor, count);
            next.add(updated);
            if (cursor < count) {
                // A rotating priority prevents a missing neighbor on the first root
                // from pinning every other root. Keep one reference for this tick only.
                double p = SeasonClock.fraction(r.incarnation, r.root.asLong(), local.tick());
                if (ready != null) exhausted++;
                if (ready == null || p < ready.priority) ready = new Candidate(chunk, updated, p);
            }
        }
        if (next.isEmpty()) DATA.remove(chunk); else DATA.put(chunk, List.copyOf(next));
        chunk.setUnsaved(true);
    }
    static void finishTick(int spareInspections, int spareMutations) {
        var job = ready; ready = null;
        if (job == null) return;
        if (spareInspections < 512 || spareMutations < 32) { exhausted++; return; }
        var chunk = job.chunk;
        var r = job.receipt;
        var rows = DATA.getOrDefault(chunk, List.of());
        int index = rows.indexOf(r);
        if (index < 0 || !(chunk.getLevel() instanceof ServerLevel level) || r.last.tick() != level.getGameTime()) return;
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
            int cx = chunk.getPos().x + x, cz = chunk.getPos().z + z;
            var published = GenerationCanopyData.publishedChunk(level, cx, cz);
            if (published == null || level.getChunkSource().getChunkNow(cx, cz) != published
                    || (x == 0 && z == 0 && published != chunk)) { deferred++; return; }
        }
        var root = r.root;
        var state = chunk.getBlockState(root);
        var next = new ArrayList<>(rows);
        if (state.getBlock() instanceof RootyBlock soil && soil.getTrunkDirection(level, root) == Direction.UP
                && chunk.getBlockState(root.above()).getBlock() instanceof BranchBlock trunk) {
            var species = soil.getSpecies(state, level, root);
            int fertility = soil.getFertility(state, level, root);
            var profile = SeasonalCatalogue.profile(r.species);
            if (profile != null && species != null && r.species.equals(species.getRegistryName()) && trunk.getFamily() == species.getFamily()
                    && fertility > 0 && !SeasonalRuntime.dormantRoot(level, root, state, soil)
                    && (profile.habit() != SpeciesProfile.Habit.TROPICAL
                        || sereneseasons.api.season.SeasonHelper.usesTropicalSeasons(level.getBiome(root)))
                    && boundedWood(chunk, root, trunk)) {
                double rate = species.getGrowthRate(level, root) * r.last.folding() * r.last.multiplier();
                // Birch's folded 1.25 rate can send two growth signals in one call.
                // Never split a native call or charge it against a one-signal budget.
                if (rate > 0 && rate <= 2) {
                    if (rate > 1 && (spareInspections < 1024 || spareMutations < 64)) { exhausted++; return; }
                    next.set(index, r.charge()); DATA.put(chunk, List.copyOf(next)); chunk.setUnsaved(true); charged++;
                    species.grow(level, soil, root, fertility, trunk, root.above(), RandomSource.create(r.seed + r.cursor), true);
                    return;
                }
            }
        }
        failed++; next.remove(index);
        if (next.isEmpty()) DATA.remove(chunk); else DATA.put(chunk, List.copyOf(next));
        chunk.setUnsaved(true);
    }
    /** Bound the entire connected wood, not just the first straight trunk. Do not
     * follow a graft, second trunk, oversized crown or a branch across a border. */
    private static boolean boundedWood(LevelChunk chunk, BlockPos root, BranchBlock trunk) {
        var seen = new HashSet<BlockPos>();
        var todo = new ArrayDeque<BlockPos>();
        todo.add(root.above());
        while (!todo.isEmpty()) {
            var pos = todo.removeFirst();
            if (!seen.add(pos)) continue;
            if (!interior(pos, 3) || seen.size() > MAX_BRANCHES || pos.getY() <= root.getY()) return false;
            var state = chunk.getBlockState(pos);
            var branch = (BranchBlock) state.getBlock();
            if (branch.getFamily() != trunk.getFamily() || branch.getRadius(state) > 4) return false;
            for (var dir : Direction.values()) {
                var adjacent = pos.relative(dir);
                var block = chunk.getBlockState(adjacent).getBlock();
                if (block instanceof RootyBlock && !adjacent.equals(root)) return false;
                if (block instanceof BranchBlock && !seen.contains(adjacent)) todo.addLast(adjacent);
            }
        }
        return true;
    }
}
