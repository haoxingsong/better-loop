package com.betterloop;

import com.betterloop.db.CheckRepository;
import com.betterloop.db.Database;
import com.betterloop.db.EntryRepository;
import com.betterloop.db.TagRepository;
import com.betterloop.model.CheckResult;
import com.betterloop.model.Entry;
import com.betterloop.model.EntryType;
import com.betterloop.model.ImprovementCheck;
import com.betterloop.service.ImportService;
import com.betterloop.service.StatsService;
import com.betterloop.service.XlsxService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("验收流程：录入 → 确认 → 统计 → 导出 → 导入还原")
class EndToEndFlowTest {

    @TempDir
    Path tempDir;

    @Test
    void fullLoop() throws Exception {
        LocalDate today = LocalDate.now();
        LocalDate tomorrow = today.plusDays(1);

        try (Database db = new Database(tempDir.resolve("flow.db"))) {
            EntryRepository entries = new EntryRepository(db.connection());
            CheckRepository checks = new CheckRepository(db.connection());
            TagRepository tags = new TagRepository(db.connection());
            tags.add("阅读");

            // 1. 录入今日三类条目
            entries.insert(today, EntryType.GOOD, "早上跑步 3 公里", List.of("运动"));
            entries.insert(today, EntryType.GOOD, "读完 20 页书", List.of("阅读", "学习"));
            entries.insert(today, EntryType.BAD, "下午刷了两小时短视频", List.of("作息", "情绪"));
            long improveId = entries.insert(today, EntryType.IMPROVE, "23 点前睡觉", List.of("作息"));
            assertEquals(4, entries.count());

            // 2. 次日确认改进结果
            List<Entry> pending = entries.findUncheckedImprovementsBefore(tomorrow);
            assertEquals(1, pending.size());
            assertEquals(improveId, pending.get(0).id());
            checks.upsert(improveId, tomorrow, CheckResult.SUCCESS, "做到了");
            assertTrue(entries.findUncheckedImprovementsBefore(tomorrow).isEmpty());

            // 3. 一周统计
            List<Entry> week = entries.findByRange(today.minusDays(6), tomorrow);
            Map<Long, ImprovementCheck> checkMap = checks.mapAll();
            StatsService.Stats stats = StatsService.compute(today.minusDays(6), tomorrow, week, checkMap, tomorrow);
            assertEquals(4, stats.total());
            assertEquals(2, stats.goodCount());
            assertEquals(1, stats.badCount());
            assertEquals(1, stats.improveCount());
            assertEquals(1, stats.confirmedCount());
            assertEquals(1.0, stats.successRate(), 1e-9);
            assertTrue(stats.goodTags().stream().anyMatch(t -> t.tag().equals("阅读") && t.count() == 1));

            // 4. 导出 xlsx
            Path exportFile = tempDir.resolve("backup.xlsx");
            new XlsxService().export(exportFile, week, checkMap);

            // 5. 清空后导入还原
            for (Entry entry : entries.findAll()) {
                entries.delete(entry.id());
            }
            assertEquals(0, entries.count());
            assertFalse(java.nio.file.Files.notExists(exportFile));

            XlsxService.ParseResult parsed = new XlsxService().parse(exportFile);
            ImportService.Summary summary = new ImportService(entries, checks).importRows(parsed);
            assertEquals(4, summary.imported());
            assertEquals(4, entries.count());
            assertTrue(summary.errors().isEmpty());

            List<Entry> restored = entries.findByDate(today);
            assertEquals(4, restored.size());
            Entry restoredImprove = restored.stream().filter(e -> e.type() == EntryType.IMPROVE)
                    .findFirst().orElseThrow();
            assertEquals(CheckResult.SUCCESS, checks.findByEntry(restoredImprove.id()).orElseThrow().result());
            assertEquals(List.of("作息"), restoredImprove.tags());

            // 再次导入同样文件不会重复
            ImportService.Summary again = new ImportService(entries, checks).importRows(parsed);
            assertEquals(0, again.imported());
            assertEquals(4, again.duplicates());
        }
    }
}
