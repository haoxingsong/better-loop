package com.betterloop.db;

import com.betterloop.model.CheckResult;
import com.betterloop.model.Entry;
import com.betterloop.model.EntryType;
import com.betterloop.model.Tag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("SQLite 数据层")
class DatabaseTest {

    @TempDir
    Path tempDir;

    private Database db;
    private EntryRepository entries;
    private TagRepository tags;
    private CheckRepository checks;

    @BeforeEach
    void setUp() throws SQLException {
        db = new Database(tempDir.resolve("betterloop-test.db"));
        entries = new EntryRepository(db.connection());
        tags = new TagRepository(db.connection());
        checks = new CheckRepository(db.connection());
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    @Test
    @DisplayName("初始化时写入预置标签")
    void seedsPresetTags() throws SQLException {
        List<String> names = tags.findAllNames();
        assertEquals(7, names.size());
        assertTrue(names.containsAll(Database.PRESET_TAGS));
        assertTrue(tags.findAll().stream().allMatch(Tag::preset));
    }

    @Test
    @DisplayName("自定义标签可以增删，删除后同步从记录上移除")
    void addAndDeleteCustomTag() throws SQLException {
        tags.add("阅读");
        assertTrue(tags.exists("阅读"));

        LocalDate today = LocalDate.of(2026, 12, 1);
        long id = entries.insert(today, EntryType.GOOD, "读完了半本书", List.of("阅读", "学习"));
        assertEquals(List.of("学习", "阅读"), entries.findById(id).orElseThrow().tags());

        tags.delete("阅读");
        assertFalse(tags.exists("阅读"));
        assertEquals(List.of("学习"), entries.findById(id).orElseThrow().tags());
    }

    @Test
    @DisplayName("记录的新增、修改、删除")
    void crudEntry() throws SQLException {
        LocalDate today = LocalDate.of(2026, 12, 1);
        long id = entries.insert(today, EntryType.BAD, "熬夜刷手机", List.of("作息"));

        Entry loaded = entries.findById(id).orElseThrow();
        assertEquals("熬夜刷手机", loaded.content());
        assertEquals(EntryType.BAD, loaded.type());
        assertEquals(today, loaded.date());

        entries.update(id, today, EntryType.BAD, "熬夜刷手机到两点", List.of("作息", "情绪"));
        Entry updated = entries.findById(id).orElseThrow();
        assertEquals("熬夜刷手机到两点", updated.content());
        assertEquals(Set.of("情绪", "作息"), Set.copyOf(updated.tags()));

        entries.delete(id);
        assertTrue(entries.findById(id).isEmpty());
        assertEquals(0, entries.count());
    }

    @Test
    @DisplayName("同日期同类型同内容视为重复")
    void duplicateDetection() throws SQLException {
        LocalDate today = LocalDate.of(2026, 11, 30);
        assertTrue(entries.insertIfAbsent(today, EntryType.GOOD, "跑步 3 公里", List.of("运动")).isPresent());
        assertTrue(entries.insertIfAbsent(today, EntryType.GOOD, "跑步 3 公里", List.of("运动")).isEmpty());
        assertTrue(entries.exists(today, EntryType.GOOD, "跑步 3 公里"));
        // 不同类型不算重复
        assertTrue(entries.insertIfAbsent(today, EntryType.BAD, "跑步 3 公里", List.of()).isPresent());
    }

    @Test
    @DisplayName("筛选支持关键词、标签、类型")
    void searchFilters() throws SQLException {
        LocalDate d1 = LocalDate.of(2026, 11, 28);
        LocalDate d2 = LocalDate.of(2026, 11, 29);
        entries.insert(d1, EntryType.GOOD, "完成了周报", List.of("工作"));
        entries.insert(d2, EntryType.BAD, "会议迟到", List.of("工作", "情绪"));
        entries.insert(d2, EntryType.GOOD, "健身一小时", List.of("运动"));

        assertEquals(3, entries.search(d1, d2, null, null, null).size());
        assertEquals(2, entries.search(d1, d2, null, "工作", null).size());
        assertEquals(1, entries.search(d1, d2, "健身", null, null).size());
        assertEquals(1, entries.search(d1, d2, null, null, EntryType.BAD).size());
        assertEquals(1, entries.search(d1, d2, "迟到", "工作", EntryType.BAD).size());
        assertEquals(0, entries.search(d1, d2, "不存在", null, null).size());
    }

    @Test
    @DisplayName("改进项确认后不再出现在待确认清单")
    void uncheckedImprovements() throws SQLException {
        LocalDate yesterday = LocalDate.of(2026, 11, 30);
        LocalDate today = LocalDate.of(2026, 12, 1);

        long a = entries.insert(yesterday, EntryType.IMPROVE, "11 点前上床", List.of("作息"));
        entries.insert(yesterday, EntryType.IMPROVE, "少喝含糖饮料", List.of("饮食"));
        entries.insert(today, EntryType.IMPROVE, "今天的新改进", List.of());

        List<Entry> pending = entries.findUncheckedImprovementsBefore(today);
        assertEquals(2, pending.size());

        checks.upsert(a, today, CheckResult.SUCCESS, "做到了");
        pending = entries.findUncheckedImprovementsBefore(today);
        assertEquals(1, pending.size());
        assertEquals("少喝含糖饮料", pending.get(0).content());

        // PENDING 依然算未确认
        long b = pending.get(0).id();
        checks.upsert(b, today, CheckResult.PENDING, "");
        assertEquals(1, entries.findUncheckedImprovementsBefore(today).size());

        assertEquals(CheckResult.SUCCESS, checks.findByEntry(a).orElseThrow().result());
        assertEquals(2, checks.mapAll().size());
    }

    @Test
    @DisplayName("删除记录级联删除标签与确认记录")
    void cascadeDelete() throws SQLException {
        LocalDate yesterday = LocalDate.of(2026, 11, 30);
        long id = entries.insert(yesterday, EntryType.IMPROVE, "早睡", List.of("作息"));
        checks.upsert(id, LocalDate.of(2026, 12, 1), CheckResult.FAILED, "又熬夜");
        entries.delete(id);
        assertTrue(checks.findByEntry(id).isEmpty());
    }
}
