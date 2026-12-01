package com.betterloop.service;

import com.betterloop.model.CheckResult;
import com.betterloop.model.Entry;
import com.betterloop.model.EntryType;
import com.betterloop.model.ImprovementCheck;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * xlsx 模板生成、导入解析与导出。
 *
 * <p>列顺序固定为：日期 | 类型 | 内容 | 标签 | 改进结果。</p>
 */
public final class XlsxService {

    public static final List<String> HEADERS = List.of("日期", "类型", "内容", "标签", "改进结果");
    public static final String TEMPLATE_SHEET = "记录";
    public static final String GUIDE_SHEET = "填写说明";

    private static final List<DateTimeFormatter> EXTRA_DATE_FORMATS = List.of(
            DateTimeFormatter.ofPattern("yyyy-M-d"),
            DateTimeFormatter.ofPattern("yyyy/M/d"),
            DateTimeFormatter.ofPattern("yyyy.M.d"),
            DateTimeFormatter.ofPattern("yyyy年M月d日"));

    public record EntryRow(int rowNum, LocalDate date, EntryType type, String content,
                      List<String> tags, CheckResult result) {
    }

    public record RowError(int rowNum, String reason) {
    }

    public record ParseResult(List<EntryRow> rows, List<RowError> errors) {
        public int totalRows() {
            return rows.size() + errors.size();
        }
    }

    public void writeTemplate(Path path) throws IOException {
        try (OutputStream out = Files.newOutputStream(path)) {
            writeTemplate(out);
        }
    }

    public void writeTemplate(OutputStream out) throws IOException {
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet(TEMPLATE_SHEET);
            createHeader(workbook, sheet);
            sheet.createFreezePane(0, 1);

            Sheet guide = workbook.createSheet(GUIDE_SHEET);
            String[][] guideRows = {
                    {"列名", "填写规则"},
                    {"日期", "必填，格式 yyyy-MM-dd，例如 2026-12-01"},
                    {"类型", "必填，只能填 做得好 / 做得差 / 明日改进"},
                    {"内容", "必填，一条记录一行，不要留空"},
                    {"标签", "可空，多个标签用逗号分隔，例如 作息,运动"},
                    {"改进结果", "可空，只对“明日改进”有效，可填 成功 / 部分成功 / 失败"}};
            for (int i = 0; i < guideRows.length; i++) {
                Row row = guide.createRow(i);
                for (int j = 0; j < guideRows[i].length; j++) {
                    row.createCell(j).setCellValue(guideRows[i][j]);
                }
            }
            guide.setColumnWidth(0, 20 * 256);
            guide.setColumnWidth(1, 60 * 256);
            workbook.write(out);
        }
    }

    public void export(Path path, List<Entry> entries, Map<Long, ImprovementCheck> checks) throws IOException {
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet(TEMPLATE_SHEET);
            createHeader(workbook, sheet);
            sheet.createFreezePane(0, 1);

            int rowIndex = 1;
            for (Entry entry : entries) {
                Row row = sheet.createRow(rowIndex++);
                row.createCell(0).setCellValue(entry.date().toString());
                row.createCell(1).setCellValue(entry.type().label());
                row.createCell(2).setCellValue(entry.content());
                row.createCell(3).setCellValue(String.join(",", entry.tags()));
                ImprovementCheck check = checks.get(entry.id());
                String result = check == null ? "" : check.result().label();
                row.createCell(4).setCellValue(result);
            }
            for (int i = 0; i < HEADERS.size(); i++) {
                sheet.setColumnWidth(i, (i == 2 ? 60 : 18) * 256);
            }
            try (OutputStream out = Files.newOutputStream(path)) {
                workbook.write(out);
            }
        }
    }

    private void createHeader(Workbook workbook, Sheet sheet) {
        CellStyle style = workbook.createCellStyle();
        Font font = workbook.createFont();
        font.setBold(true);
        style.setFont(font);

        Row header = sheet.createRow(0);
        for (int i = 0; i < HEADERS.size(); i++) {
            Cell cell = header.createCell(i);
            cell.setCellValue(HEADERS.get(i));
            cell.setCellStyle(style);
            sheet.setColumnWidth(i, 18 * 256);
        }
    }

    public ParseResult parse(Path path) throws IOException {
        List<EntryRow> rows = new ArrayList<>();
        List<RowError> errors = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();

        try (Workbook workbook = new XSSFWorkbook(Files.newInputStream(path))) {
            Sheet sheet = workbook.getSheet(TEMPLATE_SHEET);
            if (sheet == null) {
                sheet = workbook.getSheetAt(0);
            }
            int lastRow = sheet.getLastRowNum();
            for (int i = 1; i <= lastRow; i++) {
                Row row = sheet.getRow(i);
                if (row == null || isBlank(row, formatter)) {
                    continue;
                }
                int rowNumber = i + 1;
                String dateText = cellText(row, 0, formatter);
                String typeText = cellText(row, 1, formatter);
                String content = cellText(row, 2, formatter);
                String tagsText = cellText(row, 3, formatter);
                String resultText = cellText(row, 4, formatter);

                LocalDate date = readDate(row.getCell(0), dateText, formatter);
                if (date == null) {
                    errors.add(new RowError(rowNumber, "日期无法识别：" + (dateText.isEmpty() ? "（空）" : dateText)));
                    continue;
                }
                EntryType type = EntryType.fromLabel(typeText);
                if (type == null) {
                    errors.add(new RowError(rowNumber, "类型无法识别：" + (typeText.isEmpty() ? "（空）" : typeText)
                            + "，应为 做得好 / 做得差 / 明日改进"));
                    continue;
                }
                if (content.isEmpty()) {
                    errors.add(new RowError(rowNumber, "内容不能为空"));
                    continue;
                }
                CheckResult result = null;
                if (!resultText.isEmpty()) {
                    result = CheckResult.fromLabel(resultText);
                    if (result == null) {
                        errors.add(new RowError(rowNumber, "改进结果无法识别：" + resultText
                                + "，应为 成功 / 部分成功 / 失败"));
                        continue;
                    }
                    if (type != EntryType.IMPROVE) {
                        result = null;
                    }
                }
                rows.add(new EntryRow(rowNumber, date, type, content, splitTags(tagsText), result));
            }
        }
        return new ParseResult(rows, errors);
    }

    private boolean isBlank(Row row, DataFormatter formatter) {
        for (int i = 0; i < HEADERS.size(); i++) {
            if (!cellText(row, i, formatter).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private String cellText(Row row, int index, DataFormatter formatter) {
        Cell cell = row.getCell(index);
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return "";
        }
        return formatter.formatCellValue(cell).trim();
    }

    private LocalDate readDate(Cell cell, String text, DataFormatter formatter) {
        if (cell != null && cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue().toLocalDate();
        }
        if (text.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException ignored) {
            for (DateTimeFormatter format : EXTRA_DATE_FORMATS) {
                try {
                    return LocalDate.parse(text, format);
                } catch (DateTimeParseException ignoredAgain) {
                    // 继续尝试下一种格式
                }
            }
        }
        return null;
    }

    public static List<String> splitTags(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        LinkedHashSet<String> tags = new LinkedHashSet<>();
        for (String part : text.split("[,，、;；|]")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                tags.add(trimmed);
            }
        }
        return List.copyOf(tags);
    }
}
