package com.betterloop.model;

import java.time.LocalDate;

/**
 * 改进确认：某条 IMPROVE 记录在某天被确认成 成功/部分成功/失败。
 */
public record ImprovementCheck(long id, long entryId, LocalDate checkDate, CheckResult result, String note) {

    public ImprovementCheck {
        checkDate = checkDate == null ? LocalDate.now() : checkDate;
        result = result == null ? CheckResult.PENDING : result;
        note = note == null ? "" : note.trim();
    }

    public static ImprovementCheck of(long entryId, LocalDate checkDate, CheckResult result, String note) {
        return new ImprovementCheck(0L, entryId, checkDate, result, note);
    }
}
