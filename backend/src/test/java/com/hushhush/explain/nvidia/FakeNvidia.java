package com.hushhush.explain.nvidia;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Loopback fake of the NVIDIA chat-completions endpoint (JDK built-in server, no live call, no extra dependency).
 * Records every request exactly as received. The behaviour is a lambda per test. Uncompiled when written.
 */
public final class FakeNvidia implements AutoCloseable {
    public interface Handler { void handle(HttpExchange ex) throws Exception; }

    public record Req(String method, String path, String authorization, String contentType, String body) {}

    public final List<Req> requests = new CopyOnWriteArrayList<>();
    public final AtomicInteger hits = new AtomicInteger();
    private final HttpServer server;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private volatile Handler handler;

    public FakeNvidia(Handler handler) throws IOException {
        this.handler = handler;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(pool);
        server.createContext("/", ex -> {
            try {
                byte[] b = ex.getRequestBody().readAllBytes();
                requests.add(new Req(ex.getRequestMethod(), ex.getRequestURI().getPath(),
                        ex.getRequestHeaders().getFirst("Authorization"), ex.getRequestHeaders().getFirst("Content-Type"),
                        new String(b, StandardCharsets.UTF_8)));
                hits.incrementAndGet();
                this.handler.handle(ex);
            } catch (Exception e) {
                try { ex.close(); } catch (RuntimeException ignored) { }
            }
        });
        server.start();
    }

    public int port() { return server.getAddress().getPort(); }

    public URI uri() { return URI.create("http://127.0.0.1:" + port() + "/v1/chat/completions"); }

    public static void respond(HttpExchange ex, int status, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        respond(ex, status, b);
    }

    public static void respond(HttpExchange ex, int status, byte[] b) throws IOException {
        ex.getResponseHeaders().add("Content-Type", "application/json");
        if (b.length == 0) { ex.sendResponseHeaders(status, -1); ex.close(); return; }
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream o = ex.getResponseBody()) { o.write(b); }
    }

    /** JSON string escaping written here on purpose, so reply fixtures do not depend on the code under test. */
    public static String esc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    /** The model's inner JSON answer. */
    public static String answer(String explanation, String... cited) {
        StringBuilder c = new StringBuilder();
        for (String id : cited) { if (c.length() > 0) c.append(','); c.append('"').append(esc(id)).append('"'); }
        return "{\"explanation\":\"" + esc(explanation) + "\",\"cited\":[" + c + "]}";
    }

    /** A chat-completions envelope around the given message content. */
    public static String chat(String content) {
        return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"" + esc(content) + "\"}}]}";
    }

    @Override public void close() {
        server.stop(0);
        pool.shutdownNow();
    }
}
