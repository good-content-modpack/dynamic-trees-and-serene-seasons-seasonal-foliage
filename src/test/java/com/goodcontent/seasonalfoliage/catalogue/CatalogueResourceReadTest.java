package com.goodcontent.seasonalfoliage.catalogue;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionSerializer;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.util.profiling.InactiveProfiler;
import org.junit.jupiter.api.Test;

final class CatalogueResourceReadTest {
    private static final ResourceLocation BIRCH = new ResourceLocation("dynamictrees:birch");
    private static final ResourceLocation BIRCH_JSON = new ResourceLocation("test:seasonal_trees/birch.json");
    private static final ResourceLocation CHERRY_JSON = new ResourceLocation("test:seasonal_trees/cherry.json");

    @Test void corruptEffectiveOverrideIsNotMistakenForDeletionOrReplacedByLowerPriorityData() {
        var publication = new CataloguePublication();
        var base = new MemoryPack("base", Map.of(BIRCH_JSON, profile("birch"), CHERRY_JSON, profile("cherry")));
        load(publication, base);
        var before = publication.all();
        long revision = publication.revision();
        IoSupplier<InputStream> ioFailure = () -> { throw new IOException("failed read"); };
        for (var invalid : List.of(stream("{"), stream("{} true"), stream(""), ioFailure)) {
            var bad = new MemoryPack("override", Map.of(BIRCH_JSON, invalid));
            var ex = assertThrows(IllegalArgumentException.class, () -> load(publication, base, bad));
            assertTrue(ex.getMessage().contains(BIRCH_JSON.toString()) && ex.getMessage().contains("override"));
            assertSame(before, publication.all());
            assertEquals(revision, publication.revision());
        }
        // A genuinely removed effective file applies; an inactive malformed supplier is not read.
        var low = new MemoryPack("inactive", Map.of(CHERRY_JSON, ioFailure));
        var current = new MemoryPack("current", Map.of(CHERRY_JSON, profile("cherry")));
        load(publication, low, current);
        assertEquals(revision + 1, publication.revision());
        assertEquals(1, publication.all().size());
        assertNull(publication.profile(BIRCH));
    }

    private static void load(CataloguePublication publication, PackResources... packs) {
        try (var manager = new MultiPackResourceManager(PackType.SERVER_DATA, List.of(packs))) {
            var prepared = SeasonalCatalogue.INSTANCE.prepare(manager, InactiveProfiler.INSTANCE);
            publication.publish(prepared, id -> true, id -> true);
        }
    }

    private static IoSupplier<InputStream> profile(String name) {
        return stream("{\"speciesId\":\"dynamictrees:" + name + "\",\"habit\":\"TEMPERATE\","
                + "\"leafOutStart\":0,\"leafOutDuration\":1,\"shedStart\":8,\"shedEnd\":9,"
                + "\"bloomStart\":0,\"bloomEnd\":0,\"autumnColor\":\"#FFAA00\",\"bloomVisual\":\"none\"}");
    }

    private static IoSupplier<InputStream> stream(String content) {
        return () -> new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

    private record MemoryPack(String packId, Map<ResourceLocation, IoSupplier<InputStream>> entries) implements PackResources {
        @Override public IoSupplier<InputStream> getRootResource(String... path) { return null; }
        @Override public IoSupplier<InputStream> getResource(PackType type, ResourceLocation id) { return entries.get(id); }
        @Override public void listResources(PackType type, String namespace, String path, ResourceOutput output) {
            entries.forEach((id, stream) -> {
                if (id.getNamespace().equals(namespace) && id.getPath().startsWith(path + "/")) output.accept(id, stream);
            });
        }
        @Override public Set<String> getNamespaces(PackType type) { return Set.of("test"); }
        @Override public <T> T getMetadataSection(MetadataSectionSerializer<T> serializer) { return null; }
        @Override public void close() {}
    }
}
