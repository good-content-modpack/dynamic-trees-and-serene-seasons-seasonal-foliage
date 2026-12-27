package com.goodcontent.seasonalfoliage.gametest;

import com.goodcontent.seasonalfoliage.BetterSeasonalTrees;
import com.goodcontent.seasonalfoliage.runtime.GenerationCanopyData;
import com.goodcontent.seasonalfoliage.runtime.SeasonalRuntime;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.ChunkDataEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(BetterSeasonalTrees.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SeasonalCarrierGameTests {
    @GameTest(template = "seasonal_chunk", timeoutTicks = 40)
    public static void wrappedAndFullSavesCannotReissueAnAdmittedReceipt(GameTestHelper helper) {
        var level = helper.getLevel();
        var root = helper.absolutePos(BlockPos.ZERO);
        var live = level.getChunkAt(root);
        var wrapper = new ImposterProtoChunk(live, false);
        var original = GenerationCanopyData.snapshot(live);
        boolean dirty = live.isUnsaved();
        var header = new CompoundTag();
        header.putBoolean("header", true);
        header.putLong("root", root.asLong());
        header.putString("species", "dynamictrees:birch");
        header.putUUID("generation", UUID.randomUUID());
        var leaves = new ListTag(); leaves.add(header);
        var proof = new CompoundTag(); proof.putInt("version", 1); proof.put("leaves", leaves);
        var input = new CompoundTag(); input.put(GenerationCanopyData.KEY, proof.copy());
        try {
            GenerationCanopyData.onLoad(new ChunkDataEvent.Load(wrapper, input, ChunkStatus.ChunkType.LEVELCHUNK));
            helper.assertTrue(GenerationCanopyData.snapshot(live).equals(proof), "wrapper load installs FULL owner proof");
            GenerationCanopyData.admit(level, live);
            for (var view : List.of(wrapper, live)) {
                var save = input.copy();
                GenerationCanopyData.onSave(new ChunkDataEvent.Save(view, level, save));
                helper.assertTrue(!save.contains(GenerationCanopyData.KEY), "admitted proof must not reappear through either view");
            }
        } finally {
            GenerationCanopyData.replace(live, original);
            live.setUnsaved(dirty);
        }
        helper.succeed();
    }

    @GameTest(template = "seasonal_chunk", timeoutTicks = 120)
    public static void diagnosticCommandsDoNotReadOrEnrollAnUnpublishedChunk(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(BlockPos.ZERO).offset(16 * 192,0,16 * 192);
        var witness = new PendingDiagnostics(helper, pos);
        MinecraftForge.EVENT_BUS.register(witness);
        try {
            level.getChunkAt(pos); // Deliberate fixture generation; the commands run before FULL publication.
            helper.assertTrue(witness.observed, "Native load did not supply an unpublished-chunk command witness");
        } finally { MinecraftForge.EVENT_BUS.unregister(witness); }
        helper.succeed();
    }

    public static final class PendingDiagnostics {
        private final GameTestHelper helper;
        private final BlockPos pos;
        private boolean observed;
        PendingDiagnostics(GameTestHelper helper, BlockPos pos) { this.helper = helper; this.pos = pos; }
        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void pending(ChunkEvent.Load event) {
            var level = helper.getLevel();
            if (event.getLevel() != level || !event.getChunk().getPos().equals(new net.minecraft.world.level.ChunkPos(pos))) return;
            if (GenerationCanopyData.publishedChunk(level,pos) != null) return;
            var before = SeasonalRuntime.inspectSnapshot(level,pos);
            var source = level.getServer().createCommandSourceStack().withLevel(level).withPermission(2).withSuppressedOutput();
            var commands = level.getServer().getCommands();
            String xyz = "%d %d %d".formatted(pos.getX(),pos.getY(),pos.getZ());
            helper.assertTrue(commands.performPrefixedCommand(source,"seasonaltrees inspect " + xyz) == 0
                    && commands.performPrefixedCommand(source,"seasonaltrees reconcile " + xyz) == 0,
                    "both commands must decline without awaiting FULL");
            helper.assertTrue(GenerationCanopyData.publishedChunk(level,pos) == null
                    && SeasonalRuntime.inspectSnapshot(level,pos).equals(before), "diagnostics may not promote or enroll the chunk");
            observed = true;
        }
    }
}
