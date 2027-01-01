package com.goodcontent.seasonalfoliage.runtime;

import com.goodcontent.seasonalfoliage.catalogue.SeasonalCatalogue;
import com.goodcontent.seasonalfoliage.catalogue.SpeciesProfile;
import com.goodcontent.seasonalfoliage.network.SeasonalNetwork;
import com.goodcontent.seasonalfoliage.scheduler.SeasonClock;
import com.ferreusveritas.dynamictrees.block.branch.BranchBlock;
import com.ferreusveritas.dynamictrees.block.leaves.DynamicLeavesBlock;
import com.ferreusveritas.dynamictrees.block.leaves.LeavesProperties;
import com.ferreusveritas.dynamictrees.block.rooty.RootyBlock;
import com.ferreusveritas.dynamictrees.event.SpeciesPostGenerationEvent;
import com.ferreusveritas.dynamictrees.tree.species.Species;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import sereneseasons.api.season.SeasonHelper;

import java.util.*;

import static com.goodcontent.seasonalfoliage.runtime.GenerationCanopyData.publishedChunk;

/** Loaded roots only. The world blocks and the current calendar are the entire save format. */
public final class SeasonalRuntime {
    private SeasonalRuntime() {}
    private static final Direction[] SIDES = Direction.values();
    private static final Map<ServerLevel, Work> LEVELS = new IdentityHashMap<>();
    private static int mutations, inspections, rotation;
    private static int mutationLimit = 64, inspectionLimit = 2048;
    private static boolean planting;
    public record BudgetSnapshot(int mutations, int inspections, int mutationLimit, int inspectionLimit,
                                 int rootBacklog, int chunkBacklog) {}
    private static volatile BudgetSnapshot budget = new BudgetSnapshot(0, 0, 64, 2048, 0, 0);
    public static BudgetSnapshot budgetSnapshot() { return budget; }
    public record RuntimeSnapshot(boolean tracked, boolean queued, int rootBacklog, int chunkBacklog) {}
    public static RuntimeSnapshot inspectSnapshot(ServerLevel level, BlockPos root) {
        Work work = LEVELS.get(level);
        if (work == null) return new RuntimeSnapshot(false, false, 0, 0);
        return new RuntimeSnapshot(work.roots.contains(root), work.pending.contains(root)
                || work.active != null && work.active.root.equals(root), work.backlog(), work.scans.size());
    }
    public static void register() {
        SeasonalRuntimeConfig.register();
        MinecraftForge.EVENT_BUS.register(SeasonalRuntime.class);
        MinecraftForge.EVENT_BUS.register(GenerationCanopyData.class);
        MinecraftForge.EVENT_BUS.register(ReturnGrowth.class);
    }
    @SubscribeEvent public static void onGenerated(SpeciesPostGenerationEvent event) {
        GeneratedTreeWrites.afterGeneration(event);
    }
    @SubscribeEvent public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        GenerationCanopyData.admit(level, chunk);
        if (SeasonClock.read(level) == null) return;
        Work work = work(level);
        work.scans.put(chunk.getPos(), 0);
        // A Load event precedes FULL publication. Wake deferred roots only from scan().
    }
    @SubscribeEvent public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Work work = LEVELS.get(level);
        if (work == null) return;
        ChunkPos chunk = event.getChunk().getPos();
        work.scans.remove(chunk);
        Set<BlockPos> roots = work.byChunk.remove(chunk);
        if (roots != null) {
            for (BlockPos pos : roots) work.forget(pos);
            work.waiting.values().removeIf(set -> { set.removeAll(roots); return set.isEmpty(); });
        }
        if (work.active != null && work.active.chunks.contains(chunk)) work.restart();
    }
    @SubscribeEvent public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) LEVELS.remove(level);
    }
    @SubscribeEvent public static void onRootPlaced(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getPlacedBlock().getBlock() instanceof RootyBlock)
            ensureTracked(level, event.getPos());
    }
    public static void onRootReplaced(ServerLevel level, BlockPos root) {
        ReturnGrowth.invalidate(level, root, false);
        Work work = LEVELS.get(level);
        if (work == null) return;
        work.forget(root);
        var positions = work.byChunk.get(new ChunkPos(root));
        if (positions != null) positions.remove(root);
    }
    public static void onBranchReplaced(ServerLevel level, BlockPos branch) {
        ReturnGrowth.invalidate(level, branch, true);
        Work work = LEVELS.get(level);
        if (work != null && work.active != null && work.active.seen.contains(branch)) work.restart();
    }
    @SubscribeEvent public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        // The login datapack sync owns the profile publication.
        if (event.getEntity() instanceof ServerPlayer p) SeasonalNetwork.sendDayUpdate(p, SeasonClock.read(p.serverLevel()));
    }
    @SubscribeEvent public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) SeasonalNetwork.sendCalendar(p, SeasonClock.read(p.serverLevel()));
    }
    private static Work work(ServerLevel level) { return LEVELS.computeIfAbsent(level, ignored -> new Work()); }
    private static SpeciesProfile eligible(ServerLevel level, BlockPos pos, Species species) {
        if (species == null) return null;
        var profile = SeasonalCatalogue.profile(species.getRegistryName());
        if (profile == null) return null;
        return switch (profile.habit()) {
            case TEMPERATE -> profile;
            case TROPICAL -> SeasonHelper.usesTropicalSeasons(level.getBiome(pos)) ? profile : null;
            default -> null;
        };
    }
    private static double local(SeasonClock.Reading clock, SpeciesProfile profile) {
        return profile.habit() == SpeciesProfile.Habit.TROPICAL ? SeasonClock.tropical(clock, 0).phase() : clock.phase();
    }
    private record LivingRoot(Species species, BlockPos trunk, BlockPos unavailable) {}
    private static LivingRoot readRoot(ServerLevel level, BlockPos root, RootyBlock block) {
        var rootChunk = publishedChunk(level,root);
        if (rootChunk == null || level.getChunkSource().getChunkNow(root.getX() >> 4,root.getZ() >> 4) != rootChunk)
            return new LivingRoot(null,null,root);
        BlockPos trunk = root.relative(block.getTrunkDirection(level,root));
        var trunkChunk = publishedChunk(level,trunk);
        if (trunkChunk == null || level.getChunkSource().getChunkNow(trunk.getX() >> 4,trunk.getZ() >> 4) != trunkChunk)
            return new LivingRoot(null,trunk,trunk);
        if (!(trunkChunk.getBlockState(trunk).getBlock() instanceof BranchBlock wood)) return new LivingRoot(null,trunk,null);
        Species species = block.getSpecies(rootChunk.getBlockState(root),level,root);
        return new LivingRoot(species != null && species.getFamily() == wood.getFamily() ? species : null,trunk,null);
    }
    private static Species living(ServerLevel level, BlockPos root, RootyBlock block) { return readRoot(level,root,block).species(); }
    /** Native updates discover new trunks but must not requeue a known canopy. */
    public static void discoverRoot(ServerLevel level, BlockPos root) {
        Work work = LEVELS.get(level);
        if (work != null && !work.roots.contains(root)) ensureTracked(level, root);
    }
    public static boolean ensureTracked(ServerLevel level, BlockPos root) {
        LevelChunk chunk = publishedChunk(level, root);
        if (chunk == null || SeasonClock.read(level) == null || !(chunk.getBlockState(root).getBlock() instanceof RootyBlock block)) return false;
        if (trackableProfile(level, chunk, root, living(level, root, block)) == null) return false;
        Work work = work(level);
        work.track(root);
        work.pending.add(root.immutable());
        return true;
    }
    private static SpeciesProfile trackableProfile(ServerLevel level, LevelChunk chunk, BlockPos root, Species species) {
        var profile = eligible(level, root, species);
        if (profile == null && species != null && ReturnGrowth.nativeApple(SeasonalCatalogue.profile(species.getRegistryName())))
            ReturnGrowth.observe(level, chunk, root, species.getRegistryName());
        return profile; // A structural receipt alone never enrolls a canopy.
    }
    public static boolean dormantRoot(ServerLevel level, BlockPos root, BlockState state, RootyBlock block) {
        var clock = SeasonClock.read(level);
        if (clock == null || publishedChunk(level, root) == null) return false;
        var profile = eligible(level, root, living(level, root, block));
        if (profile == null) return false;
        work(level).track(root);
        double phase = local(clock, profile);
        return phase >= profile.shedStart() || phase < profile.leafOutStart() + profile.leafOutDuration();
    }
    /** Native propagation must not bypass dormancy. Never block unrelated evergreen leaves. */
    public static boolean suppressLeafGrowth(LevelAccessor accessor, BlockPos pos, LeavesProperties properties) {
        if (!(accessor instanceof ServerLevel level) || !level.getServer().isSameThread() || planting) return false;
        var clock = SeasonClock.read(level);
        if (clock == null) return false;
        Work work = work(level);
        if (work.revision != SeasonalCatalogue.revision()) work.reload();
        var profile = work.leaves.get(properties);
        if (profile == null || profile.habit() == SpeciesProfile.Habit.TROPICAL
                && !SeasonHelper.usesTropicalSeasons(level.getBiome(pos))) return false;
        double phase = local(clock, profile);
        return phase >= profile.shedStart() || phase < profile.leafOutStart() + profile.leafOutDuration();
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        mutationLimit = SeasonalRuntimeConfig.maxMutations(); inspectionLimit = SeasonalRuntimeConfig.maxInspections();
        mutations = inspections = 0;
        List<ServerLevel> levels = new ArrayList<>(LEVELS.keySet());
        int roots = 0, chunks = 0;
        for (int i = 0; i < levels.size(); i++) {
            var level = levels.get(Math.floorMod(rotation + i, levels.size()));
            var clock = SeasonClock.read(level);
            if (clock == null) { LEVELS.remove(level); continue; }
            var work = LEVELS.get(level);
            work.tick(level, clock);
            roots += work.backlog(); chunks += work.scans.size();
        }
        rotation++;
        budget = new BudgetSnapshot(mutations, inspections, mutationLimit, inspectionLimit, roots, chunks);
        ReturnGrowth.finishTick(inspectionLimit - inspections, mutationLimit - mutations);
    }
    private static final class Work {
        final Map<ChunkPos,Integer> scans = new LinkedHashMap<>();
        final Map<ChunkPos,Set<BlockPos>> byChunk = new HashMap<>();
        final Map<ChunkPos,Set<BlockPos>> waiting = new LinkedHashMap<>();
        final Set<BlockPos> roots = new LinkedHashSet<>(), pending = new LinkedHashSet<>();
        final Map<LeavesProperties,SpeciesProfile> leaves = new IdentityHashMap<>();
        final Map<BlockPos,SpeciesProfile> profiles = new HashMap<>();
        final Set<BlockPos> oversized = new HashSet<>();
        final Map<SpeciesProfile,Boolean> refreshProfiles = new HashMap<>();
        SeasonClock.Reading previous, refreshFrom;
        int refreshRemaining;
        long revision = -1;
        int day = -1;
        Crown active;
        int backlog() { return pending.size() + (active == null ? 0 : 1) + refreshRemaining; }
        void track(BlockPos pos) {
            BlockPos key = pos.immutable();
            if (!roots.add(key)) return;
            byChunk.computeIfAbsent(new ChunkPos(key), ignored -> new HashSet<>()).add(key);
            pending.add(key);
        }
        void forget(BlockPos root) {
            roots.remove(root); pending.remove(root); profiles.remove(root); oversized.remove(root);
            if (active != null && active.root.equals(root)) active = null;
        }
        void restart() { if (active != null) { pending.add(active.root); active = null; } }
        void reload() {
            revision = SeasonalCatalogue.revision();
            leaves.clear();
            for (var profile : SeasonalCatalogue.all().values()) {
                if (profile.habit() != SpeciesProfile.Habit.TEMPERATE && profile.habit() != SpeciesProfile.Habit.TROPICAL) continue;
                Species.REGISTRY.getOptional(profile.speciesId()).ifPresent(s -> leaves.put(s.getLeavesProperties(), profile));
            }
            restart(); day = -1; previous = null; profiles.clear(); oversized.clear();
        }
        void tick(ServerLevel level, SeasonClock.Reading clock) {
            if (revision != SeasonalCatalogue.revision()) reload();
            int now = clock.cycleTick() / clock.dayDuration();
            if (day != now) {
                day = now;
                for (var player : level.players()) SeasonalNetwork.sendDayUpdate(player, clock);
                restart();
                // A skipped/incomplete epoch needs a full bounded sweep rather than assuming
                // each root saw the immediately preceding day.
                refreshFrom = refreshRemaining == 0 ? previous : null;
                refreshProfiles.clear();
                refreshRemaining = roots.size();
                previous = clock;
            }
            // A resumed leaf/vine unit needs its full bounded planning slice before
            // scan or rollover takes budget. Rotation gives each level the first turn.
            if (active != null && (active.pathDeferred || active.frontier.isEmpty() && !active.remove.isEmpty())) {
                Crown resumed = active;
                if (!resumed.advance(level,this)) return;
                if (active == resumed) active = null;
            }
            refreshDay(clock);
            // A holder demoted below FULL can become accessible again without a new Load event.
            if (level.getGameTime() % 20 == 0) {
                int checks = Math.min(16, Math.min(waiting.size(), inspectionLimit - inspections));
                for (int i=0; i<checks; i++) {
                    var key = waiting.keySet().iterator().next();
                    var deferred = waiting.remove(key);
                    inspections++;
                    if (publishedChunk(level, key.x, key.z) != null) pending.addAll(deferred);
                    else waiting.put(key, deferred);
                }
            }
            scan(level);
            while (inspections < inspectionLimit && mutations < mutationLimit) {
                if (active == null) {
                    var it = pending.iterator();
                    if (!it.hasNext()) return;
                    BlockPos root = it.next(); it.remove(); inspections++;
                    if (!roots.contains(root) || oversized.contains(root)) continue;
                    var chunk = publishedChunk(level, root);
                    if (chunk == null) { defer(root,root); continue; }
                    if (!(chunk.getBlockState(root).getBlock() instanceof RootyBlock block)) { forget(root); continue; }
                    var living = readRoot(level,root,block);
                    if (living.unavailable() != null) { defer(root,living.unavailable()); continue; }
                    var profile = trackableProfile(level, chunk, root, living.species());
                    if (profile == null) { forget(root); continue; }
                    profiles.put(root,profile);
                    ReturnGrowth.observe(level, chunk, root, profile.speciesId());
                    active = new Crown(root,living.trunk(),living.species(),profile,local(clock,profile));
                }
                Crown job = active;
                if (!job.advance(level, this)) return;
                if (active == job) active = null;
            }
        }
        void defer(BlockPos root, BlockPos missing) {
            waiting.computeIfAbsent(new ChunkPos(missing), ignored -> new HashSet<>()).add(root);
        }
        void refreshDay(SeasonClock.Reading clock) {
            int end = Math.min(inspectionLimit / 4, inspectionLimit - inspections);
            refreshRemaining = Math.min(refreshRemaining, roots.size());
            for (int checked = 0; checked < end && refreshRemaining > 0; checked++, refreshRemaining--) {
                var iter = roots.iterator();
                BlockPos root = iter.next(); iter.remove(); roots.add(root);
                inspections++;
                var profile = profiles.get(root);
                if (refreshFrom == null || profile == null || refreshProfiles.computeIfAbsent(profile, p ->
                        CanopySeason.coverage(local(refreshFrom,p),p) != CanopySeason.coverage(local(clock,p),p))) pending.add(root);
            }
        }
        void scan(ServerLevel level) {
            int end = inspections + (inspectionLimit - inspections) / 2;
            // Visit each entry at most once this tick. Unpublished or partly scanned chunks
            // rotate to the tail rather than consuming the next tick's budget from the head.
            int remaining = scans.size();
            while (remaining-- > 0 && inspections < end) {
                var entry = CanopyWork.takeFirst(scans); var key = entry.getKey();
                LevelChunk chunk = publishedChunk(level, key.x, key.z);
                if (chunk == null) { inspections++; scans.put(key, entry.getValue()); continue; }
                Set<BlockPos> deferred = waiting.remove(key);
                if (deferred != null) pending.addAll(deferred);
                var sections = chunk.getSections(); int cursor = entry.getValue();
                while (cursor < sections.length * 4096 && inspections < end) {
                    int section = cursor >> 12;
                    var part = sections[section];
                    if ((cursor & 4095) == 0 && !part.getStates().maybeHas(s -> s.getBlock() instanceof RootyBlock)) {
                        inspections++; cursor += 4096; continue;
                    }
                    int x = cursor & 15, z = cursor >> 4 & 15, y = cursor >> 8 & 15;
                    if (part.getBlockState(x, y, z).getBlock() instanceof RootyBlock)
                        track(new BlockPos(key.getMinBlockX()+x, (level.getMinSection()+section)*16+y, key.getMinBlockZ()+z));
                    cursor++; inspections++;
                }
                if (cursor < sections.length * 4096) scans.put(key, cursor);
            }
        }
    }

    /** A single temporary traversal per level, never a saved leaf list. */
    private static final class Crown {
        final BlockPos root;
        final Species species;
        final SpeciesProfile profile;
        final double coverage;
        final boolean shedding;
        boolean checkSummer;
        final BlockPos trunk;
        final Set<BlockPos> seen = new HashSet<>();
        final Set<BlockPos> otherSupport = new HashSet<>();
        final CanopySupport support = new CanopySupport();
        boolean pathDeferred;
        boolean incomplete;
        final Set<ChunkPos> chunks = new HashSet<>();
        final Deque<BlockPos> frontier = new ArrayDeque<>(), remove = new ArrayDeque<>();
        int side;
        Crown(BlockPos root, BlockPos trunk, Species species, SpeciesProfile profile, double phase) {
            this.root = root; this.species = species; this.profile = profile;
            coverage = CanopySeason.coverage(phase, profile);
            shedding = phase >= profile.shedStart() || phase < profile.leafOutStart();
            this.trunk = trunk;
            checkSummer = phase >= 3 && !shedding;
            frontier.add(trunk); seen.add(trunk); chunks.add(new ChunkPos(trunk));
        }
        boolean advance(ServerLevel level, Work work) {
            pathDeferred = false;
            BlockPos checked = null;
            while (!frontier.isEmpty() && seen.size() <= 81920) {
                if (inspections + 8 > inspectionLimit || mutations >= mutationLimit) return false;
                BlockPos source = frontier.peek();
                LevelChunk src = publishedChunk(level, source);
                if (src == null) { waitFor(work, source); return true; }
                BlockState from = src.getBlockState(source);
                boolean branch = from.getBlock() instanceof BranchBlock wood && wood.getFamily() == species.getFamily();
                if (!shedding && !checkSummer && !branch && leaf(from) && !source.equals(checked)) {
                    // The BFS can span ticks. A picked bridge must not let a queued
                    // cluster seed more leaves, even if its neighbors still hydrate it.
                    BlockState[] child = {from};
                    var path = support.check(source, inspectionLimit - inspections - 8, inspectionLimit - 8,
                            (parent, toChild, wood) -> {
                                inspections++;
                                var parentChunk = publishedChunk(level, parent);
                                if (parentChunk == null) { waitFor(work, parent); return false; }
                                BlockState state = parentChunk.getBlockState(parent);
                                if (wood ? !(state.getBlock() instanceof BranchBlock b && b.getFamily() == species.getFamily())
                                         : !leaf(state)) return false;
                                if (!supportsLeaf(level, parent, state, child[0], toChild)) return false;
                                child[0] = state;
                                return true;
                            });
                    if (path == CanopySupport.Path.DEFER) { pathDeferred = true; return false; }
                    if (path == CanopySupport.Path.BROKEN) {
                        frontier.remove(); side = 0; inspections++; continue;
                    }
                    checked = source;
                }
                Direction direction = SIDES[side];
                BlockPos pos = source.relative(direction);
                if (++side == 6) { frontier.remove(); side = 0; }
                inspections++;
                if (!branch && !leaf(from) || seen.contains(pos) || level.isOutsideBuildHeight(pos)) continue;
                LevelChunk chunk = publishedChunk(level, pos);
                if (chunk == null) { waitFor(work, pos); continue; }
                if (src != chunk) chunks.add(chunk.getPos());
                BlockState state = chunk.getBlockState(pos);
                if (branch && state.getBlock() instanceof RootyBlock otherRoot && !pos.equals(root)
                        && pos.relative(otherRoot.getTrunkDirection(level,pos)).equals(source)) return true;
                if (state.getBlock() instanceof BranchBlock other) {
                    if (branch && other.getFamily() == species.getFamily() && connectedWood(level,source,from,pos,state,direction)) {
                        seen.add(pos); frontier.add(pos);
                    }
                    if (!branch && shedding && supportsLeaf(level,pos,state,from,direction.getOpposite())) otherSupport.add(pos);
                    continue;
                }
                boolean keep = CanopySeason.keep(root.asLong(), pos.asLong(), coverage);
                if (leaf(state)) {
                    // A populated summer crown needs no assistance from the calendar.
                    if (checkSummer) return true;
                    if (!supportsLeaf(level,source,from,state,direction)) continue;
                    seen.add(pos); frontier.add(pos);
                    support.link(pos, direction);
                    if (shedding) remove.addFirst(pos);
                } else if (!checkSummer && !shedding && keep && state.isAir() && state.getFluidState().isEmpty() && neighbors(level,work,pos)) {
                    var properties = species.getLeavesProperties();
                    var leaves = properties.getDynamicLeavesBlock().orElse(null);
                    if (leaves == null) continue;
                    int hydration = leaves.getHydrationLevelFromNeighbors(level, pos, properties);
                    if (hydration <= 0) continue;
                    BlockState proposed = properties.getDynamicLeavesState(hydration);
                    if (!leaf(proposed) || !supportsLeaf(level, source, from, proposed, direction)
                            || !leaves.hasAdequateLight(proposed, level, properties, pos)) continue;
                    mutations++;
                    planting = true;
                    try {
                        if (leaves.growLeavesIfLocationIsSuitable(level, properties, pos, hydration)) {
                            seen.add(pos); frontier.add(pos);
                            support.link(pos, direction);
                        }
                    } finally { planting = false; }
                }
            }
            if (!frontier.isEmpty()) {
                work.oversized.add(root);
                com.mojang.logging.LogUtils.getLogger().warn("Seasonal crown at {} exceeds the inspected ownership bound; deferring destructive work", root);
                return true;
            }
            if (incomplete) return true;
            for (var it = otherSupport.iterator(); it.hasNext();) {
                if (inspections >= inspectionLimit) return false;
                BlockPos support = it.next(); it.remove(); inspections++;
                if (!seen.contains(support)) return true;
            }
            if (checkSummer) {
                // A bare tree returning after a missed spring needs one native seeding pass.
                checkSummer = false;
                seen.clear(); seen.add(trunk); frontier.add(trunk);
                return false;
            }
            while (!remove.isEmpty()) {
                if (mutations >= mutationLimit || inspections + 16 > inspectionLimit) return false;
                var pos = remove.peek(); var chunk = publishedChunk(level, pos); inspections++;
                if (chunk == null) waitFor(work, pos);
                else if (leaf(chunk.getBlockState(pos)) && !support.retain(pos, support.selected(pos,
                        p -> CanopySeason.keep(root.asLong(), p.asLong(), coverage)))) {
                    var result = shed(level, chunk, pos, profile);
                    if (result.unavailable() != null) {
                        waitFor(work, result.unavailable());
                        return true; // Release this crown until the missing chunk is published.
                    }
                    if (result.retry()) return false;
                    inspections++;
                    if (leaf(chunk.getBlockState(pos))) support.retain(pos, true);
                }
                remove.remove();
            }
            return true;
        }
        boolean leaf(BlockState state) {
            return state.getBlock() instanceof DynamicLeavesBlock block && species.isValidLeafBlock(block);
        }
        void waitFor(Work work, BlockPos pos) {
            incomplete = true;
            work.defer(root,pos);
        }
        boolean neighbors(ServerLevel level, Work work, BlockPos pos) {
            for (Direction face : SIDES) {
                BlockPos adjacent = pos.relative(face); inspections++;
                if (publishedChunk(level, adjacent) == null) { waitFor(work, adjacent); return false; }
            }
            return true;
        }
    }
    private static boolean connectedWood(ServerLevel level, BlockPos source, BlockState from, BlockPos pos, BlockState state, Direction dir) {
        var first = (BranchBlock)from.getBlock();
        var second = (BranchBlock)state.getBlock();
        return second.getRadiusForConnection(state,level,pos,first,dir,first.getRadius(from)) > 0
                && first.getRadiusForConnection(from,level,source,second,dir.getOpposite(),second.getRadius(state)) > 0;
    }
    private static boolean supportsLeaf(ServerLevel level, BlockPos source, BlockState from, BlockState leaf, Direction toLeaf) {
        var child = ((DynamicLeavesBlock)leaf.getBlock()).getProperties(leaf);
        if (from.getBlock() instanceof BranchBlock branch)
            return branch.getHydrationCell(level,source,from,toLeaf.getOpposite(),child).getValueFromSide(toLeaf) > 0;
        var other = (DynamicLeavesBlock)from.getBlock();
        return other.getProperties(from).isCompatibleLeaves(child)
                && other.getHydrationCell(level,source,from,toLeaf.getOpposite(),child).getValueFromSide(toLeaf) > 0;
    }
    // A supported 20-block side vine takes two reads per inherited segment,
    // plus neighboring attachment probes. Reserve a complete leaf plan even at min=64.
    static int vineReadBudget(int inspectionsPerTick) { return inspectionsPerTick - 17; }

    private record ShedResult(boolean retry, BlockPos unavailable) {
        static final ShedResult DONE = new ShedResult(false, null);
        static final ShedResult RETRY = new ShedResult(true, null);
    }

    private static ShedResult shed(ServerLevel level, LevelChunk chunk, BlockPos pos, SpeciesProfile profile) {
        BlockPos above = pos.above(), below = pos.below();
        BlockState snow = chunk.getBlockState(above);
        boolean web = GenerationCanopyData.isNaturalCobweb(chunk.getBlockState(below));
        int reserve = CanopyWork.mutationReserve(snow.is(Blocks.SNOW), web);
        if (web) for (var face : SIDES) {
            inspections++;
            BlockPos neighbor = below.relative(face);
            if (publishedChunk(level, neighbor) == null) return new ShedResult(false, neighbor);
        }
        int fullLimit = vineReadBudget(inspectionLimit);
        int limit = Math.min(fullLimit, inspectionLimit - inspections);
        int[] reads = {0};
        BlockPos[] unavailable = {null};
        var plan = CanopyVines.detailedPlan(profile.speciesId(), pos, p -> {
            if (++reads[0] > limit) return null;
            inspections++;
            var nearby = publishedChunk(level, p);
            if (nearby == null) { unavailable[0] = p.immutable(); return null; }
            return nearby.getBlockState(p);
        });
        if (unavailable[0] != null) return new ShedResult(false, unavailable[0]);
        if (reads[0] > limit && limit < fullLimit) return ShedResult.RETRY;
        var vines = plan.edits();
        // Do not remove this attachment or trigger unbudgeted native cascade on a partial plan.
        if (!plan.complete() || reserve + vines.size() > mutationLimit) return ShedResult.DONE;
        if (mutations + reserve + vines.size() > mutationLimit) return ShedResult.RETRY;
        int flags = vines.isEmpty() ? 2 : 2 | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE;
        mutations++;
        if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), flags)) return ShedResult.DONE;
        for (var vine : vines) { mutations++; level.setBlock(vine.pos(), vine.state(), flags); }
        if (web && GenerationCanopyData.isNaturalCobweb(chunk.getBlockState(below))
                && !chunk.getBlockState(below).canSurvive(level, below)) {
            mutations++; level.setBlock(below, Blocks.AIR.defaultBlockState(), 2);
        }
        if (snow.is(Blocks.SNOW) && !snow.canSurvive(level, above)) {
            mutations++;
            if (level.setBlock(above, Blocks.AIR.defaultBlockState(), 3)) {
                BlockPos ground = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, above);
                if (ground.getY() < above.getY() && level.getBlockState(ground).isAir()
                        && level.getBiome(ground).value().shouldSnow(level, ground)) {
                    mutations++; level.setBlock(ground, snow, 3);
                }
            }
        }
        return ShedResult.DONE;
    }
}
