package com.betterloop.service;

import com.betterloop.db.CheckRepository;
import com.betterloop.db.Database;
import com.betterloop.db.EntryRepository;
import com.betterloop.model.CheckResult;
import com.betterloop.model.Entry;
import com.betterloop.model.EntryType;
import com.betterloop.model.ImprovementCheck;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("xlsx 导入导出")
class XlsxServiceTest {

    @TempDir
    Path tempDir;

    private final XlsxService xlsx = new XlsxService();

    private Path workbook(Object[]... rows) throws IOException {
        Path file = tempDir.resolve("in-" + System.nanoTime() + ".xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet(XlsxService.TEMPLATE_SHEET);
            Row header = sheet.createRow(0);
            for (int i = 0; i < XlsxService.HEADERS.size(); i++) {
                header.createCell(i).setCellValue(XlsxService.HEADERS.get(i));
            }
            int rowIndex = 1;
            for (Object[] values : rows) {
                Row row = sheet.createRow(rowIndex++);
                for (int c = 0; c < values.length; c++) {
                    Object value = values[c];
                    row.createCell(c).setCellValue(value == null ? "" : value.toString());
                }
            }
            try (OutputStream out = Files.newOutputStream(file)) {
                wb.write(out);
            }
        }
        return file;
    }

    @Test
    @DisplayName("模板包含标准列头与填写说明")
    void template() throws IOException {
        Path file = tempDir.resolve("template.xlsx");
        xlsx.writeTemplate(file);
        try (XSSFWorkbook wb = new XSSFWorkbook(Files.newInputStream(file))) {
            Sheet sheet = wb.getSheet(XlsxService.TEMPLATE_SHEET);
            Row header = sheet.getRow(0);
            assertEquals("日期", header.getCell(0).getStringCellValue());
            assertEquals("类型", header.getCell(1).getStringCellValue());
            assertEquals("内容", header.getCell(2).getStringCellValue());
            assertEquals("标签", header.getCell(3).getStringCellValue());
            assertEquals("改进结果", header.getCell(4).getStringCellValue());
            assertTrue(wb.getSheet(XlsxService.GUIDE_SHEET) != null);
        }
        assertEquals(0, xlsx.parse(file).rows().size());
    }

    @Test
    @DisplayName("合法行可以解析，标签支持多种分隔符")
    void parseValidRows() throws IOException {
        Path file = workbook(
                new Object[]{"2026-12-01", "做得好", "跑步 3 公里", "作息,运动", ""},
                new Object[]{"2026/12/01", "明日改进", "23 点前睡觉", "作息，情绪", "成功"},
                new Object[]{"2026.12.2", "做得差", "刷手机到 1 点", null, null});

        XlsxService.ParseResult result = xlsx.parse(file);
        assertEquals(3, result.rows().size());
        assertTrue(result.errors().isEmpty());

        XlsxService.EntryRow first = result.rows().get(0);
        assertEquals(LocalDate.of(2026, 12, 1), first.date());
        assertEquals(EntryType.GOOD, first.type());
        assertEquals(List.of("作息", "运动"), first.tags());
        assertNull(first.result());

        XlsxService.EntryRow second = result.rows().get(1);
        assertEquals(List.of("作息", "情绪"), second.tags());
        assertEquals(CheckResult.SUCCESS, second.result());

        assertEquals(EntryType.BAD, result.rows().get(2).type());
        assertTrue(result.rows().get(2).tags().isEmpty());
    }

    @Test
    @DisplayName("非法行被跳过并给出原因")
    void parseInvalidRows() throws IOException {
        Path file = workbook(
                new Object[]{"2026-13-01", "做得好", "日期错误", "", ""},
                new Object[]{"2026-12-01", "随便写的", "类型错误", "", ""},
                new Object[]{"2026-12-01", "做得好", "", "", ""},
                new Object[]{"2026-12-01", "明日改进", "结果错误", "", "不确定"},
                new Object[]{"", "", "", "", ""},
                new Object[]{"2026-12-01", "做得好", "正常一条", "工作", ""});

        XlsxService.ParseResult result = xlsx.parse(file);
        assertEquals(1, result.rows().size());
        assertEquals(4, result.errors().size());
        assertEquals("正常一条", result.rows().get(0).content());
        assertTrue(result.errors().get(0).reason().contains("日期"));
        assertTrue(result.errors().get(1).reason().contains("类型"));
        assertTrue(result.errors().get(2).reason().contains("内容"));
        assertTrue(result.errors().get(3).reason().contains("改进结果"));
        // 行号从 Excel 视角的第 2 行开始
        assertEquals(2, result.errors().get(0).rowNum());
    }

    @Test
    @DisplayName("导出后可以原样导入（往返一致）")
    void exportRoundTrip() throws IOException {
        List<Entry> entries = List.of(
                new Entry(1L, LocalDate.of(2026, 11, 30), EntryType.GOOD, "写完了周报",
                        List.of("工作"), Instant.parse("2026-11-30T10:00:00Z")),
                new Entry(2L, LocalDate.of(2026, 11, 30), EntryType.IMPROVE, "23 点前睡觉",
                        List.of("作息", "情绪"), Instant.parse("2026-11-30T10:05:00Z")));
        Map<Long, ImprovementCheck> checks = Map.of(2L,
                new ImprovementCheck(1L, 2L, LocalDate.of(2026, 12, 1), CheckResult.PARTIAL, "还是拖到 23:30"));

        Path file = tempDir.resolve("export.xlsx");
        xlsx.export(file, entries, checks);

        XlsxService.ParseResult parsed = xlsx.parse(file);
        assertEquals(2, parsed.rows().size());
        assertEquals("写完了周报", parsed.rows().get(0).content());
        assertEquals(List.of("工作"), parsed.rows().get(0).tags());
        assertEquals(CheckResult.PARTIAL, parsed.rows().get(1).result());
        assertEquals(List.of("作息", "情绪"), parsed.rows().get(1).tags());
    }

    @Test
    @DisplayName("导入写库：重复数据跳过，改进结果一起写入")
    void importIntoDatabase() throws Exception {
        try (Database db = new Database(tempDir.resolve("import.db"))) {
            EntryRepository entries = new EntryRepository(db.connection());
            CheckRepository checks = new CheckRepository(db.connection());
            ImportService service = new ImportService(entries, checks);

            Path file = workbook(
                    new Object[]{"2026-12-01", "做得好", "跑步 3 公里", "运动", ""},
                    new Object[]{"2026-12-01", "明日改进", "23 点前睡觉", "作息", "部分成功"},
                    new Object[]{"bad-date", "做得好", "坏行", "", ""});

            XlsxService.ParseResult parsed = xlsx.parse(file);
            ImportService.Summary summary = service.importRows(parsed);
            assertEquals(3, summary.total());
            assertEquals(2, summary.imported());
            assertEquals(0, summary.duplicates());
            assertEquals(1, summary.errors().size());
            assertEquals(2, entries.count());

            Entry improve = entries.findByRange(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1))
                    .stream().filter(e -> e.type() == EntryType.IMPROVE).findFirst().orElseThrow();
            assertEquals(CheckResult.PARTIAL, checks.findByEntry(improve.id()).orElseThrow().result());

            // 再导入一次：全部算重复
            ImportService.Summary again = service.importRows(parsed);
            assertEquals(0, again.imported());
            assertEquals(2, again.duplicates());
            assertEquals(2, entries.count());
        }
    }
}
