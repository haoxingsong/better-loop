package com.betterloop.ui;

import com.betterloop.AppContext;
import com.betterloop.model.Entry;
import com.betterloop.model.ImprovementCheck;
import com.betterloop.service.ImportService;
import com.betterloop.service.XlsxService;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * 导入导出页：模板下载、xlsx 导入与按时间段导出。
 */
public class ImportExportView extends BorderPane implements Refreshable {

    private static final DateTimeFormatter TIME_STAMP = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private final AppContext ctx;
    private final XlsxService xlsx = new XlsxService();
    private final ImportService importService;
    private final DatePicker fromPicker = new DatePicker(LocalDate.now().minusDays(29));
    private final DatePicker toPicker = new DatePicker(LocalDate.now());
    private final TextArea logArea = new TextArea();

    public ImportExportView(AppContext ctx) {
        this.ctx = ctx;
        this.importService = new ImportService(ctx.entries(), ctx.checks());
        setPadding(new Insets(20, 24, 20, 24));
        setTop(buildTop());
        setCenter(buildBody());
    }

    private Node buildTop() {
        Label title = UiUtils.title("导入导出");
        return new VBox(2, title,
                UiUtils.hint("用 xlsx 备份、迁移或批量补录；导入会自动跳过重复记录并汇总失败行。"));
    }

    private Node buildBody() {
        VBox host = new VBox(16, templateCard(), importCard(), exportCard(), logCard());
        host.setPadding(new Insets(14, 2, 20, 2));
        ScrollPane scroll = new ScrollPane(host);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: transparent;");
        scroll.getStyleClass().add("page-scroll");
        return scroll;
    }

    private VBox templateCard() {
        Button download = UiUtils.primary("下载导入模板");
        download.setOnAction(e -> downloadTemplate());

        VBox card = UiUtils.card("第一步：模板",
                UiUtils.hint("模板列为：日期(yyyy-MM-dd) | 类型(做得好/做得差/明日改进) | 内容 | 标签(逗号分隔，可空) | 改进结果(成功/部分成功/失败，可空)"),
                new HBox(10, download));
        return card;
    }

    private VBox importCard() {
        Button choose = UiUtils.primary("选择 xlsx 并导入");
        choose.setOnAction(e -> importFile());
        HBox row = new HBox(10, choose, UiUtils.hint("重复数据（同日期 + 同类型 + 同内容）会自动跳过"));
        row.setAlignment(Pos.CENTER_LEFT);
        return UiUtils.card("第二步：导入", row);
    }

    private VBox exportCard() {
        fromPicker.setPrefWidth(150);
        toPicker.setPrefWidth(150);
        Button export = UiUtils.primary("导出为 xlsx");
        export.setOnAction(e -> exportFile());
        HBox row = new HBox(10, new Label("从"), fromPicker, new Label("到"), toPicker, export);
        row.setAlignment(Pos.CENTER_LEFT);
        return UiUtils.card("导出 / 备份", UiUtils.hint("导出内容与导入模板格式一致，可直接用于迁移或还原。"), row);
    }

    private VBox logCard() {
        logArea.setEditable(false);
        logArea.setWrapText(true);
        logArea.setPrefRowCount(8);
        logArea.setPromptText("导入 / 导出的结果会显示在这里");
        return UiUtils.card("处理结果", logArea);
    }

    private void downloadTemplate() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("保存导入模板");
        chooser.setInitialFileName("betterloop-导入模板.xlsx");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Excel 工作簿", "*.xlsx"));
        File file = chooser.showSaveDialog(getScene() == null ? null : getScene().getWindow());
        if (file == null) {
            return;
        }
        try {
            xlsx.writeTemplate(file.toPath());
            log("模板已保存：" + file.getAbsolutePath());
            UiUtils.info("模板已保存到：\n" + file.getAbsolutePath());
        } catch (IOException e) {
            UiUtils.error("生成模板失败：" + e.getMessage());
        }
    }

    private void importFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("选择要导入的 xlsx");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Excel 工作簿", "*.xlsx"));
        File file = chooser.showOpenDialog(getScene() == null ? null : getScene().getWindow());
        if (file == null) {
            return;
        }
        try {
            XlsxService.ParseResult parsed = xlsx.parse(file.toPath());
            if (parsed.totalRows() == 0) {
                UiUtils.warn("这个文件里没有可导入的数据行");
                return;
            }
            ImportService.Summary summary = importService.importRows(parsed);
            StringBuilder sb = new StringBuilder();
            sb.append("文件：").append(file.getName()).append('\n');
            sb.append(summary.describe());
            if (!summary.errors().isEmpty()) {
                sb.append('\n');
                for (String error : summary.errors()) {
                    sb.append("  · ").append(error).append('\n');
                }
            }
            log(sb.toString());
            if (summary.errors().isEmpty()) {
                UiUtils.info(summary.describe());
            } else {
                UiUtils.warn(summary.describe() + "\n失败行的原因见“处理结果”。");
            }
        } catch (IOException e) {
            UiUtils.error("读取文件失败：" + e.getMessage());
        } catch (SQLException e) {
            UiUtils.error("写入数据库失败：" + e.getMessage());
        }
    }

    private void exportFile() {
        LocalDate from = fromPicker.getValue() == null ? LocalDate.now().minusDays(29) : fromPicker.getValue();
        LocalDate to = toPicker.getValue() == null ? LocalDate.now() : toPicker.getValue();
        if (from.isAfter(to)) {
            LocalDate tmp = from;
            from = to;
            to = tmp;
        }
        try {
            List<Entry> entries = ctx.entries().findByRange(from, to);
            if (entries.isEmpty()) {
                UiUtils.warn("这个时间段没有记录，先补几条再来导出吧");
                return;
            }
            FileChooser chooser = new FileChooser();
            chooser.setTitle("导出 xlsx");
            chooser.setInitialFileName("betterloop-" + from + "_" + to + ".xlsx");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Excel 工作簿", "*.xlsx"));
            File file = chooser.showSaveDialog(getScene() == null ? null : getScene().getWindow());
            if (file == null) {
                return;
            }
            Map<Long, ImprovementCheck> checks = ctx.checks().mapAll();
            xlsx.export(file.toPath(), entries, checks);
            log("已导出 " + entries.size() + " 条记录到：" + file.getAbsolutePath());
            UiUtils.info("已导出 " + entries.size() + " 条记录：\n" + file.getAbsolutePath());
        } catch (SQLException e) {
            UiUtils.error("读取记录失败：" + e.getMessage());
        } catch (IOException e) {
            UiUtils.error("导出失败：" + e.getMessage());
        }
    }

    private void log(String message) {
        logArea.setText(java.time.LocalTime.now().format(TIME_STAMP) + "  " + message);
    }

    @Override
    public void refresh() {
        // 无需刷新数据，导出时按需读取
    }
}
