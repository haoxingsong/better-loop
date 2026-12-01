package com.betterloop.update;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("更新服务：发布信息解析与安装包选择")
class UpdateServiceTest {

    private static final String RELEASE_JSON = """
            {
              "tag_name": "v1.1.0",
              "name": "v1.1.0 · BetterLoop 1.1.0",
              "body": "## 更新内容\\n- 支持自动更新",
              "html_url": "https://github.com/haoxingsong/better-loop/releases/tag/v1.1.0",
              "assets": [
                {"name": "betterloop-1.1.0-all.jar", "size": 46000000,
                 "url": "https://api.github.com/repos/haoxingsong/better-loop/releases/assets/1",
                 "browser_download_url": "https://github.com/haoxingsong/better-loop/releases/download/v1.1.0/betterloop-1.1.0-all.jar",
                 "digest": "sha256:abc"},
                {"name": "BetterLoop-1.1.0.msi", "size": 89000000,
                 "url": "https://api.github.com/repos/haoxingsong/better-loop/releases/assets/2",
                 "browser_download_url": "https://github.com/haoxingsong/better-loop/releases/download/v1.1.0/BetterLoop-1.1.0.msi",
                 "digest": "sha256:def"}
              ]
            }
            """;

    @Test
    @DisplayName("解析 tag、说明、页面与附件，并优先选择 MSI")
    void parseRelease() throws Exception {
        UpdateService.ReleaseInfo info = new UpdateService().parseRelease(RELEASE_JSON);
        assertEquals("v1.1.0", info.tag());
        assertEquals("1.1.0", info.version());
        assertEquals(2, info.assets().size());
        assertTrue(info.notes().contains("自动更新"));
        assertEquals("https://github.com/haoxingsong/better-loop/releases/tag/v1.1.0", info.pageUrl());

        UpdateService.Asset installer = info.installer().orElseThrow();
        assertEquals("BetterLoop-1.1.0.msi", installer.name());
        assertTrue(installer.isMsi());
        assertEquals("sha256:def", installer.digest());
        assertEquals(89_000_000L, installer.size());
    }

    @Test
    @DisplayName("没有 MSI 时退回 jar；都没有则为空")
    void fallbackToJar() throws Exception {
        String jarOnly = """
                {"tag_name":"v1.2.0","assets":[
                  {"name":"app.jar","size":1,"browser_download_url":"https://x/app.jar","digest":""}
                ]}
                """;
        UpdateService.ReleaseInfo info = new UpdateService().parseRelease(jarOnly);
        assertTrue(info.installer().orElseThrow().isJar());

        String none = """
                {"tag_name":"v1.3.0","assets":[]}
                """;
        assertFalse(new UpdateService().parseRelease(none).installer().isPresent());
    }

    @Test
    @DisplayName("缺少版本号或 JSON 非法时报可读错误")
    void parseErrors() {
        UpdateService service = new UpdateService();
        assertThrows(UpdateException.class, () -> service.parseRelease("{\"assets\":[]}"));
        assertThrows(UpdateException.class, () -> service.parseRelease("not json"));
    }
}
