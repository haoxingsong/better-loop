package com.betterloop.model;

/**
 * 本地设置：AI 开关与 OpenAI 兼容接口配置、更新检查偏好。
 * API Key 只保存在本机配置文件中，不会进入代码仓库。
 */
public record Settings(boolean aiEnabled, String baseUrl, String apiKey, String model,
                       boolean autoCheckUpdates, String skippedVersion) {

    public static final String DEFAULT_BASE_URL = "https://api.deepseek.com/v1";
    public static final String DEFAULT_MODEL = "deepseek-chat";

    public Settings {
        baseUrl = baseUrl == null ? DEFAULT_BASE_URL : baseUrl.trim();
        apiKey = apiKey == null ? "" : apiKey.trim();
        model = model == null || model.isBlank() ? DEFAULT_MODEL : model.trim();
        skippedVersion = skippedVersion == null ? "" : skippedVersion.trim();
    }

    public Settings(boolean aiEnabled, String baseUrl, String apiKey, String model) {
        this(aiEnabled, baseUrl, apiKey, model, true, "");
    }

    public static Settings defaults() {
        return new Settings(false, DEFAULT_BASE_URL, "", DEFAULT_MODEL, true, "");
    }

    public boolean usable() {
        return aiEnabled && !apiKey.isBlank() && !baseUrl.isBlank() && !model.isBlank();
    }

    /**
     * 展示用：Key 只露头尾。
     */
    public String maskedKey() {
        if (apiKey.isEmpty()) {
            return "（未填写）";
        }
        if (apiKey.length() <= 8) {
            return "****";
        }
        return apiKey.substring(0, 4) + "****" + apiKey.substring(apiKey.length() - 4);
    }

    public Settings withAutoCheckUpdates(boolean enabled) {
        return new Settings(aiEnabled, baseUrl, apiKey, model, enabled, skippedVersion);
    }

    public Settings withSkippedVersion(String version) {
        return new Settings(aiEnabled, baseUrl, apiKey, model, autoCheckUpdates, version);
    }
}
