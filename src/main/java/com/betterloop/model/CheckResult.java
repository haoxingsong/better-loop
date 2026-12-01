package com.betterloop.model;

import java.util.Locale;

/**
 * 改进项确认结果。
 */
public enum CheckResult {
    SUCCESS("成功"),
    PARTIAL("部分成功"),
    FAILED("失败"),
    PENDING("未确认");

    private final String label;

    CheckResult(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean isConfirmed() {
        return this == SUCCESS || this == PARTIAL || this == FAILED;
    }

    /**
     * 宽松解析：支持“成功/部分成功/部分/失败/未确认”，也支持枚举名，无法识别返回 null。
     */
    public static CheckResult fromLabel(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return null;
        }
        for (CheckResult result : values()) {
            if (result.label.equals(value) || result.name().equalsIgnoreCase(value)) {
                return result;
            }
        }
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "完成", "达成", "done", "success" -> SUCCESS;
            case "部分", "部分完成", "一半", "partial" -> PARTIAL;
            case "没做到", "未达成", "fail", "failed" -> FAILED;
            case "待确认", "pending", "未完成" -> PENDING;
            default -> null;
        };
    }
}
