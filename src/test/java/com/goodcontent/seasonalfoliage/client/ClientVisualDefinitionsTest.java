package com.goodcontent.seasonalfoliage.client;

import com.google.gson.JsonParser;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClientVisualDefinitionsTest {
    @Test void branchOnlyVisualsStillRequireAnOrderedBloomWindow() {
        assertTrue(ClientVisualDefinitions.validThresholds(.2, .75));
        assertFalse(ClientVisualDefinitions.validThresholds(.75, .2));
        assertFalse(ClientVisualDefinitions.validThresholds(.2, 1.0));
    }

    @Test void trunkFlowersUsesStrictJsonBoolean() {
        for (String bad : new String[]{"1", "\"true\"", "null"}) {
            var object = JsonParser.parseString("{\"trunkFlowers\":" + bad + "}").getAsJsonObject();
            assertThrows(IllegalArgumentException.class, () -> ClientVisualDefinitions.optionalBoolean(object, "trunkFlowers"));
        }
        assertTrue(readBoolean("{\"trunkFlowers\":true}"));
        assertFalse(readBoolean("{\"trunkFlowers\":false}"));
        assertFalse(readBoolean("{}"));
    }

    @Test void aliasesUseTheMergedSlotsAndRejectDanglingOrCyclicChains() {
        assertEquals(new ResourceLocation("example:block/canopy"), ClientVisualDefinitions.resolveTexture(
                Map.of("particle", "#inherited", "inherited", "#leaf", "leaf", "example:block/canopy"), "particle"));
        assertThrows(IllegalStateException.class, () -> ClientVisualDefinitions.resolveTexture(Map.of("one", "#two"), "one"));
        assertThrows(IllegalStateException.class, () -> ClientVisualDefinitions.resolveTexture(
                Map.of("one", "#two", "two", "#one"), "one"));
    }

    private static boolean readBoolean(String json) {
        return ClientVisualDefinitions.optionalBoolean(JsonParser.parseString(json).getAsJsonObject(), "trunkFlowers");
    }
}
