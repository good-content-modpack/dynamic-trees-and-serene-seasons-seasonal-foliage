package com.goodcontent.seasonalfoliage;

import static org.junit.jupiter.api.Assertions.assertTrue;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** Checks hookup of the nonshipping safety boundary without compiling or starting the fixture. */
class PersistenceFixtureBoundaryTest {
    @Test void bothMutationEntrypointsCheckTheActualOpenedWorldFirst() throws Exception {
        String source = Files.readString(Path.of("src/persistenceFixture/java/com/goodcontent/seasonalfoliage/persistence/PersistenceFixture.java"));
        int early = source.indexOf("public static void onServerStarted(");
        int tick = source.indexOf("public static void onServerTick(");
        int initialize = source.indexOf("private static void initialize(");
        assertTrue(early >= 0 && tick > early && initialize > tick);
        String startBody = source.substring(early, tick);
        String tickBody = source.substring(tick, initialize);
        assertBefore(startBody, "requireOwnedWorld(server)", "loadSafetyRing(level)");
        assertBefore(tickBody, "requireOwnedWorld(server)", "tick++");
        assertBefore(tickBody, "requireOwnedWorld(server)", "writeStage(server, level)");
        assertBefore(tickBody, "requireOwnedWorld(server)", "readStage(server, level)");
        String guard = source.substring(source.indexOf("private static void requireOwnedWorld("), source.indexOf("private static void writeStage("));
        assertTrue(guard.contains("server.getWorldPath(LevelResource.ROOT)") && guard.contains("attempt.resolve(\"world\")")
                && guard.contains("!Files.isSymbolicLink(expected)") && guard.contains("opened.toRealPath().equals(expected)"));
    }

    private static void assertBefore(String source, String guard, String action) {
        int g = source.indexOf(guard), a = source.indexOf(action);
        assertTrue(g >= 0 && a > g, "requires " + guard + " before " + action);
    }
}
