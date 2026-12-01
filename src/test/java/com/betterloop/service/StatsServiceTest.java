package com.betterloop.service;

import com.betterloop.model.CheckResult;
import com.betterloop.model.Entry;
import com.betterloop.model.EntryType;
import com.betterloop.model.ImprovementCheck;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("统计聚合逻辑")
class StatsServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    private long seq = 0;

    private Entry entry(LocalDate date, EntryType type, String content, String... tags) {
        return new Entry(++seq, date, type, content, List.of(tags), Instant.parse("2026-12-01T00:00:00Z"));
    }

    private ImprovementCheck check(long entryId, LocalDate date, CheckResult result) {
        return new ImprovementCheck(entryId, entryId, date, result, "");
    }

    @Test
    @DisplayName("按标签聚合，未打标签单独归类并倒序排列")
    void tagCounts() {
        List<Entry> entries = List.of(
                entry(TODAY, EntryType.GOOD, "写周报", "工作"),
                entry(TODAY, EntryType.GOOD, "开会", "工作", "情绪"),
                entry(TODAY, EntryType.GOOD, "发呆"),
                entry(TODAY, EntryType.GOOD, "跑步", "运动"));

        List<StatsService.TagCount> counts = StatsService.tagCounts(entries);
        assertEquals("工作", counts.get(0).tag());
        assertEquals(2, counts.get(0).count());
        assertEquals(4, counts.size());
        assertTrue(counts.stream().anyMatch(c -> c.tag().equals(StatsService.UNTAGGED) && c.count() == 1));
    }

    @Test
    @DisplayName("高频问题标签：出现 >=3 次")
    void highFrequencyTags() {
        List<Entry> entries = List.of(
                entry(TODAY, EntryType.BAD, "熬夜", "作息"),
                entry(TODAY.minusDays(1), EntryType.BAD, "起不来", "作息"),
                entry(TODAY.minusDays(2), EntryType.BAD, "刷手机", "作息"),
                entry(TODAY.minusDays(2), EntryType.BAD, "点外卖", "饮食"));

        List<StatsService.TagCount> badTags = StatsService.tagCounts(entries);
        assertEquals(List.of("作息"), StatsService.highFrequencyTags(badTags, 3));
        assertTrue(StatsService.highFrequencyTags(badTags, 4).isEmpty());
    }

    @Test
    @DisplayName("改进成功率与各项占比")
    void successRateAndDistribution() {
        LocalDate from = TODAY.minusDays(3);
        LocalDate to = TODAY;
        List<Entry> entries = new ArrayList<>();
        Entry ok = entry(from, EntryType.IMPROVE, "11 点前睡", "作息");
        Entry half = entry(from, EntryType.IMPROVE, "跑步 3 公里", "运动");
        Entry fail = entry(from, EntryType.IMPROVE, "不喝奶茶", "饮食");
        Entry pending = entry(to, EntryType.IMPROVE, "读 20 页书", "学习");
        entries.addAll(List.of(ok, half, fail, pending));
        entries.add(entry(to, EntryType.GOOD, "按时起床", "作息"));

        Map<Long, ImprovementCheck> checks = new LinkedHashMap<>();
        checks.put(ok.id(), check(ok.id(), from.plusDays(1), CheckResult.SUCCESS));
        checks.put(half.id(), check(half.id(), from.plusDays(1), CheckResult.PARTIAL));
        checks.put(fail.id(), check(fail.id(), from.plusDays(1), CheckResult.FAILED));

        StatsService.Stats stats = StatsService.compute(from, to, entries, checks, to);
        assertEquals(5, stats.total());
        assertEquals(1, stats.goodCount());
        assertEquals(4, stats.improveCount());
        assertEquals(3, stats.confirmedCount());
        assertEquals(1, stats.successCount());
        assertEquals(1, stats.partialCount());
        assertEquals(1, stats.failedCount());
        assertEquals(1, stats.pendingCount());
        assertEquals(1.0 / 3, stats.successRate(), 1e-9);
        assertEquals(1.0 / 3, stats.partialRate(), 1e-9);
        assertEquals(1.0 / 3, stats.failedRate(), 1e-9);
    }

    @Test
    @DisplayName("没有确认记录时成功率为 0 而不是抛异常")
    void zeroConfirmed() {
        LocalDate from = TODAY.minusDays(2);
        List<Entry> entries = List.of(entry(from, EntryType.IMPROVE, "早睡", "作息"));
        StatsService.Stats stats = StatsService.compute(from, TODAY, entries, Map.of(), TODAY);
        assertEquals(0d, stats.successRate(), 1e-9);
        assertEquals(1, stats.pendingCount());
        assertEquals(0, stats.confirmedCount());
    }

    @Test
    @DisplayName("每日趋势补齐没有记录的日子")
    void dailyTrend() {
        LocalDate from = TODAY.minusDays(3);
        List<Entry> entries = List.of(
                entry(from, EntryType.GOOD, "a"),
                entry(from, EntryType.BAD, "b"),
                entry(TODAY, EntryType.GOOD, "c"));

        List<StatsService.DailyCount> trend = StatsService.dailyTrend(entries, from, TODAY);
        assertEquals(4, trend.size());
        assertEquals(2, trend.get(0).count());
        assertEquals(0, trend.get(1).count());
        assertEquals(0, trend.get(2).count());
        assertEquals(1, trend.get(3).count());
    }

    @Test
    @DisplayName("顽固问题：连续 3 天失败被标记")
    void stubbornByConsecutiveFailures() {
        LocalDate d1 = TODAY.minusDays(4);
        Entry e1 = entry(d1, EntryType.IMPROVE, "少喝含糖饮料", "饮食");
        Entry e2 = entry(d1.plusDays(1), EntryType.IMPROVE, "少喝含糖饮料", "饮食");
        Entry e3 = entry(d1.plusDays(2), EntryType.IMPROVE, "少喝含糖饮料 ", "饮食");

        Map<Long, ImprovementCheck> checks = new LinkedHashMap<>();
        checks.put(e1.id(), check(e1.id(), d1.plusDays(1), CheckResult.FAILED));
        checks.put(e2.id(), check(e2.id(), d1.plusDays(2), CheckResult.FAILED));
        checks.put(e3.id(), check(e3.id(), d1.plusDays(3), CheckResult.FAILED));

        List<StatsService.Stubborn> stubborn =
                StatsService.findStubborn(List.of(e1, e2, e3), checks, TODAY, 3);
        assertEquals(1, stubborn.size());
        assertEquals("少喝含糖饮料", stubborn.get(0).content());
        assertTrue(stubborn.get(0).reason().contains("连续 3 天"));
    }

    @Test
    @DisplayName("顽固问题：失败不连续则不算")
    void stubbornRequiresConsecutiveDays() {
        Entry e1 = entry(TODAY.minusDays(6), EntryType.IMPROVE, "早睡");
        Entry e2 = entry(TODAY.minusDays(4), EntryType.IMPROVE, "早睡");
        Entry e3 = entry(TODAY.minusDays(2), EntryType.IMPROVE, "早睡");

        Map<Long, ImprovementCheck> checks = new LinkedHashMap<>();
        checks.put(e1.id(), check(e1.id(), TODAY.minusDays(5), CheckResult.FAILED));
        checks.put(e2.id(), check(e2.id(), TODAY.minusDays(3), CheckResult.FAILED));
        checks.put(e3.id(), check(e3.id(), TODAY.minusDays(1), CheckResult.FAILED));

        assertTrue(StatsService.findStubborn(List.of(e1, e2, e3), checks, TODAY, 3).isEmpty());
    }

    @Test
    @DisplayName("顽固问题：长期未确认")
    void stubbornByLongPending() {
        Entry e = entry(TODAY.minusDays(5), EntryType.IMPROVE, "每天背 20 个单词", "学习");
        List<StatsService.Stubborn> stubborn = StatsService.findStubborn(List.of(e), Map.of(), TODAY, 3);
        assertEquals(1, stubborn.size());
        assertTrue(stubborn.get(0).reason().contains("未确认"));
        assertEquals(5, stubborn.get(0).occurrences());
    }

    @Test
    @DisplayName("成功率随时间变化只保留有确认记录的日期")
    void successTrend() {
        LocalDate from = TODAY.minusDays(3);
        Entry a = entry(from, EntryType.IMPROVE, "早睡");
        Entry b = entry(from, EntryType.IMPROVE, "跑步");
        Entry c = entry(from.plusDays(2), EntryType.IMPROVE, "读书");

        Map<Long, ImprovementCheck> checks = new LinkedHashMap<>();
        checks.put(a.id(), check(a.id(), from.plusDays(1), CheckResult.SUCCESS));
        checks.put(b.id(), check(b.id(), from.plusDays(1), CheckResult.FAILED));
        checks.put(c.id(), check(c.id(), from.plusDays(2), CheckResult.SUCCESS));

        List<StatsService.RatePoint> trend =
                StatsService.successTrend(checks, List.of(a, b, c), from, TODAY);
        assertEquals(2, trend.size());
        assertEquals(0.5, trend.get(0).rate(), 1e-9);
        assertEquals(2, trend.get(0).confirmed());
        assertEquals(1.0, trend.get(1).rate(), 1e-9);
    }

    @Test
    @DisplayName("高频内容只展示重复出现的内容")
    void topContents() {
        List<Entry> goods = List.of(
                entry(TODAY, EntryType.GOOD, "跑步 3 公里"),
                entry(TODAY.minusDays(1), EntryType.GOOD, "  跑步 3 公里 "),
                entry(TODAY.minusDays(2), EntryType.GOOD, "写周报"));
        List<StatsService.ContentCount> top = StatsService.topContents(goods, 5);
        assertEquals(1, top.size());
        assertEquals("跑步 3 公里", top.get(0).content());
        assertEquals(2, top.get(0).count());
    }
}
