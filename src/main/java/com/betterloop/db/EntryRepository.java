package com.betterloop.db;

import com.betterloop.model.Entry;
import com.betterloop.model.EntryType;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 记录条目仓储：增删改查、筛选、未确认改进项查询。
 */
public class EntryRepository {

    private final Connection conn;

    public EntryRepository(Connection conn) {
        this.conn = conn;
    }

    public long insert(LocalDate date, EntryType type, String content, List<String> tags) throws SQLException {
        boolean autoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            long id = insertRow(date, type, content);
            insertTags(id, tags);
            conn.commit();
            return id;
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(autoCommit);
        }
    }

    /**
     * 同日期 + 同类型 + 同内容视为重复，不重复入库，返回 empty。
     */
    public Optional<Long> insertIfAbsent(LocalDate date, EntryType type, String content, List<String> tags)
            throws SQLException {
        if (exists(date, type, content)) {
            return Optional.empty();
        }
        return Optional.of(insert(date, type, content, tags));
    }

    private long insertRow(LocalDate date, EntryType type, String content) throws SQLException {
        String sql = "INSERT INTO entry (entry_date, type, content, created_at) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, date.toString());
            ps.setString(2, type.name());
            ps.setString(3, content.trim());
            ps.setString(4, Instant.now().toString());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        }
        throw new SQLException("插入记录失败：未获得主键");
    }

    private void insertTags(long entryId, List<String> tags) throws SQLException {
        if (tags == null || tags.isEmpty()) {
            return;
        }
        try (PreparedStatement ps = conn.prepareStatement("INSERT OR IGNORE INTO entry_tag (entry_id, tag) VALUES (?, ?)")) {
            for (String tag : Entry.normalizeTags(tags)) {
                ps.setLong(1, entryId);
                ps.setString(2, tag);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    public void update(long id, LocalDate date, EntryType type, String content, List<String> tags) throws SQLException {
        boolean autoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE entry SET entry_date = ?, type = ?, content = ? WHERE id = ?")) {
            ps.setString(1, date.toString());
            ps.setString(2, type.name());
            ps.setString(3, content.trim());
            ps.setLong(4, id);
            ps.executeUpdate();
            try (PreparedStatement del = conn.prepareStatement("DELETE FROM entry_tag WHERE entry_id = ?")) {
                del.setLong(1, id);
                del.executeUpdate();
            }
            insertTags(id, tags);
            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(autoCommit);
        }
    }

    public void delete(long id) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM entry WHERE id = ?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        }
    }

    public boolean exists(LocalDate date, EntryType type, String content) throws SQLException {
        String sql = "SELECT 1 FROM entry WHERE entry_date = ? AND type = ? AND content = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, date.toString());
            ps.setString(2, type.name());
            ps.setString(3, content.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public Optional<Entry> findById(long id) throws SQLException {
        List<Entry> list = query("SELECT * FROM entry WHERE id = ?", List.of(id));
        return list.stream().findFirst();
    }

    public List<Entry> findByDate(LocalDate date) throws SQLException {
        return query("SELECT * FROM entry WHERE entry_date = ? ORDER BY type, id", List.of(date.toString()));
    }

    public List<Entry> findByRange(LocalDate from, LocalDate to) throws SQLException {
        return query("SELECT * FROM entry WHERE entry_date BETWEEN ? AND ? ORDER BY entry_date, type, id",
                List.of(from.toString(), to.toString()));
    }

    /**
     * 历史页筛选：日期区间必填，关键词 / 标签 / 类型可选。
     */
    public List<Entry> search(LocalDate from, LocalDate to, String keyword, String tag, EntryType type)
            throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT DISTINCT e.* FROM entry e ");
        List<Object> params = new ArrayList<>();
        if (tag != null && !tag.isBlank()) {
            sql.append("JOIN entry_tag t ON t.entry_id = e.id AND t.tag = ? ");
            params.add(tag.trim());
        }
        sql.append("WHERE e.entry_date BETWEEN ? AND ? ");
        params.add(from.toString());
        params.add(to.toString());
        if (type != null) {
            sql.append("AND e.type = ? ");
            params.add(type.name());
        }
        if (keyword != null && !keyword.isBlank()) {
            sql.append("AND e.content LIKE ? ");
            params.add("%" + keyword.trim() + "%");
        }
        sql.append("ORDER BY e.entry_date DESC, e.type, e.id DESC");
        return query(sql.toString(), params);
    }

    /**
     * 指定日期之前、尚未确认（无确认记录或仍为 PENDING）的改进项。
     */
    public List<Entry> findUncheckedImprovementsBefore(LocalDate date) throws SQLException {
        String sql = """
                SELECT e.* FROM entry e
                LEFT JOIN improvement_check c ON c.entry_id = e.id
                WHERE e.type = 'IMPROVE'
                  AND e.entry_date < ?
                  AND (c.id IS NULL OR c.result = 'PENDING')
                ORDER BY e.entry_date, e.id
                """;
        return query(sql, List.of(date.toString()));
    }

    public List<Entry> findAll() throws SQLException {
        return query("SELECT * FROM entry ORDER BY entry_date, type, id", List.of());
    }

    public int count() throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM entry")) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private List<Entry> query(String sql, List<Object> params) throws SQLException {
        Map<Long, List<String>> tagMap = new HashMap<>();
        List<Entry> entries = new ArrayList<>();
        List<Long> ids = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long id = rs.getLong("id");
                    ids.add(id);
                    entries.add(new Entry(
                            id,
                            LocalDate.parse(rs.getString("entry_date")),
                            EntryType.valueOf(rs.getString("type")),
                            rs.getString("content"),
                            List.of(),
                            Instant.parse(rs.getString("created_at"))));
                }
            }
        }
        if (ids.isEmpty()) {
            return entries;
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT entry_id, tag FROM entry_tag WHERE entry_id IN (" + placeholders + ") ORDER BY tag")) {
            for (int i = 0; i < ids.size(); i++) {
                ps.setLong(i + 1, ids.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    tagMap.computeIfAbsent(rs.getLong("entry_id"), k -> new ArrayList<>()).add(rs.getString("tag"));
                }
            }
        }
        List<Entry> result = new ArrayList<>(entries.size());
        for (Entry e : entries) {
            result.add(new Entry(e.id(), e.date(), e.type(), e.content(),
                    tagMap.getOrDefault(e.id(), List.of()), e.createdAt()));
        }
        return result;
    }

    /**
     * 便于统计：按内容聚合时保留原始顺序的映射。
     */
    public Map<LocalDate, List<Entry>> groupByDate(List<Entry> entries) {
        Map<LocalDate, List<Entry>> map = new LinkedHashMap<>();
        for (Entry e : entries) {
            map.computeIfAbsent(e.date(), k -> new ArrayList<>()).add(e);
        }
        return map;
    }
}
