package com.betterloop.model;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 一条记录：某天、某类型、某内容，可打多个标签。
 */
public record Entry(long id, LocalDate date, EntryType type, String content, List<String> tags, Instant createdAt) {

    public Entry {
        date = date == null ? LocalDate.now() : date;
        type = type == null ? EntryType.GOOD : type;
        content = content == null ? "" : content.trim();
        createdAt = createdAt == null ? Instant.now() : createdAt;
        tags = normalizeTags(tags);
    }

    public static Entry of(LocalDate date, EntryType type, String content, List<String> tags) {
        return new Entry(0L, date, type, content, tags, Instant.now());
    }

    public static List<String> normalizeTags(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String tag : raw) {
            if (tag == null) {
                continue;
            }
            String trimmed = tag.trim();
            if (!trimmed.isEmpty()) {
                unique.add(trimmed);
            }
        }
        return List.copyOf(new ArrayList<>(unique));
    }

    public Entry withId(long newId) {
        return new Entry(newId, date, type, content, tags, createdAt);
    }

    public String tagsAsText() {
        return String.join(",", tags);
    }
}
