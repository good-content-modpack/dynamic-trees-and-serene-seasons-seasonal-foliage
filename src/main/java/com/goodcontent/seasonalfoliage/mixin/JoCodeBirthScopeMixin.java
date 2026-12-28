package com.goodcontent.seasonalfoliage.mixin;

import com.goodcontent.seasonalfoliage.runtime.GeneratedTreeWrites;
import com.ferreusveritas.dynamictrees.tree.species.MangroveSpecies;
import com.ferreusveritas.dynamictrees.tree.species.Species;
import com.ferreusveritas.dynamictrees.worldgen.GenerationContext;
import com.ferreusveritas.dynamictrees.worldgen.JoCode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Wrap the pinned native worldgen calls (including mangrove root generation) before publication. */
@Mixin(value = {Species.class,MangroveSpecies.class}, remap = false)
public abstract class JoCodeBirthScopeMixin {
    @Redirect(method = "generate(Lcom/ferreusveritas/dynamictrees/worldgen/GenerationContext;)Z",
            at = @At(value = "INVOKE", target = "Lcom/ferreusveritas/dynamictrees/worldgen/JoCode;generate(Lcom/ferreusveritas/dynamictrees/worldgen/GenerationContext;)V"),
            require = 1)
    private void seasonal$generate(JoCode code, GenerationContext context) {
        GeneratedTreeWrites.generate(code,context);
    }
}
