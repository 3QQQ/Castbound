package dev.forgebound.api.v1;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ApiVersionTest {
    @Test
    void acceptsEarlierMinorVersionsWithinTheSameMajorVersion() {
        var future = new ForgeboundApi.Version(1, 3, 2);
        assertTrue(future.supports(1, 0));
        assertTrue(future.supports(1, 3));
        assertFalse(future.supports(1, 4));
        assertFalse(future.supports(2, 0));
        assertFalse(future.supports(1, -1));
        assertDoesNotThrow(() -> ForgeboundApi.requireCompatible(1, 0));
        assertDoesNotThrow(() -> ForgeboundApi.requireCompatible(1, 4));
        assertDoesNotThrow(() -> ForgeboundApi.requireCompatible(1, 5));
        assertThrows(IllegalStateException.class, () -> ForgeboundApi.requireCompatible(2, 0));
    }
}
