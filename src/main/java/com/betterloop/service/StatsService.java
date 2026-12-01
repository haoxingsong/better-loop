package com.betterloop.service;

import com.betterloop.model.CheckResult;
import com.betterloop.model.Entry;
import com.betterloop.model.EntryType;
import com.betterloop.model.ImprovementCheck;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 统计聚合逻辑：纯函数，便于单元测试。
 */
public final class StatsService {

    public static final String UNTAGGED = "未打标签";
    public static final int STUBBORN_THRESHOLD = 3;

    private StatsService() {
    }

    public record TagCount(String tag, int count) {
    }

    public record ContentCount(String content, int count) {
    }

    public record DailyCount(LocalDate date, int count) {
    }

    public record RatePoint(LocalDate date, double rate, int confirmed) {
    }

    public record Stubborn(String content, String reason, int occurrences) {
    }

    public record Stats(
            LocalDate from,
            LocalDate to,
            int total,
            int goodCount,
            int badCount,
            int improveCount,
            List<TagCount> goodTags,
            List<TagCount> badTags,
            List<TagCount> improveTags,
            List<String> highFrequencyBadTags,
            List<ContentCount> topGoodContents,
            int pendingCount,
            int confirmedCount,
            int successCount,
            int partialCount,
            int failedCount,
            double successRate,
            double partialRate,
            double failedRate,
            List<Stubborn> stubborn,
            List<DailyCount> dailyTrend,
            List<RatePoint> successTrend) {
    }

    public static Stats compute(LocalDate from, LocalDate to, List<Entry> entries,
                                Map<Long, ImprovementCheck> checks, LocalDate today) {
        List<Entry> inRange = entries.stream()
                .filter(e -> !e.date().isBefore(from) && !e.date().isAfter(to))
                .toList();

        List<Entry> goods = inRange.stream().filter(e -> e.type() == EntryType.GOOD).toList();
        List<Entry> bads = inRange.stream().filter(e -> e.type() == EntryType.BAD).toList();
        List<Entry> improves = inRange.stream().filter(e -> e.type() == EntryType.IMPROVE).toList();

        List<TagCount> goodTags = tagCounts(goods);
        List<TagCount> badTags = tagCounts(bads);
        List<TagCount> improveTags = tagCounts(improves);

        int success = 0;
        int partial = 0;
        int failed = 0;
        int pending = 0;
        for (Entry entry : improves) {
            ImprovementCheck check = checks.get(entry.id());
            if (check == null || check.result() == CheckResult.PENDING) {
                pending++;
                continue;
            }
            switch (check.result()) {
                case SUCCESS -> success++;
                case PARTIAL -> partial++;
                case FAILED -> failed++;
                case PENDING -> pending++;
            }
        }
        int confirmed = success + partial + failed;
        double rate = ratio(success, confirmed);

        List<Entry> allImproves = entries.stream().filter(e -> e.type() == EntryType.IMPROVE).toList();

        return new Stats(
                from, to,
                inRange.size(), goods.size(), bads.size(), improves.size(),
                goodTags, badTags, improveTags,
                highFrequencyTags(badTags, STUBBORN_THRESHOLD),
                topContents(goods, 5),
                pending, confirmed, success, partial, failed,
                rate, ratio(partial, confirmed), ratio(failed, confirmed),
                findStubborn(allImproves, checks, today, STUBBORN_THRESHOLD),
                dailyTrend(inRange, from, to),
                successTrend(checks, allImproves, from, to));
    }

    /**
     * 按标签聚合，未打标签的归入“未打标签”，按次数倒序、同次数按名称排序。
     */
    public static List<TagCount> tagCounts(List<Entry> entries) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Entry entry : entries) {
            if (entry.tags().isEmpty()) {
                counts.merge(UNTAGGED, 1, Integer::sum);
            } else {
                for (String tag : entry.tags()) {
                    counts.merge(tag, 1, Integer::sum);
                }
            }
        }
        return counts.entrySet().stream()
                .map(e -> new TagCount(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingInt(TagCount::count).reversed()
                        .thenComparing(TagCount::tag))
                .toList();
    }

    /**
     * 高频标签：出现次数达到阈值的标签名。
     */
    public static List<String> highFrequencyTags(List<TagCount> counts, int threshold) {
        return counts.stream()
                .filter(c -> c.count() >= threshold && !UNTAGGED.equals(c.tag()))
                .map(TagCount::tag)
                .toList();
    }

    /**
     * 高频内容：同一内容（忽略多余空白）出现次数 >= 2 的展示出来。
     */
    public static List<ContentCount> topContents(List<Entry> entries, int limit) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Entry entry : entries) {
            counts.merge(normalize(entry.content()), 1, Integer::sum);
        }
        return counts.entrySet().stream()
                .map(e -> new ContentCount(e.getKey(), e.getValue()))
                .filter(c -> c.count() >= 2)
                .sorted(Comparator.comparingInt(ContentCount::count).reversed()
                        .thenComparing(ContentCount::content))
                .limit(limit)
                .toList();
    }

    public static double ratio(int part, int total) {
        return total <= 0 ? 0d : (double) part / total;
    }

    /**
     * 每日记录数量，区间内没有记录的天补 0。
     */
    public static List<DailyCount> dailyTrend(List<Entry> entries, LocalDate from, LocalDate to) {
        Map<LocalDate, Integer> counts = new HashMap<>();
        for (Entry entry : entries) {
            counts.merge(entry.date(), 1, Integer::sum);
        }
        List<DailyCount> trend = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            trend.add(new DailyCount(day, counts.getOrDefault(day, 0)));
        }
        return trend;
    }

    /**
     * 改进成功率随时间变化：按“确认日期”聚合，只看当天有确认记录的日子。
     */
    public static List<RatePoint> successTrend(Map<Long, ImprovementCheck> checks, List<Entry> improveEntries,
                                               LocalDate from, LocalDate to) {
        Set<Long> improveIds = new LinkedHashSet<>();
        for (Entry entry : improveEntries) {
            improveIds.add(entry.id());
        }
        Map<LocalDate, int[]> byDay = new HashMap<>();
        for (ImprovementCheck check : checks.values()) {
            if (!improveIds.contains(check.entryId()) || !check.result().isConfirmed()) {
                continue;
            }
            if (check.checkDate().isBefore(from) || check.checkDate().isAfter(to)) {
                continue;
            }
            int[] bucket = byDay.computeIfAbsent(check.checkDate(), d -> new int[2]);
            bucket[0]++;
            if (check.result() == CheckResult.SUCCESS) {
                bucket[1]++;
            }
        }
        List<RatePoint> points = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            int[] bucket = byDay.get(day);
            if (bucket != null) {
                points.add(new RatePoint(day, ratio(bucket[1], bucket[0]), bucket[0]));
            }
        }
        return points;
    }

    /**
     * 顽固问题：同一改进项连续 >=3 天失败，或提出后 >=3 天仍未确认。
     */
    public static List<Stubborn> findStubborn(List<Entry> improveEntries, Map<Long, ImprovementCheck> checks,
                                              LocalDate today, int threshold) {
        Map<String, List<Entry>> grouped = new LinkedHashMap<>();
        for (Entry entry : improveEntries) {
            grouped.computeIfAbsent(normalize(entry.content()), k -> new ArrayList<>()).add(entry);
        }
        List<Stubborn> result = new ArrayList<>();
        for (Map.Entry<String, List<Entry>> group : grouped.entrySet()) {
            List<LocalDate> failedDates = new ArrayList<>();
            int longestPending = 0;
            for (Entry entry : group.getValue()) {
                ImprovementCheck check = checks.get(entry.id());
                if (check == null || check.result() == CheckResult.PENDING) {
                    long days = ChronoUnit.DAYS.between(entry.date(), today);
                    longestPending = (int) Math.max(longestPending, days);
                } else if (check.result() == CheckResult.FAILED) {
                    failedDates.add(check.checkDate());
                }
            }
            int streak = longestConsecutiveRun(failedDates);
            if (streak >= threshold) {
                result.add(new Stubborn(group.getKey(), "连续 " + streak + " 天未做到", streak));
            } else if (longestPending >= threshold) {
                result.add(new Stubborn(group.getKey(), "提出后 " + longestPending + " 天未确认", longestPending));
            }
        }
        result.sort(Comparator.comparingInt(Stubborn::occurrences).reversed()
                .thenComparing(Stubborn::content));
        return result;
    }

    private static int longestConsecutiveRun(List<LocalDate> dates) {
        if (dates.isEmpty()) {
            return 0;
        }
        List<LocalDate> sorted = new ArrayList<>(new LinkedHashSet<>(dates));
        sorted.sort(Comparator.naturalOrder());
        int best = 1;
        int current = 1;
        for (int i = 1; i < sorted.size(); i++) {
            if (ChronoUnit.DAYS.between(sorted.get(i - 1), sorted.get(i)) == 1) {
                current++;
            } else {
                current = 1;
            }
            best = Math.max(best, current);
        }
        return best;
    }

    public static String normalize(String content) {
        return content == null ? "" : content.trim().replaceAll("\\s+", " ");
    }
}
