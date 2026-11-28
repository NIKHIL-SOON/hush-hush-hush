package com.hushhush.apiserver;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;

/** Entry point. PORT env var (Render sets it), default 8080. HUSHHUSH_BIND (optional) restricts the bind address, e.g. 127.0.0.1; unset keeps all interfaces. */
public final class App {
    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        String bind = System.getenv("HUSHHUSH_BIND");
        InetSocketAddress addr = bind == null || bind.isBlank() ? new InetSocketAddress(port) : new InetSocketAddress(InetAddress.getByName(bind.trim()), port);
        HttpServer server = HttpServer.create(addr, 0);
        Api.register(server, new RunCache(20));
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();
        System.out.println("hushhush backend-api listening on " + addr);
    }
}
