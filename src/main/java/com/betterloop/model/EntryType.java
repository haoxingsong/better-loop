package com.betterloop.model;

import java.util.Locale;

/**
 * 记录类型：做得好 / 做得差 / 明日改进。
 */
public enum EntryType {
    GOOD("做得好"),
    BAD("做得差"),
    IMPROVE("明日改进");

    private final String label;

    EntryType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /**
     * 兼容 xlsx 导入、数据库存储与界面文案的宽松解析，无法识别时返回 null。
     */
    public static EntryType fromLabel(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return null;
        }
        for (EntryType type : values()) {
            if (type.label.equals(value) || type.name().equalsIgnoreCase(value)) {
                return type;
            }
        }
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "好", "做得好的", "做的好", "good", "win" -> GOOD;
            case "差", "做得差的", "做的差", "bad", "mistake" -> BAD;
            case "改进", "明日改进的", "待改进", "improve", "todo" -> IMPROVE;
            default -> null;
        };
    }
}
