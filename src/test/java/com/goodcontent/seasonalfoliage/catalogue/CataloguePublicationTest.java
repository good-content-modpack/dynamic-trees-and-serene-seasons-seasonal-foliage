package com.goodcontent.seasonalfoliage.catalogue;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CataloguePublicationTest {
    private static final ResourceLocation BIRCH = new ResourceLocation("dynamictrees:birch");
    private static final ResourceLocation CHERRY = new ResourceLocation("dynamictrees:cherry");

    @Test
    void rejectedReloadKeepsPreviousProfilesAndRevision() {
        var publication = new CataloguePublication();
        publication.publish(Map.of(file("birch"), profile(BIRCH)), mod -> true, id -> true);
        Map<ResourceLocation, SpeciesProfile> before = publication.all();
        long revision = publication.revision();

        Map<ResourceLocation, JsonElement> invalid = new LinkedHashMap<>();
        invalid.put(file("birch"), profile(BIRCH));
        var badCherry = profile(CHERRY);
        badCherry.getAsJsonObject().addProperty("shedEnd", 13);
        invalid.put(file("cherry"), badCherry);
        assertThrows(IllegalArgumentException.class,
            () -> publication.publish(invalid, mod -> true, id -> true));
        assertSame(before, publication.all());
        assertEquals(revision, publication.revision());
        assertNull(publication.profile(CHERRY));

        invalid.put(file("cherry"), profile(CHERRY));
        assertThrows(IllegalArgumentException.class,
            () -> publication.publish(invalid, mod -> true, id -> !id.equals(CHERRY)));
        assertSame(before, publication.all());
        assertEquals(revision, publication.revision());

        publication.publish(invalid, mod -> true, id -> true);
        assertEquals(revision + 1, publication.revision());
        assertEquals(2, publication.all().size());
        assertNotSame(before, publication.all());
        assertThrows(UnsupportedOperationException.class, () -> publication.all().clear());
    }

    @Test
    void removingProfilePublishesOneNewSnapshot() {
        var publication = new CataloguePublication();
        publication.publish(Map.of(file("birch"), profile(BIRCH)), mod -> true, id -> true);
        publication.publish(Map.of(), mod -> true, id -> true);
        assertEquals(2, publication.revision());
        assertTrue(publication.all().isEmpty());
        assertNull(publication.profile(BIRCH));
    }

    @Test
    void wireCountUsesTheEffectiveNonUnchangedCatalogue() {
        var publication = new CataloguePublication();
        var candidate = new LinkedHashMap<ResourceLocation, JsonElement>();
        for (int i = 0; i < 128; i++) candidate.put(file("row_" + i), profile(new ResourceLocation("dynamictrees:row_" + i)));
        var skipped = profile(CHERRY).getAsJsonObject();
        var optional = new com.google.gson.JsonArray(); optional.add("absent_addon");
        skipped.add("optionalMods", optional);
        candidate.put(file("optional"), skipped);
        var unchanged = profile(BIRCH).getAsJsonObject();
        unchanged.addProperty("habit", "UNCHANGED");
        unchanged.addProperty("leafOutDuration", 0); unchanged.addProperty("shedStart", 0); unchanged.addProperty("shedEnd", 0);
        candidate.put(file("unchanged"), unchanged);
        var result = publication.publish(candidate, mod -> !mod.equals("absent_addon"), id -> true);
        assertEquals(129, result.profiles().size());
        assertEquals(128, result.profiles().values().stream().filter(SpeciesProfile::hasVisualProfile).count());
        assertTrue(result.skipped().containsKey(file("optional")));
        var before = publication.all();
        long revision = publication.revision();
        assertThrows(IllegalArgumentException.class, () -> publication.publish(candidate, mod -> true, id -> true));
        assertSame(before, publication.all());
        assertEquals(revision, publication.revision());
    }

    @Test
    void bloomVisualLengthAtTheWireCapsBeforePublishing() {
        var publication = new CataloguePublication();
        var candidate = profile(BIRCH).getAsJsonObject();
        candidate.addProperty("bloomEnd", 1);
        candidate.addProperty("bloomVisual", "x".repeat(64));
        publication.publish(Map.of(file("birch"), candidate), mod -> true, id -> true);
        var before = publication.all();
        long revision = publication.revision();
        candidate.addProperty("bloomVisual", "x".repeat(65));
        assertThrows(IllegalArgumentException.class,
                () -> publication.publish(Map.of(file("birch"), candidate), mod -> true, id -> true));
        assertEquals(64, publication.profile(BIRCH).bloomVisual().length());
        assertSame(before, publication.all());
        assertEquals(revision, publication.revision());
    }

    @Test
    void deciduousLeafCompletionCannotOverlapOrFollowShedStart() {
        for (String habit : new String[]{"TEMPERATE", "TROPICAL"}) {
            var candidate = profile(BIRCH).getAsJsonObject();
            candidate.addProperty("habit", habit);
            candidate.addProperty("leafOutStart", 7);
            candidate.addProperty("leafOutDuration", 1);
            var input = Map.<ResourceLocation, JsonElement>of(file("birch"), candidate);
            assertEquals(1, CatalogueParser.parse(input, mod -> true).profiles().size(), "Touching ranges are valid");
            candidate.addProperty("leafOutDuration", 1.125);
            assertThrows(IllegalArgumentException.class, () -> CatalogueParser.parse(input, mod -> true));
            candidate.addProperty("leafOutStart", 9);
            assertThrows(IllegalArgumentException.class, () -> CatalogueParser.parse(input, mod -> true));
        }
    }

    private static ResourceLocation file(String name) {
        return new ResourceLocation("seasonal_foliage", name);
    }

    private static JsonElement profile(ResourceLocation id) {
        return JsonParser.parseString("{\"speciesId\":\"" + id + "\",\"habit\":\"TEMPERATE\","
            + "\"leafOutStart\":0,\"leafOutDuration\":0.3333333333333333,"
            + "\"shedStart\":8,\"shedEnd\":9,\"bloomStart\":0,\"bloomEnd\":0,"
            + "\"autumnColor\":\"#FFAA00\",\"bloomVisual\":\"none\"}");
    }
}
