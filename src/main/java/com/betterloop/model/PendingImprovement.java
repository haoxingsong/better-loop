package com.betterloop.model;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * 待确认的改进项：昨天及更早提出、至今没有确认结果。
 */
public record PendingImprovement(Entry entry, int waitingDays) {

    public static PendingImprovement of(Entry entry, LocalDate today) {
        int days = (int) ChronoUnit.DAYS.between(entry.date(), today);
        return new PendingImprovement(entry, Math.max(days, 0));
    }

    public String describeWaiting() {
        return waitingDays <= 1 ? "昨天提出" : "已等待 " + waitingDays + " 天";
    }
}
