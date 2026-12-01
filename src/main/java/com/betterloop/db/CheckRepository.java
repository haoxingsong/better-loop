package com.betterloop.db;

import com.betterloop.model.CheckResult;
import com.betterloop.model.ImprovementCheck;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 改进确认仓储：每条改进项只保留一条最新确认记录。
 */
public class CheckRepository {

    private final Connection conn;

    public CheckRepository(Connection conn) {
        this.conn = conn;
    }

    public void upsert(long entryId, LocalDate checkDate, CheckResult result, String note) throws SQLException {
        String sql = """
                INSERT INTO improvement_check (entry_id, check_date, result, note) VALUES (?, ?, ?, ?)
                ON CONFLICT (entry_id) DO UPDATE SET
                    check_date = excluded.check_date,
                    result     = excluded.result,
                    note       = excluded.note
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, entryId);
            ps.setString(2, checkDate.toString());
            ps.setString(3, result.name());
            ps.setString(4, note == null ? "" : note.trim());
            ps.executeUpdate();
        }
    }

    public void deleteByEntry(long entryId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM improvement_check WHERE entry_id = ?")) {
            ps.setLong(1, entryId);
            ps.executeUpdate();
        }
    }

    public Optional<ImprovementCheck> findByEntry(long entryId) throws SQLException {
        String sql = "SELECT * FROM improvement_check WHERE entry_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, entryId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        }
    }

    public List<ImprovementCheck> findByRange(LocalDate from, LocalDate to) throws SQLException {
        String sql = "SELECT * FROM improvement_check WHERE check_date BETWEEN ? AND ? ORDER BY check_date";
        List<ImprovementCheck> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, from.toString());
            ps.setString(2, to.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(map(rs));
                }
            }
        }
        return list;
    }

    public List<ImprovementCheck> findAll() throws SQLException {
        List<ImprovementCheck> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM improvement_check ORDER BY check_date");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(map(rs));
            }
        }
        return list;
    }

    /**
     * entryId -> 确认记录，便于统计与列表展示。
     */
    public Map<Long, ImprovementCheck> mapAll() throws SQLException {
        Map<Long, ImprovementCheck> map = new LinkedHashMap<>();
        for (ImprovementCheck check : findAll()) {
            map.put(check.entryId(), check);
        }
        return map;
    }

    private ImprovementCheck map(ResultSet rs) throws SQLException {
        return new ImprovementCheck(
                rs.getLong("id"),
                rs.getLong("entry_id"),
                LocalDate.parse(rs.getString("check_date")),
                CheckResult.valueOf(rs.getString("result")),
                rs.getString("note"));
    }
}
