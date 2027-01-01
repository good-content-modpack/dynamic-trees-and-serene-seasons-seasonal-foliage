package com.goodcontent.seasonalfoliage.mixin;

import com.goodcontent.seasonalfoliage.runtime.ReturnGrowth;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class SimulationClockMixin {
    @Inject(method = "tickChunk", at = @At("RETURN"))
    private void seasonal$simulated(LevelChunk chunk, int randomTickSpeed, CallbackInfo ci) {
        ReturnGrowth.simulated((ServerLevel) (Object) this, chunk, randomTickSpeed);
    }
}
