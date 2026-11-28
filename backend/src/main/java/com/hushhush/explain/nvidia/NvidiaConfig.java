package com.hushhush.explain.nvidia;

import java.net.URI;
import java.time.Duration;

/** Adapter settings. The API key is never stored in a field that is printed; toString redacts it. */
public record NvidiaConfig(URI endpoint, String model, char[] apiKey, Duration timeout,
                           int maxCallsPerRun, int maxOutputTokens, int maxResponseBytes, double temperature) {

    public static final URI DEFAULT_ENDPOINT = URI.create("https://integrate.api.nvidia.com/v1/chat/completions");
    public static final String DEFAULT_MODEL = "nvidia/nemotron-3.5-lightning-30b-a3b";

    public NvidiaConfig {
        if (endpoint == null || !"https".equals(endpoint.getScheme()) && !isLoopback(endpoint)) {
            throw new IllegalArgumentException("endpoint must be https (loopback http allowed for tests)");
        }
        if (apiKey != null) {
            for (char c : apiKey) if (c < 0x21 || c > 0x7e) throw new IllegalArgumentException("api key has invalid characters");
        }
        if (!(temperature > 0 && temperature <= 1)) throw new IllegalArgumentException("temperature must be in (0,1] per NVIDIA docs");
        if (model == null || model.isBlank() || model.length() > 200) throw new IllegalArgumentException("model");
        if (timeout == null || timeout.compareTo(Duration.ofSeconds(1)) < 0 || timeout.compareTo(Duration.ofSeconds(60)) > 0)
            throw new IllegalArgumentException("timeout must be 1..60 seconds");
        if (maxCallsPerRun < 0 || maxCallsPerRun > 1000) throw new IllegalArgumentException("maxCallsPerRun 0..1000");
        if (maxOutputTokens < 1 || maxOutputTokens > 2000) throw new IllegalArgumentException("maxOutputTokens 1..2000");
        if (maxResponseBytes < 1024 || maxResponseBytes > 1_048_576) throw new IllegalArgumentException("maxResponseBytes 1024..1048576");
    }

    /** Reads the key from env NVIDIA_API_KEY only. Returns null config key when absent (adapter then always falls back). */
    public static NvidiaConfig fromEnvironment() {
        String k = System.getenv("NVIDIA_API_KEY");
        return new NvidiaConfig(DEFAULT_ENDPOINT, DEFAULT_MODEL,
                k == null || k.isBlank() ? null : k.trim().toCharArray(),
                Duration.ofSeconds(15), 20, 600, 262_144, 0.2);
    }

    public boolean hasKey() { return apiKey != null && apiKey.length > 0; }

    private static boolean isLoopback(URI u) {
        return "http".equals(u.getScheme()) && ("127.0.0.1".equals(u.getHost()) || "localhost".equals(u.getHost()));
    }

    @Override public String toString() {
        return "NvidiaConfig[endpoint=" + endpoint + ", model=" + model + ", key=" + (hasKey() ? "<set>" : "<absent>")
                + ", timeout=" + timeout + ", maxCallsPerRun=" + maxCallsPerRun + "]";
    }
}
