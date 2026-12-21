package dev.infinityengine.bundle;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Properties;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public record Bundle(String version, String betterModel, String packFile, String packSha1, String packSha256,
                     String[] entries) {
    private static final String PREFIX = "bundle/";

    public static Bundle read(JavaPlugin plugin) throws IOException {
        try (InputStream input = plugin.getResource(PREFIX + "manifest.properties")) {
            if (input == null) return null;
            Properties manifest = new Properties();
            manifest.load(input);
            String version = require(manifest, "version");
            String zip = require(manifest, "pack-file");
            String sha1 = require(manifest, "pack-sha1");
            String sha256 = require(manifest, "pack-sha256");
            if (!zip.matches("[a-zA-Z0-9_.-]+\\.zip") || !sha1.matches("[0-9a-f]{40}")
                    || !sha256.matches("[0-9a-f]{64}")) {
                throw new IOException("invalid resource pack name or digest in the bundle manifest");
            }
            if (!version.equals(plugin.getPluginMeta().getVersion())) {
                throw new IOException("bundle manifest version differs from the plugin version");
            }
            return new Bundle(version, require(manifest, "bettermodel"), zip, sha1, sha256,
                    require(manifest, "entries").split(",", -1));
        }
    }

    public void install(JavaPlugin plugin, Plugin dependency) throws IOException {
        if (dependency == null || !betterModel.equals(dependency.getPluginMeta().getVersion())) {
            String installed = dependency == null ? "missing" : dependency.getPluginMeta().getVersion();
            throw new IOException("the bundle needs BetterModel " + betterModel + " (found " + installed + ")");
        }
        Path stateFile = plugin.getDataFolder().toPath().resolve("bundle-installed.properties");
        Properties installed = new Properties();
        if (Files.isRegularFile(stateFile)) {
            try (InputStream input = Files.newInputStream(stateFile)) {
                installed.load(input);
            }
        }
        for (String entry : entries) {
            Path target = destination(plugin, dependency, entry);
            try (InputStream resource = plugin.getResource(PREFIX + "content/" + entry)) {
                if (resource == null) throw new IOException("missing bundle resource " + entry);
                byte[] contents = resource.readAllBytes();
                String expected = digest("SHA-256", contents);
                String current = Files.exists(target) ? digest("SHA-256", Files.readAllBytes(target)) : null;
                String previous = installed.getProperty(entry);
                if (expected.equals(current)) {
                    installed.setProperty(entry, expected);
                } else if (current == null || current.equals(previous)) {
                    write(target, contents);
                    installed.setProperty(entry, expected);
                } else {
                    plugin.getLogger().warning("Kept existing " + entry + "; it differs from the bundled copy.");
                }
            }
        }
        var buffer = new java.io.ByteArrayOutputStream();
        installed.store(buffer, "InfinityEngine installed bundle files");
        write(stateFile, buffer.toByteArray());
    }

    static String digest(String algorithm, byte[] contents) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(contents));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Path destination(JavaPlugin plugin, Plugin dependency, String entry) throws IOException {
        if (!entry.matches("(?:[a-zA-Z0-9_-]+/)+[a-zA-Z0-9_-]+\\.(?:yml|bbmodel|json)")) {
            throw new IOException("invalid bundle path " + entry);
        }
        if (entry.startsWith("engine/mobs/") || entry.startsWith("engine/spawns/")) {
            return plugin.getDataFolder().toPath().resolve(entry.substring("engine/".length()));
        }
        if (entry.startsWith("bettermodel/models/")) {
            return dependency.getDataFolder().toPath().resolve(entry.substring("bettermodel/".length()));
        }
        throw new IOException("unsupported bundle destination " + entry);
    }

    private static String require(Properties manifest, String key) throws IOException {
        String value = manifest.getProperty(key);
        if (value == null || value.isBlank()) throw new IOException("bundle manifest lacks " + key);
        return value;
    }

    private static void write(Path target, byte[] contents) throws IOException {
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".bundle-", ".tmp");
        try {
            Files.write(temporary, contents, StandardOpenOption.TRUNCATE_EXISTING);
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
