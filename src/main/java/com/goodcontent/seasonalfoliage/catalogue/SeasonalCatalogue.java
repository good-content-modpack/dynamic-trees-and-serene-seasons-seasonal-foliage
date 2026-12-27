package com.goodcontent.seasonalfoliage.catalogue;

import com.ferreusveritas.dynamictrees.tree.species.Species;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Active catalogue; publication is a single volatile snapshot swap after full validation. */
public final class SeasonalCatalogue extends SimplePreparableReloadListener<Map<ResourceLocation, JsonElement>> {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final FileToIdConverter FILES = FileToIdConverter.json("seasonal_trees");
    private static final Gson JSON = new Gson();
    private static final CataloguePublication publication = new CataloguePublication();
    public static final SeasonalCatalogue INSTANCE = new SeasonalCatalogue();

    private SeasonalCatalogue() {}

    public static SpeciesProfile profile(ResourceLocation id) {
        return publication.profile(id);
    }

    public static Map<ResourceLocation, SpeciesProfile> all() {
        return publication.all();
    }

    public static long revision() {
        return publication.revision();
    }

    @Override
    protected Map<ResourceLocation, JsonElement> prepare(ResourceManager manager, ProfilerFiller profiler) {
        var candidate = new LinkedHashMap<ResourceLocation, JsonElement>();
        for (var entry : FILES.listMatchingResources(manager).entrySet()) {
            var resource = entry.getValue();
            try (var reader = new JsonReader(resource.openAsReader())) {
                var json = JSON.getAdapter(JsonElement.class).read(reader);
                if (json == null || !json.isJsonObject() || reader.peek() != JsonToken.END_DOCUMENT)
                    throw new JsonParseException("Expected exactly one JSON object");
                candidate.put(FILES.fileToId(entry.getKey()), json);
            } catch (IOException | JsonParseException ex) {
                // The native JSON listener logs and drops this row, indistinguishable from an actual deletion.
                throw new IllegalArgumentException("Unreadable seasonal profile " + entry.getKey()
                        + " from " + resource.sourcePackId() + "; retaining revision " + revision(), ex);
            }
        }
        return candidate;
    }

    @Override
    protected synchronized void apply(Map<ResourceLocation, JsonElement> resources,
                                      ResourceManager manager, ProfilerFiller profiler) {
        try {
            CatalogueParser.Result next = publication.publish(resources,
                mod -> ModList.get().isLoaded(mod), Species.REGISTRY::has);
            for (var skip : next.skipped().entrySet()) {
                LOGGER.warn("Skipping seasonal profile {}: {}", skip.getKey(), skip.getValue());
            }
            LOGGER.info("Loaded {} seasonal tree profiles, revision {}", next.profiles().size(), revision());
        } catch (RuntimeException ex) {
            LOGGER.error("Seasonal tree catalogue reload rejected; retaining revision {}", revision(), ex);
            throw ex;
        }
    }
}
