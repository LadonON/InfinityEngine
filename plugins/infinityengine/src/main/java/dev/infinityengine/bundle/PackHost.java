package dev.infinityengine.bundle;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

public final class PackHost implements Listener, AutoCloseable {
    private static final Set<String> SCHEMES = Set.of("http", "https");
    private static final int MAX_PENDING_REQUESTS = 128;
    private final HttpServer server;
    private final ThreadPoolExecutor executor;
    private final ResourcePackRequest request;

    private PackHost(HttpServer server, ThreadPoolExecutor executor, ResourcePackRequest request) {
        this.server = server;
        this.executor = executor;
        this.request = request;
    }

    public record Settings(String address, int port, String publicUrl, int downloads, boolean required) {}

    public static PackHost start(Path folder, Bundle bundle, Settings settings) throws IOException {
        URI url = URI.create(settings.publicUrl());
        if (url.getScheme() == null || !SCHEMES.contains(url.getScheme()) || url.getHost() == null
                || url.getRawPath().length() < 2 || url.getRawFragment() != null || url.getRawQuery() != null
                || url.getRawUserInfo() != null) {
            throw new IOException("resource-pack-host.public-url must be an HTTP(S) URL with a file path");
        }
        if (settings.port() < 1 || settings.port() > 65535 || settings.downloads() < 1 || settings.downloads() > 64) {
            throw new IOException("resource-pack-host needs a valid port and max-downloads from 1 to 64");
        }
        Path file = folder.resolve(bundle.packFile());
        byte[] contents = Files.readAllBytes(file);
        if (!Bundle.digest("SHA-256", contents).equals(bundle.packSha256())
                || !Bundle.digest("SHA-1", contents).equals(bundle.packSha1())) {
            throw new IOException("resource pack does not match bundle " + bundle.version() + ": " + file.getFileName());
        }
        UUID id = UUID.nameUUIDFromBytes(bundle.packSha256().getBytes(StandardCharsets.US_ASCII));
        ResourcePackRequest request = ResourcePackRequest.resourcePackRequest()
                .packs(ResourcePackInfo.resourcePackInfo(id, url, bundle.packSha1()))
                .required(settings.required()).replace(false).build();
        int workers = settings.downloads();
        ThreadPoolExecutor executor = new ThreadPoolExecutor(workers, workers, 0L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(MAX_PENDING_REQUESTS),
                Thread.ofPlatform().daemon().name("ie-pack-", 0).factory());
        HttpServer server;
        try {
            server = HttpServer.create(new InetSocketAddress(settings.address(), settings.port()), MAX_PENDING_REQUESTS);
        } catch (IOException | RuntimeException e) {
            executor.shutdownNow();
            throw e;
        }
        PackHost host = new PackHost(server, executor, request);
        try {
            server.createContext("/", exchange -> send(exchange, contents, url.getRawPath()));
            server.setExecutor(executor);
            server.start();
            return host;
        } catch (RuntimeException e) {
            host.close();
            throw e;
        }
    }

    private static void send(HttpExchange exchange, byte[] contents, String path) throws IOException {
        try (exchange) {
            if (!path.equals(exchange.getRequestURI().getRawPath())) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            String method = exchange.getRequestMethod();
            if (!method.equals("GET") && !method.equals("HEAD")) {
                exchange.getResponseHeaders().set("Allow", "GET, HEAD");
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            if (method.equals("HEAD")) {
                exchange.getResponseHeaders().set("Content-Length", Integer.toString(contents.length));
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            exchange.sendResponseHeaders(200, contents.length);
            exchange.getResponseBody().write(contents);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        offer(event.getPlayer());
    }

    public void offer(Player player) {
        player.sendResourcePacks(request);
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
