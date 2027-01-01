package com.goodcontent.seasonalfoliage.runtime;

import com.ferreusveritas.dynamictrees.block.branch.BranchBlock;
import com.ferreusveritas.dynamictrees.block.rooty.RootyBlock;
import com.ferreusveritas.dynamictrees.tree.species.Species;
import com.goodcontent.seasonalfoliage.BetterSeasonalTrees;
import com.goodcontent.seasonalfoliage.scheduler.SeasonClock;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.level.ChunkDataEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import sereneseasons.api.season.SeasonHelper;
import sereneseasons.season.SeasonHandler;

@GameTestHolder(BetterSeasonalTrees.MOD_ID)
@PrefixGameTestTemplate(false)
public final class OakReturnGameTests {
    private static final ResourceLocation OAK = ResourceLocation.parse("dynamictrees:oak");

    private static void summer(ServerLevel level) {
        var calendar = SeasonHandler.getSeasonSavedData(level);
        calendar.seasonCycleTicks = SeasonHelper.getSeasonState(level).getSubSeasonDuration() * 4;
        calendar.setDirty();
        SeasonHandler.sendSeasonUpdate(level);
    }
    private static void plant(GameTestHelper h, BlockPos root, ResourceLocation species) {
        var level = h.getLevel();
        level.setBlockAndUpdate(root, Blocks.DIRT.defaultBlockState());
        h.assertTrue(Species.REGISTRY.get(species).transitionToTree(level, root.above()), "Cannot plant " + species);
    }
    private static CompoundTag save(LevelChunk chunk) {
        var data = new CompoundTag();
        ReturnGrowth.save(new ChunkDataEvent.Save(chunk, chunk.getLevel(), data));
        return data;
    }
    private static CompoundTag first(CompoundTag data) {
        return data.getList(ReturnGrowth.KEY, Tag.TAG_COMPOUND).getCompound(0);
    }
    private static void restore(LevelChunk chunk, CompoundTag data) {
        ReturnGrowth.load(new ChunkDataEvent.Load(chunk, data.copy(), ChunkStatus.ChunkType.LEVELCHUNK));
    }
    private static void resume(ServerLevel level, LevelChunk chunk, CompoundTag data, int cursor, int count, long seed) {
        var tag = first(data);
        tag.putLong("tick", level.getGameTime() - 1);
        tag.putInt("season", SeasonClock.read(level).cycleTick() - 1);
        tag.putInt("cursor", cursor); tag.putInt("count", count); tag.putLong("seed", seed);
        restore(chunk, data);
        ReturnGrowth.simulated(level, chunk, 3);
        ReturnGrowth.finishTick(2048, 64);
    }
    @GameTest(template = "empty", batch = "juvenile_rates", timeoutTicks = 400)
    public static void returningOaksMatchLoadedJuvenileGrowth(GameTestHelper h) {
        var level = h.getLevel();
        summer(level);
        // Fixture-only tickets. Without them both native and returning trees defer.
        var tickets = new ArrayList<ChunkPos>();
        for (int x = 10; x <= 19; x++) for (int z = 10; z <= 19; z++)
            if (level.setChunkForced(x, z, true)) tickets.add(new ChunkPos(x, z));
        var roots = new ArrayList<BlockPos>();
        for (int x = 12; x <= 17; x++) for (int z = 12; z <= 17; z++) {
            var root = new BlockPos(x * 16 + 8, 200, z * 16 + 8);
            roots.add(root);
            plant(h, root, OAK); plant(h, root.west(6), OAK);
        }
        h.runAtTickTime(5, () -> {
            try {
                h.assertTrue(GenerationCanopyData.publishedChunk(level, 10, 10) != null, "Missing loaded control ring");
                summer(level);
                int loaded = 0, returned = 0;
                var rng = new Random(3179);
                for (var root : roots) {
                    var chunk = level.getChunkAt(root);
                    var control = root.west(6);
                    ReturnGrowth.observe(level, chunk, root, OAK);
                    ReturnGrowth.simulated(level, chunk, 3);
                    var data = save(chunk);
                    h.assertTrue(first(data).getLong("root") == root.asLong(), "Root was not admitted");
                    // Compare matching numbers of opportunities after native folding.
                    var random = RandomSource.create(rng.nextLong());
                    for (int n = 0; n < 8; n++) {
                        var state = level.getBlockState(control);
                        ((RootyBlock) state.getBlock()).updateTree(state, level, control, random, true);
                        long seed = rng.nextLong();
                        if (data.contains(ReturnGrowth.KEY)) {
                            resume(level, chunk, data, 0, 1, seed);
                            data = save(chunk);
                        }
                    }
                    for (int y = 2; y <= 6; y++) {
                        if (level.getBlockState(control.above(y)).getBlock() instanceof BranchBlock) loaded++;
                        if (level.getBlockState(root.above(y)).getBlock() instanceof BranchBlock) returned++;
                    }
                }
                System.out.println("JUVENILE_GROWTH loaded=" + loaded + " returning=" + returned + " " + ReturnGrowth.counts());
                h.assertTrue(loaded > 0 && returned > 0 && Math.abs(returned - loaded) <= Math.max(6, loaded * .3),
                        "Returning oak growth diverged from loaded controls: " + loaded + " / " + returned);
                var evergreen = new BlockPos(11 * 16 + 8, 200, 11 * 16 + 8);
                var spruce = ResourceLocation.parse("dynamictrees:spruce");
                plant(h, evergreen, spruce);
                var chunk = level.getChunkAt(evergreen);
                ReturnGrowth.observe(level, chunk, evergreen, spruce);
                ReturnGrowth.simulated(level, chunk, 3);
                h.assertTrue(!save(chunk).contains(ReturnGrowth.KEY), "Evergreen was enrolled");
                verifySharedChunk(h);
                h.succeed();
            } finally {
                for (var ticket : tickets) level.setChunkForced(ticket.x, ticket.z, false);
            }
        });
    }

    private static void verifySharedChunk(GameTestHelper h) {
        var level = h.getLevel();
        var a = new BlockPos(14 * 16 + 4, 260, 14 * 16 + 4);
        var b = a.offset(7, 0, 7);
        var chunk = level.getChunkAt(a);
        var birch = ResourceLocation.parse("dynamictrees:birch");
        var cherry = ResourceLocation.parse("dynamictrees:cherry");
        plant(h, a, birch); plant(h, b, cherry);
        ReturnGrowth.observe(level, chunk, a, birch);
        ReturnGrowth.observe(level, chunk, b, cherry);
        ReturnGrowth.simulated(level, chunk, 3);
        var data = save(chunk);
        var rows = data.getList(ReturnGrowth.KEY, Tag.TAG_COMPOUND);
        int found = 0;
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.getCompound(i);
            if (row.getLong("root") != a.asLong() && row.getLong("root") != b.asLong()) continue;
            found++;
            // Real elapsed interval; no injected count or cursor. Choose a fixed
            // incarnation whose first geometric skip is inside this short fixture.
            long now = level.getGameTime(), gap = Math.min(1000, now);
            row.putLong("tick", now - gap);
            row.putInt("season", row.getInt("season") - (int) gap);
            long identity = row.getLong("root");
            for (int tries = 0; tries < 4096; tries++, identity++) {
                long seed = com.goodcontent.seasonalfoliage.scheduler.MissedGrowth.seed(identity, now - gap, now);
                if (new SplittableRandom(seed).nextDouble() < .01) break;
            }
            row.putLong("identity", identity);
        }
        h.assertTrue(found == 2, "Multiple species did not share the chunk");
        restore(chunk, data);
        long admitted = ReturnGrowth.counts().admitted(), charged = ReturnGrowth.counts().charged();
        ReturnGrowth.simulated(level, chunk, 3);
        h.assertTrue(ReturnGrowth.counts().admitted() == admitted + 2, "Elapsed intervals not admitted");
        ReturnGrowth.finishTick(2048, 64);
        h.assertTrue(ReturnGrowth.counts().charged() == charged + 1, "Expected one shared native growth slot: " + ReturnGrowth.counts() + save(chunk));
        var saved = save(chunk);
        restore(chunk, saved);
        ReturnGrowth.simulated(level, chunk, 3);
        ReturnGrowth.finishTick(2048, 64);
        h.assertTrue(save(chunk).equals(saved), "Repeated return changed the pending interval");
        // Resume just the still-unspent root one simulated tick later. Check both
        // birch (up to two signals) and cherry regardless of arbitration order.
        var remaining = saved.getList(ReturnGrowth.KEY, Tag.TAG_COMPOUND);
        for (int i = 0; i < remaining.size(); i++) {
            var row = remaining.getCompound(i);
            if (row.getInt("cursor") != 0 || row.getInt("count") == 0) continue;
            row.putLong("tick", level.getGameTime() - 1);
            row.putInt("season", SeasonClock.read(level).cycleTick() - 1);
        }
        restore(chunk, saved);
        ReturnGrowth.simulated(level, chunk, 3);
        ReturnGrowth.finishTick(2048, 64);
        h.assertTrue(ReturnGrowth.counts().charged() == charged + 2, "Second species not processed: " + ReturnGrowth.counts() + save(chunk));
    }

    private static final ChunkPos TRAVEL = new ChunkPos(-120, -120);
    // Vanilla forceload publishes the chunk but does not request random ticks
    // on a playerless GameTest server. This ticket belongs to the fixture only.
    private static final net.minecraft.server.level.TicketType<ChunkPos> TRAVEL_TICKET =
            net.minecraft.server.level.TicketType.create("seasonal_foliage_travel", Comparator.comparingLong(ChunkPos::toLong));
    private static final Set<ServerLevel> travelTickets = Collections.newSetFromMap(new WeakHashMap<>());

    @net.minecraft.gametest.framework.AfterBatch(batch = "return_travel")
    public static void releaseTravel(ServerLevel level) {
        if (travelTickets.remove(level)) level.getChunkSource().removeRegionTicket(TRAVEL_TICKET, TRAVEL, 2, TRAVEL, true);
    }

    @GameTest(template = "empty", batch = "return_travel", timeoutTicks = 4600)
    public static void genuineUnloadReattachesAndDrainsAtMostOnce(GameTestHelper h) {
        var level = h.getLevel();
        summer(level);
        Runnable arrive = () -> {
            h.assertTrue(travelTickets.add(level), "Fixture needs exclusive ticket ownership");
            level.getChunkSource().addRegionTicket(TRAVEL_TICKET, TRAVEL, 2, TRAVEL, true);
            level.getChunk(TRAVEL.x, TRAVEL.z);
        };
        arrive.run();
        var identities = new HashMap<Long, Long>();
        long[] departure = new long[1];
        h.runAtTickTime(10, () -> {
            for (int y = 160; y <= 256; y += 32) for (int x : new int[]{4, 11}) for (int z : new int[]{4, 11}) {
                var root = TRAVEL.getBlockAt(x, y, z);
                plant(h, root, OAK);
                h.assertTrue(SeasonalRuntime.ensureTracked(level, root), "Failed to enroll a live oak");
            }
        });
        h.runAtTickTime(60, () -> {
            var rows = save(level.getChunk(TRAVEL.x, TRAVEL.z)).getList(ReturnGrowth.KEY, Tag.TAG_COMPOUND);
            for (var row : rows) {
                var t = (CompoundTag) row;
                identities.put(t.getLong("root"), t.getLong("identity"));
                departure[0] = t.getLong("tick");
                h.assertTrue(t.getInt("count") == 0 && level.getGameTime() - departure[0] <= 1,
                        "No real tickChunk watermark before departure: " + t);
            }
            h.assertTrue(identities.size() == 16, "Missing native root clocks: " + identities.size());
            releaseTravel(level);
        });
        Runnable absent = () -> h.assertTrue(!level.getChunkSource().hasChunk(TRAVEL.x, TRAVEL.z)
                && level.getChunkSource().getChunkNow(TRAVEL.x, TRAVEL.z) == null, "Travel chunk still loaded");
        h.runAtTickTime(460, absent);
        h.runAtTickTime(4156, () -> { absent.run(); arrive.run(); });
        h.runAtTickTime(4400, () -> {
            var rows = save(level.getChunk(TRAVEL.x, TRAVEL.z)).getList(ReturnGrowth.KEY, Tag.TAG_COMPOUND);
            int spent = 0;
            for (var row : rows) {
                var t = (CompoundTag) row;
                h.assertTrue(Objects.equals(identities.remove(t.getLong("root")), t.getLong("identity")), "Root incarnation changed");
                h.assertTrue(t.getLong("tick") - departure[0] >= 4096 && t.getInt("cursor") == t.getInt("count"),
                        "Missed work did not settle: " + t);
                spent += t.getInt("cursor");
            }
            h.assertTrue(identities.isEmpty() && spent > 0, "Lost roots or no elapsed work: " + rows);
            System.out.println("RETURN_TRAVEL ticksAway=4096 roots=16 spent=" + spent);
            releaseTravel(level);
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "orchard_return", timeoutTicks = 300)
    public static void orchardAndTropicalReturnsRequireIntactPublishedWood(GameTestHelper h) {
        var level = h.getLevel();
        // Publish the root chunk at the western edge of a fixture ticket, not
        // the entire ring. getChunkAt alone can precede FULL publication.
        level.getChunk(100, 100);
        boolean owned = level.setChunkForced(102, 100, true);
        h.runAtTickTime(5, () -> {
            try {
                verifyOrchardReturn(h);
            } finally {
                if (owned) level.setChunkForced(102, 100, false);
            }
        });
    }

    private static void verifyOrchardReturn(GameTestHelper h) {
        var level = h.getLevel();
        var apple = ResourceLocation.parse("dynamictrees:apple_oak");
        var acacia = ResourceLocation.parse("dynamictrees:acacia");
        var root = new BlockPos(1608, 200, 1608);
        var other = root.east(16);
        summer(level);
        var chunk = GenerationCanopyData.publishedChunk(level, root);
        h.assertTrue(chunk != null && level.getChunkSource().getChunkNow(100, 100) == chunk, "Root chunk not published");
        plant(h, root, apple);
        if (Boolean.getBoolean("seasonal_foliage.returnFixture")) {
            h.assertTrue(ReturnGrowth.nativeApple(com.goodcontent.seasonalfoliage.catalogue.SeasonalCatalogue.profile(apple)),
                    "Missing pack UNCHANGED apple oak override");
            h.assertTrue(!SeasonalRuntime.ensureTracked(level, root), "Apple oak enrolled for seasonal leaf changes");
            verifyNativeOwner(h, level.getBlockState(root).getBlock());
        } else ReturnGrowth.observe(level, chunk, root, apple);
        ReturnGrowth.simulated(level, chunk, 3);
        h.assertTrue(first(save(chunk)).getLong("root") == root.asLong(), "Missing apple oak growth receipt");
        var before = ReturnGrowth.counts();
        h.assertTrue(GenerationCanopyData.publishedChunk(level, 98, 98) == null, "Unexpected fixture neighbor");
        resume(level, chunk, save(chunk), 0, 1, 719);
        h.assertTrue(ReturnGrowth.counts().deferred() == before.deferred() + 1
                && first(save(chunk)).getInt("cursor") == 0
                && GenerationCanopyData.publishedChunk(level, 98, 98) == null, "Missing ring charged or loaded a neighbor");
        var tickets = new ArrayList<ChunkPos>();
        for (int x = 98; x <= 103; x++) for (int z = 98; z <= 102; z++)
            if (level.setChunkForced(x, z, true)) tickets.add(new ChunkPos(x, z));
        h.runAtTickTime(10, () -> {
            try {
                // Forced chunks tick at server discretion; process any still-pending work normally.
                ReturnGrowth.simulated(level, chunk, 3);
                ReturnGrowth.finishTick(2048, 64);
                var settled = save(chunk);
                h.assertTrue(first(settled).getInt("cursor") == 1, "Apple oak did not resume: " + settled + ReturnGrowth.counts());
                var corrupt = settled.copy();
                first(corrupt).remove("cursor");
                restore(chunk, corrupt);
                h.assertTrue(!save(chunk).contains(ReturnGrowth.KEY), "Incomplete receipt recreated a charge");
                restore(chunk, settled);
                level.setBlockAndUpdate(root.above(), Blocks.AIR.defaultBlockState());
                h.assertTrue(!save(chunk).contains(ReturnGrowth.KEY), "Severed trunk retained credit");

                var calendar = SeasonHandler.getSeasonSavedData(level);
                calendar.seasonCycleTicks = SeasonHelper.getSeasonState(level).getSubSeasonDuration() * 10;
                calendar.setDirty();
                SeasonHandler.sendSeasonUpdate(level);
                var tropical = level.getChunkAt(other);
                var source = level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput();
                level.getServer().getCommands().performPrefixedCommand(source,
                        "fillbiome 1620 192 1604 1631 211 1615 minecraft:savanna");
                h.assertTrue(SeasonHelper.usesTropicalSeasons(level.getBiome(other)), "Fixture is not tropical");
                plant(h, other, acacia);
                ReturnGrowth.observe(level, tropical, other, acacia);
                ReturnGrowth.simulated(level, tropical, 3);
                var data = save(tropical);
                var tag = first(data);
                h.assertTrue(tag.getInt("season") == tag.getInt("period") / 12, "Wrong wet-season offset");
                tag.putLong("tick", level.getGameTime() - 1);
                tag.putInt("season", tag.getInt("season") - 1);
                tag.putInt("count", 1);
                restore(tropical, data);
                ReturnGrowth.simulated(level, tropical, 3);
                ReturnGrowth.finishTick(2048, 64);
                h.assertTrue(first(save(tropical)).getInt("cursor") == 1, "Wet-season acacia failed: " + save(tropical) + ReturnGrowth.counts());
                h.succeed();
            } finally {
                summer(level);
                for (var ticket : tickets) level.setChunkForced(ticket.x, ticket.z, false);
            }
        });
    }

    private static void verifyNativeOwner(GameTestHelper h, Object root) {
        try {
            var simulation = Class.forName("forge.lol.zanspace.unloadedactivity.interfaces.SimulateChunkBlocks");
            var randomTicks = simulation.getMethod("implementsSimulateRandTicks");
            h.assertTrue(Boolean.TRUE.equals(randomTicks.invoke(Blocks.WHEAT)), "Unloaded Activity crop control inactive");
            h.assertTrue(Boolean.FALSE.equals(randomTicks.invoke(root)), "Two owners of elapsed root ticks");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Expected pinned Unloaded Activity 0.6.3", e);
        }
    }

    @GameTest(template = "empty", batch = "oak_return", timeoutTicks = 300)
    public static void chargedOakCursorSurvivesChunkRoundTrip(GameTestHelper h) {
        var level = h.getLevel();
        var root = new BlockPos(136, 200, 136);
        for (int x = 6; x <= 10; x++) for (int z = 6; z <= 10; z++) level.getChunk(x,z);
        var chunk = level.getChunkAt(root);
        summer(level);
        plant(h, root, OAK);
        h.runAtTickTime(5, () -> {
            h.assertTrue(SeasonalRuntimeConfig.returnLimit() == 8, "Missing isolated pilot config");
            ReturnGrowth.observe(level, chunk, root, OAK);
            ReturnGrowth.simulated(level, chunk, 3);
            var data = save(chunk);
            h.assertTrue(first(data).getLong("tick") == level.getGameTime() && first(data).getInt("count") == 0,
                    "First contact earned growth");
            long charged = ReturnGrowth.counts().charged();
            resume(level, chunk, data, 1, 2, 481);
            h.assertTrue(ReturnGrowth.counts().charged() == charged + 1, "No native opportunity: " + ReturnGrowth.counts());
            data = save(chunk);
            h.assertTrue(first(data).getInt("cursor") == 2, "Missing committed cursor");
            restore(chunk, data);
            ReturnGrowth.simulated(level, chunk, 3);
            ReturnGrowth.finishTick(2048, 64);
            h.assertTrue(ReturnGrowth.counts().charged() == charged + 1, "Replay charged twice");
            level.setBlockAndUpdate(root, Blocks.DIRT.defaultBlockState());
            h.assertTrue(!save(chunk).contains(ReturnGrowth.KEY), "Root replacement kept old identity");
            h.succeed();
        });
    }
}
