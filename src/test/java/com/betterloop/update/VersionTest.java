package com.betterloop.update;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("版本号比较")
class VersionTest {

    @Test
    @DisplayName("按数字段比较，不受段数影响")
    void compareNumbers() {
        assertTrue(Version.compare("1.1.0", "1.0.0") > 0);
        assertTrue(Version.compare("1.10.0", "1.9.0") > 0);
        assertTrue(Version.compare("2.0", "1.9.9") > 0);
        assertEquals(0, Version.compare("1.1.0", "1.1"));
        assertTrue(Version.compare("1.0.0", "1.0.1") < 0);
    }

    @Test
    @DisplayName("兼容 v 前缀与预发布后缀")
    void handlesPrefixAndSuffix() {
        assertEquals(0, Version.compare("v1.1.0", "1.1.0"));
        assertEquals(0, Version.compare("1.1.0-beta.2", "1.1.0"));
        assertTrue(Version.compare("v1.2.0-rc1", "v1.1.9") > 0);
        assertTrue(Version.isNewer("v1.1.0", "1.0.0"));
        assertFalse(Version.isNewer("1.0.0", "1.0.0"));
        assertFalse(Version.isNewer("1.0.0", "1.1.0"));
    }

    @Test
    @DisplayName("空值与异常写法不会抛异常")
    void toleratesBadInput() {
        assertEquals(0, Version.compare(null, ""));
        assertEquals(0, Version.compare("dev", "0.0.0"));
        assertTrue(Version.compare("1.1.x", "1.0.0") > 0);
        assertEquals("1.1.0", Version.normalize("v1.1.0"));
        assertEquals("", Version.normalize(null));
    }
}
