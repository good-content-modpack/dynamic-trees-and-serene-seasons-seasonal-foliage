package com.goodcontent.seasonalfoliage.runtime;

import com.ferreusveritas.dynamictrees.tree.species.Species;
import com.goodcontent.seasonalfoliage.scheduler.SeasonClock;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.level.ChunkDataEvent;

/** Companion to the separate-JVM canopy fixture. No player or world outside its owned flat scene. */
public final class GrowthRestart {
    private static final BlockPos ROOT = new BlockPos(24, 230, 24);
    private static final ResourceLocation OAK = ResourceLocation.parse("dynamictrees:oak");
    private GrowthRestart() {}

    private static CompoundTag snapshot(LevelChunk chunk) {
        var data = new CompoundTag();
        ReturnGrowth.save(new ChunkDataEvent.Save(chunk, chunk.getLevel(), data));
        return data;
    }
    private static CompoundTag row(CompoundTag data) {
        var rows = data.getList(ReturnGrowth.KEY, Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) if (rows.getCompound(i).getLong("root") == ROOT.asLong()) return rows.getCompound(i);
        throw new IllegalStateException("Missing durable growth root");
    }
    public static long write(ServerLevel level) {
        var chunk = level.getChunkAt(ROOT);
        level.setBlockAndUpdate(ROOT, Blocks.DIRT.defaultBlockState());
        if (!Species.REGISTRY.get(OAK).transitionToTree(level, ROOT.above())) throw new IllegalStateException("Oak setup");
        ReturnGrowth.observe(level, chunk, ROOT, OAK);
        ReturnGrowth.simulated(level, chunk, 3);
        var data = snapshot(chunk);
        var r = row(data);
        r.putLong("tick", level.getGameTime() - 1);
        r.putInt("season", SeasonClock.read(level).cycleTick() - 1);
        r.putLong("seed", 3185); r.putInt("count", 2);
        ReturnGrowth.load(new ChunkDataEvent.Load(chunk, data, ChunkStatus.ChunkType.LEVELCHUNK));
        ReturnGrowth.simulated(level, chunk, 3);
        ReturnGrowth.finishTick(2048, 64);
        var after = row(snapshot(chunk));
        if (after.getInt("cursor") != 1) throw new IllegalStateException("Did not commit first charge: " + after);
        return after.getLong("identity");
    }
    public static void read(ServerLevel level, long identity) {
        var chunk = level.getChunkAt(ROOT);
        var r = row(snapshot(chunk));
        if (r.getLong("identity") != identity || r.getLong("seed") != 3185 || r.getInt("count") != 2 || r.getInt("cursor") != 1)
            throw new IllegalStateException("Wrong saved interval: " + r);
        long charged = ReturnGrowth.counts().charged();
        for (int n = 0; n < 2; n++) {
            ReturnGrowth.simulated(level, chunk, 3);
            ReturnGrowth.finishTick(2048, 64);
        }
        var after = row(snapshot(chunk));
        if (ReturnGrowth.counts().charged() != charged + 1 || after.getInt("cursor") != 2)
            throw new IllegalStateException("Restart did not settle exactly one charge: " + after + " previous=" + r);
    }
}
