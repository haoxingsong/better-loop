package com.betterloop.service;

import com.betterloop.model.Settings;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * 本地配置文件读写（默认 ~/.betterloop/config.properties）。
 * 该文件已在 .gitignore 中排除，API Key 不会进入代码仓库。
 */
public class SettingsService {

    private final Path configPath;

    public SettingsService() {
        this(Paths.get(System.getProperty("user.home"), ".betterloop", "config.properties"));
    }

    public SettingsService(Path configPath) {
        this.configPath = configPath;
    }

    public Path configPath() {
        return configPath;
    }

    public Settings load() {
        if (!Files.exists(configPath)) {
            return Settings.defaults();
        }
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(configPath)) {
            properties.load(in);
        } catch (IOException e) {
            return Settings.defaults();
        }
        return new Settings(
                Boolean.parseBoolean(properties.getProperty("ai.enabled", "false")),
                properties.getProperty("ai.baseUrl", Settings.DEFAULT_BASE_URL),
                properties.getProperty("ai.apiKey", ""),
                properties.getProperty("ai.model", Settings.DEFAULT_MODEL),
                Boolean.parseBoolean(properties.getProperty("update.autoCheck", "true")),
                properties.getProperty("update.skippedVersion", ""));
    }

    public void save(Settings settings) throws IOException {
        Path parent = configPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Properties properties = new Properties();
        properties.setProperty("ai.enabled", String.valueOf(settings.aiEnabled()));
        properties.setProperty("ai.baseUrl", settings.baseUrl());
        properties.setProperty("ai.apiKey", settings.apiKey());
        properties.setProperty("ai.model", settings.model());
        properties.setProperty("update.autoCheck", String.valueOf(settings.autoCheckUpdates()));
        properties.setProperty("update.skippedVersion", settings.skippedVersion());
        try (OutputStream out = Files.newOutputStream(configPath)) {
            properties.store(out, "BetterLoop local settings - do not commit this file");
        }
    }
}
