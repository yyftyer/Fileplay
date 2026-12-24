package ru.fileplay;

import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Small server-side settings file, generated with safe defaults on first startup. */
public final class FileplayConfig {
    private static volatile double voteSkipThreshold = 0.60;
    private static volatile boolean chatNotifications = true;
    private static volatile int maxQueuedTracks = 500;

    private FileplayConfig() { }

    public static void load() {
        Path file = FMLPaths.CONFIGDIR.get().resolve("fileplay-server.properties");
        Properties properties = new Properties();
        try {
            if (Files.isRegularFile(file)) {
                try (InputStream input = Files.newInputStream(file)) { properties.load(input); }
            } else {
                Files.createDirectories(file.getParent());
                properties.setProperty("vote-skip-threshold", "0.60");
                properties.setProperty("chat-notifications", "true");
                properties.setProperty("max-queued-tracks", "500");
                try (OutputStream output = Files.newOutputStream(file)) {
                    properties.store(output, "Fileplay server settings. Changes apply after server restart.");
                }
            }
            voteSkipThreshold = clamp(parseDouble(properties.getProperty("vote-skip-threshold"), 0.60), 0.50, 1.00);
            chatNotifications = Boolean.parseBoolean(properties.getProperty("chat-notifications", "true"));
            maxQueuedTracks = Math.max(1, Math.min(5000, parseInt(properties.getProperty("max-queued-tracks"), 500)));
            Fileplay.LOGGER.info("Loaded Fileplay server config: vote threshold {}, chat notifications {}, max queue {}",
                    voteSkipThreshold, chatNotifications, maxQueuedTracks);
        } catch (IOException e) {
            Fileplay.LOGGER.warn("Could not load Fileplay config; using defaults", e);
        }
    }

    private static double parseDouble(String value, double fallback) {
        try { return value == null ? fallback : Double.parseDouble(value); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    private static int parseInt(String value, int fallback) {
        try { return value == null ? fallback : Integer.parseInt(value); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    public static double voteSkipThreshold() { return voteSkipThreshold; }
    public static boolean chatNotifications() { return chatNotifications; }
    public static int maxQueuedTracks() { return maxQueuedTracks; }
}
