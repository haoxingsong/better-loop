package com.betterloop.service;

import com.betterloop.db.CheckRepository;
import com.betterloop.db.EntryRepository;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 导入服务：把解析后的行写入数据库，自动跳过重复数据。
 */
public class ImportService {

    private final EntryRepository entries;
    private final CheckRepository checks;

    public ImportService(EntryRepository entries, CheckRepository checks) {
        this.entries = entries;
        this.checks = checks;
    }

    public record Summary(int total, int imported, int duplicates, List<String> errors) {
        public String describe() {
            StringBuilder sb = new StringBuilder();
            sb.append("共读取 ").append(total).append(" 行：成功导入 ").append(imported).append(" 条");
            if (duplicates > 0) {
                sb.append("，跳过重复 ").append(duplicates).append(" 条");
            }
            if (!errors.isEmpty()) {
                sb.append("，失败 ").append(errors.size()).append(" 行");
            }
            return sb.toString();
        }
    }

    public Summary importRows(XlsxService.ParseResult parsed) throws SQLException {
        int imported = 0;
        int duplicates = 0;
        List<String> errors = new ArrayList<>();
        for (XlsxService.RowError error : parsed.errors()) {
            errors.add("第 " + error.rowNum() + " 行：" + error.reason());
        }
        for (XlsxService.EntryRow row : parsed.rows()) {
            Optional<Long> id = entries.insertIfAbsent(row.date(), row.type(), row.content(), row.tags());
            if (id.isEmpty()) {
                duplicates++;
                continue;
            }
            imported++;
            if (row.result() != null && row.result().isConfirmed()) {
                checks.upsert(id.get(), row.date().plusDays(1), row.result(), "");
            }
        }
        errors.sort(String::compareTo);
        return new Summary(parsed.totalRows(), imported, duplicates, errors);
    }
}
