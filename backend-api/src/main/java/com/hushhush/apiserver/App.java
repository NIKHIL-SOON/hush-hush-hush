package com.hushhush.apiserver;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;

/** Entry point. PORT env var (Render sets it), default 8080. */
public final class App {
    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        Api.register(server, new RunCache(20));
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();
        System.out.println("hushhush backend-api listening on :" + port);
    }
}
