package com.hushhush.explain.nvidia;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** NvidiaConfig guards. Uncompiled, unrun. Expected outcomes come from the documented rule: https, or http on loopback only. */
class NvidiaConfigTest {

    private static NvidiaConfig cfg(URI u) {
        return new NvidiaConfig(u, "m", "k".toCharArray(), Duration.ofSeconds(1), 1, 100, 2048, 0.2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://integrate.api.nvidia.com/v1/chat/completions", "http://127.0.0.1:8080/x", "http://localhost:9/x"})
    void acceptedEndpoints(String u) {
        assertDoesNotThrow(() -> cfg(URI.create(u)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://example.com/x", "http://localhost@evil.example/x", "http://127.0.0.1.evil.example/x",
            "http://[::1]:80/x", "file:///etc/passwd", "ftp://127.0.0.1/x", "//127.0.0.1/x", "relative/path"})
    void rejectedEndpoints(String u) {
        assertThrows(IllegalArgumentException.class, () -> cfg(URI.create(u)));
    }

    @Test
    void nullEndpointIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new NvidiaConfig(null, "m", null, Duration.ofSeconds(1), 1, 100, 2048, 0.2));
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0, -0.1, 1.0001, Double.NaN, Double.POSITIVE_INFINITY})
    void temperatureOutsideTheDocumentedRangeIsRejected(double t) {
        assertThrows(IllegalArgumentException.class,
                () -> new NvidiaConfig(URI.create("https://a.example/x"), "m", null, Duration.ofSeconds(1), 1, 100, 2048, t));
    }

    @Test
    void temperatureUpperBoundAndZeroCallBudgetAreAllowed() {
        assertDoesNotThrow(() -> new NvidiaConfig(URI.create("https://a.example/x"), "m", null, Duration.ofSeconds(1), 0, 100, 2048, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new NvidiaConfig(URI.create("https://a.example/x"), "m", null, Duration.ofSeconds(1), -1, 100, 2048, 0.2));
    }

    @Test
    void toStringNeverShowsTheKey() {
        String s = new NvidiaConfig(URI.create("https://a.example/x"), "m", "sk-SECRET-123".toCharArray(),
                Duration.ofSeconds(1), 1, 100, 2048, 0.2).toString();
        assertFalse(s.contains("sk-SECRET-123"));
        assertTrue(s.contains("<set>"));
    }

    @Test
    void hasKeyIsFalseForNullAndEmpty() {
        assertFalse(new NvidiaConfig(URI.create("https://a.example/x"), "m", null, Duration.ofSeconds(1), 1, 100, 2048, 0.2).hasKey());
        assertFalse(new NvidiaConfig(URI.create("https://a.example/x"), "m", new char[0], Duration.ofSeconds(1), 1, 100, 2048, 0.2).hasKey());
        assertTrue(cfg(URI.create("https://a.example/x")).hasKey());
    }

    // v6 bounds: timeout 1..60 s, model non-blank <= 200, maxCalls 0..1000, tokens 1..2000, bytes 1024..1048576, key printable ASCII.

    private static NvidiaConfig with(String model, char[] key, Duration t, int calls, int tokens, int bytes) {
        return new NvidiaConfig(URI.create("https://a.example/x"), model, key, t, calls, tokens, bytes, 0.2);
    }

    @Test
    void timeoutBounds() {
        for (Duration d : new Duration[]{null, Duration.ZERO, Duration.ofMillis(999), Duration.ofSeconds(-1), Duration.ofSeconds(61)})
            assertThrows(IllegalArgumentException.class, () -> with("m", null, d, 1, 100, 2048), String.valueOf(d));
        assertDoesNotThrow(() -> with("m", null, Duration.ofSeconds(1), 1, 100, 2048));
        assertDoesNotThrow(() -> with("m", null, Duration.ofSeconds(60), 1, 100, 2048));
    }

    @Test
    void countTokenAndByteBounds() {
        assertThrows(IllegalArgumentException.class, () -> with("m", null, Duration.ofSeconds(1), 1001, 100, 2048));
        assertDoesNotThrow(() -> with("m", null, Duration.ofSeconds(1), 1000, 100, 2048));
        assertThrows(IllegalArgumentException.class, () -> with("m", null, Duration.ofSeconds(1), 1, 0, 2048));
        assertThrows(IllegalArgumentException.class, () -> with("m", null, Duration.ofSeconds(1), 1, 2001, 2048));
        assertDoesNotThrow(() -> with("m", null, Duration.ofSeconds(1), 1, 2000, 2048));
        for (int bytes : new int[]{0, -1, 1023, 1_048_577, Integer.MAX_VALUE})
            assertThrows(IllegalArgumentException.class, () -> with("m", null, Duration.ofSeconds(1), 1, 100, bytes), "bytes " + bytes);
        assertDoesNotThrow(() -> with("m", null, Duration.ofSeconds(1), 1, 100, 1024));
        assertDoesNotThrow(() -> with("m", null, Duration.ofSeconds(1), 1, 100, 1_048_576));
    }

    @Test
    void modelBounds() {
        for (String m : new String[]{null, "", "   ", "x".repeat(201)})
            assertThrows(IllegalArgumentException.class, () -> with(m, null, Duration.ofSeconds(1), 1, 100, 2048));
        assertDoesNotThrow(() -> with("x".repeat(200), null, Duration.ofSeconds(1), 1, 100, 2048));
    }

    @Test
    void keyMustBePrintableAsciiWithoutSpacesAndTheErrorNeverContainsIt() {
        for (String k : new String[]{"sk-ABC\r\nX-Evil: 1", "sk ABC", "sk-\u00e9", "sk-\t1", "sk-\u007f"}) {
            var ex = assertThrows(IllegalArgumentException.class, () -> with("m", k.toCharArray(), Duration.ofSeconds(1), 1, 100, 2048));
            assertFalse(String.valueOf(ex.getMessage()).contains("sk-"), "message must not echo the key");
        }
        assertDoesNotThrow(() -> with("m", "nvapi-AbC_123.xyz~".toCharArray(), Duration.ofSeconds(1), 1, 100, 2048));
    }
}
