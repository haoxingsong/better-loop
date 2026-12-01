package com.betterloop;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * 当前应用版本：来自构建时过滤的 build.properties，便于和 GitHub Release 的 tag 对比。
 * 开发期可用 -Dbetterloop.version=1.0.0 覆盖，方便测试更新提示。
 */
public final class AppVersion {

    private static final String VERSION = resolve();

    private AppVersion() {
    }

    public static String current() {
        return VERSION;
    }

    private static String resolve() {
        String override = System.getProperty("betterloop.version");
        if (override != null && !override.isBlank()) {
            return override.trim();
        }
        try (InputStream in = AppVersion.class.getResourceAsStream("/build.properties")) {
            if (in != null) {
                Properties properties = new Properties();
                properties.load(in);
                String version = properties.getProperty("version");
                if (version != null && !version.isBlank() && !version.contains("${")) {
                    return version.trim();
                }
            }
        } catch (IOException ignored) {
            // 读取失败时退回 dev
        }
        return "dev";
    }
}
