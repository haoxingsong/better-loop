package com.betterloop.db;

import com.betterloop.model.Tag;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * 标签仓储：预置标签随初始化写入，支持自定义增删。
 */
public class TagRepository {

    private final Connection conn;

    public TagRepository(Connection conn) {
        this.conn = conn;
    }

    public List<Tag> findAll() throws SQLException {
        List<Tag> tags = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT name, preset FROM tag ORDER BY preset DESC, name");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                tags.add(new Tag(rs.getString("name"), rs.getInt("preset") == 1));
            }
        }
        return tags;
    }

    public List<String> findAllNames() throws SQLException {
        return findAll().stream().map(Tag::name).toList();
    }

    public boolean exists(String name) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM tag WHERE name = ?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public void add(String name) throws SQLException {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("标签名不能为空");
        }
        try (PreparedStatement ps = conn.prepareStatement("INSERT OR IGNORE INTO tag (name, preset) VALUES (?, 0)")) {
            ps.setString(1, trimmed);
            ps.executeUpdate();
        }
    }

    /**
     * 删除标签，同时把该标签从所有记录上移除，记录本身保留。
     */
    public void delete(String name) throws SQLException {
        boolean autoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM entry_tag WHERE tag = ?")) {
                ps.setString(1, name);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM tag WHERE name = ?")) {
                ps.setString(1, name);
                ps.executeUpdate();
            }
            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(autoCommit);
        }
    }
}
