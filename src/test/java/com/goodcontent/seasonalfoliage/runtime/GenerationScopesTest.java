package com.goodcontent.seasonalfoliage.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GenerationScopesTest {
    @Test void thrownInnerGenerationRestoresOuterThenWorkerReleasesAllFrames() {
        var scopes = new GenerationScopes<String>();
        assertThrows(IllegalStateException.class, () -> scopes.run("outer", () -> {
            assertEquals("outer",scopes.current().peek());
            assertThrows(IllegalArgumentException.class, () -> scopes.run("inner", () -> {
                assertEquals("inner",scopes.current().peek());
                throw new IllegalArgumentException("nested native callback fails");
            }));
            assertEquals("outer",scopes.current().peek());
            throw new IllegalStateException("outer native callback fails");
        }));
        assertNull(scopes.current());
        scopes.run("next",() -> assertEquals(1,scopes.current().size()));
        assertNull(scopes.current());
    }
}
