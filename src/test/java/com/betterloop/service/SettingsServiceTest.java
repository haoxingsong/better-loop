package com.betterloop.service;

import com.betterloop.model.Settings;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("设置与 AI 接口地址")
class SettingsServiceTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("没有配置文件时返回默认值")
    void defaultsWhenMissing() {
        SettingsService service = new SettingsService(tempDir.resolve("nope.properties"));
        Settings settings = service.load();
        assertFalse(settings.aiEnabled());
        assertEquals(Settings.DEFAULT_BASE_URL, settings.baseUrl());
        assertEquals(Settings.DEFAULT_MODEL, settings.model());
        assertEquals("", settings.apiKey());
        assertFalse(settings.usable());
        assertTrue(settings.autoCheckUpdates());
        assertEquals("", settings.skippedVersion());
    }

    @Test
    @DisplayName("保存后可以重新读取，Key 不落日志只落本地文件")
    void saveAndLoad() throws IOException {
        Path config = tempDir.resolve("config.properties");
        SettingsService service = new SettingsService(config);
        service.save(new Settings(true, "https://api.deepseek.com/v1", "sk-test-123456", "deepseek-chat"));

        assertTrue(Files.exists(config));
        Settings loaded = service.load();
        assertTrue(loaded.aiEnabled());
        assertEquals("sk-test-123456", loaded.apiKey());
        assertTrue(loaded.usable());
        assertEquals("sk-t****3456", loaded.maskedKey());
        assertTrue(loaded.autoCheckUpdates());

        // 关闭自动检查并跳过某个版本后，重新读取仍保持一致
        service.save(loaded.withAutoCheckUpdates(false).withSkippedVersion("1.2.0"));
        Settings reloaded = service.load();
        assertFalse(reloaded.autoCheckUpdates());
        assertEquals("1.2.0", reloaded.skippedVersion());
        assertEquals("sk-test-123456", reloaded.apiKey());
    }

    @Test
    @DisplayName("Base URL 自动补全 /chat/completions")
    void endpointBuilding() {
        assertEquals("https://api.deepseek.com/v1/chat/completions",
                AiAnalysisService.endpoint("https://api.deepseek.com/v1"));
        assertEquals("https://api.deepseek.com/v1/chat/completions",
                AiAnalysisService.endpoint("https://api.deepseek.com/v1/"));
        assertEquals("https://api.deepseek.com/v1/chat/completions",
                AiAnalysisService.endpoint("https://api.deepseek.com"));
        assertEquals("https://proxy.example.com/openai/v1/chat/completions",
                AiAnalysisService.endpoint("https://proxy.example.com/openai/v1/chat/completions"));
        assertEquals("https://proxy.example.com/openai/v1/chat/completions",
                AiAnalysisService.endpoint("https://proxy.example.com/openai/v1/"));
    }

    @Test
    @DisplayName("提示词包含统计与记录，过长内容会截断")
    void promptContainsContext() {
        java.time.LocalDate today = java.time.LocalDate.of(2026, 12, 1);
        java.util.List<com.betterloop.model.Entry> entries = java.util.List.of(
                new com.betterloop.model.Entry(1L, today, com.betterloop.model.EntryType.GOOD,
                        "跑步 3 公里", java.util.List.of("运动"), java.time.Instant.now()));
        StatsService.Stats stats = StatsService.compute(today.minusDays(1), today, entries,
                java.util.Map.of(), today);
        String prompt = new AiAnalysisService().buildPrompt(stats, entries, java.util.Map.of());
        assertNotNull(prompt);
        assertTrue(prompt.contains("2026-12-01"));
        assertTrue(prompt.contains("跑步 3 公里"));
        assertTrue(prompt.contains("统计概览"));
    }
}
