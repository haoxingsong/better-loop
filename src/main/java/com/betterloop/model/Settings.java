package com.betterloop.model;

/**
 * 本地设置：AI 开关与 OpenAI 兼容接口配置。API Key 只保存在本机配置文件中。
 */
public record Settings(boolean aiEnabled, String baseUrl, String apiKey, String model) {

    public static final String DEFAULT_BASE_URL = "https://api.deepseek.com/v1";
    public static final String DEFAULT_MODEL = "deepseek-chat";

    public Settings {
        baseUrl = baseUrl == null ? DEFAULT_BASE_URL : baseUrl.trim();
        apiKey = apiKey == null ? "" : apiKey.trim();
        model = model == null || model.isBlank() ? DEFAULT_MODEL : model.trim();
    }

    public static Settings defaults() {
        return new Settings(false, DEFAULT_BASE_URL, "", DEFAULT_MODEL);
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
}
