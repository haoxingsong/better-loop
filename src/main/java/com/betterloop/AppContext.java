package com.betterloop;

import com.betterloop.db.CheckRepository;
import com.betterloop.db.Database;
import com.betterloop.db.EntryRepository;
import com.betterloop.db.TagRepository;
import com.betterloop.service.AiAnalysisService;
import com.betterloop.service.SettingsService;
import com.betterloop.update.UpdateService;

import java.nio.file.Path;
import java.sql.SQLException;

/**
 * 应用上下文：持有数据库连接、各仓储与服务，供所有页面共享。
 */
public class AppContext implements AutoCloseable {

    private final Database database;
    private final EntryRepository entryRepository;
    private final TagRepository tagRepository;
    private final CheckRepository checkRepository;
    private final SettingsService settingsService;
    private final AiAnalysisService aiAnalysisService;
    private final UpdateService updateService;

    public static Path defaultDbPath() {
        return Database.defaultPath();
    }

    public AppContext(Path dbPath) throws SQLException {
        this.database = new Database(dbPath);
        this.entryRepository = new EntryRepository(database.connection());
        this.tagRepository = new TagRepository(database.connection());
        this.checkRepository = new CheckRepository(database.connection());
        this.settingsService = new SettingsService();
        this.aiAnalysisService = new AiAnalysisService();
        this.updateService = new UpdateService();
    }

    public Database database() {
        return database;
    }

    public Path dbPath() {
        return database.path();
    }

    public EntryRepository entries() {
        return entryRepository;
    }

    public TagRepository tags() {
        return tagRepository;
    }

    public CheckRepository checks() {
        return checkRepository;
    }

    public SettingsService settings() {
        return settingsService;
    }

    public AiAnalysisService ai() {
        return aiAnalysisService;
    }

    public UpdateService updater() {
        return updateService;
    }

    @Override
    public void close() {
        database.close();
    }
}
