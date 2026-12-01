package com.betterloop.db;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * SQLite 连接与表结构管理。数据库文件默认放在用户目录 ~/.betterloop/betterloop.db。
 */
public class Database implements AutoCloseable {

    public static final List<String> PRESET_TAGS = List.of("作息", "工作", "学习", "运动", "情绪", "饮食", "社交");

    private final Connection connection;
    private final Path path;

    public static Path defaultPath() {
        return Paths.get(System.getProperty("user.home"), ".betterloop", "betterloop.db");
    }

    public static Database openDefault() throws SQLException {
        return new Database(defaultPath());
    }

    public Database(Path dbPath) throws SQLException {
        this.path = dbPath.toAbsolutePath();
        try {
            Path parent = this.path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("无法创建数据库目录: " + this.path.getParent(), e);
        }
        this.connection = DriverManager.getConnection("jdbc:sqlite:" + this.path);
        initSchema();
        seedPresetTags();
    }

    public Connection connection() {
        return connection;
    }

    public Path path() {
        return path;
    }

    private void initSchema() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS entry (
                        id         INTEGER PRIMARY KEY AUTOINCREMENT,
                        entry_date TEXT    NOT NULL,
                        type       TEXT    NOT NULL,
                        content    TEXT    NOT NULL,
                        created_at TEXT    NOT NULL
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS entry_tag (
                        entry_id INTEGER NOT NULL,
                        tag      TEXT    NOT NULL,
                        PRIMARY KEY (entry_id, tag),
                        FOREIGN KEY (entry_id) REFERENCES entry (id) ON DELETE CASCADE
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS improvement_check (
                        id         INTEGER PRIMARY KEY AUTOINCREMENT,
                        entry_id   INTEGER NOT NULL UNIQUE,
                        check_date TEXT    NOT NULL,
                        result     TEXT    NOT NULL,
                        note       TEXT    NOT NULL DEFAULT '',
                        FOREIGN KEY (entry_id) REFERENCES entry (id) ON DELETE CASCADE
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS tag (
                        name   TEXT PRIMARY KEY,
                        preset INTEGER NOT NULL DEFAULT 0
                    )
                    """);
            st.execute("CREATE UNIQUE INDEX IF NOT EXISTS ux_entry_date_type_content ON entry (entry_date, type, content)");
            st.execute("CREATE INDEX IF NOT EXISTS ix_entry_date ON entry (entry_date)");
            st.execute("CREATE INDEX IF NOT EXISTS ix_check_date ON improvement_check (check_date)");
        }
    }

    private void seedPresetTags() throws SQLException {
        String sql = "INSERT OR IGNORE INTO tag (name, preset) VALUES (?, 1)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (String tag : PRESET_TAGS) {
                ps.setString(1, tag);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    @Override
    public void close() {
        try {
            if (!connection.isClosed()) {
                connection.close();
            }
        } catch (SQLException ignored) {
            // 关闭失败无需向上传播
        }
    }
}
