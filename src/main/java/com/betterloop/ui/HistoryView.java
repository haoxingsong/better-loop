package com.betterloop.ui;

import com.betterloop.AppContext;
import com.betterloop.model.CheckResult;
import com.betterloop.model.Entry;
import com.betterloop.model.EntryType;
import com.betterloop.model.ImprovementCheck;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 历史页：按日期/关键词/标签/类型筛选，支持编辑与删除。
 */
public class HistoryView extends BorderPane implements Refreshable {

    private final AppContext ctx;
    private final DatePicker fromPicker = new DatePicker(LocalDate.now().minusDays(30));
    private final DatePicker toPicker = new DatePicker(LocalDate.now());
    private final TextField keywordField = new TextField();
    private final ComboBox<String> tagBox = new ComboBox<>();
    private final ComboBox<String> typeBox = new ComboBox<>();
    private final TableView<Entry> table = new TableView<>();
    private final ObservableList<Entry> rows = FXCollections.observableArrayList();
    private final Label summaryLabel = new Label();

    public HistoryView(AppContext ctx) {
        this.ctx = ctx;
        setPadding(new Insets(20, 24, 20, 24));
        setTop(buildTop());
        setCenter(buildTable());
        refresh();
    }

    private Node buildTop() {
        Label title = UiUtils.title("历史记录");
        Label hint = UiUtils.hint("默认显示最近 30 天，可自行调整区间；双击一行可直接编辑。");

        fromPicker.setPrefWidth(150);
        toPicker.setPrefWidth(150);
        keywordField.setPromptText("关键词，例如：手机");
        keywordField.setPrefWidth(180);
        tagBox.setPrefWidth(130);
        typeBox.setPrefWidth(130);
        typeBox.setItems(FXCollections.observableArrayList("全部类型", "做得好", "做得差", "明日改进"));
        typeBox.setValue("全部类型");

        Button searchButton = UiUtils.primary("查询");
        searchButton.setOnAction(e -> doSearch());
        Button resetButton = UiUtils.secondary("重置");
        resetButton.setOnAction(e -> {
            fromPicker.setValue(LocalDate.now().minusDays(30));
            toPicker.setValue(LocalDate.now());
            keywordField.clear();
            tagBox.setValue("全部标签");
            typeBox.setValue("全部类型");
            doSearch();
        });
        keywordField.setOnAction(e -> doSearch());

        HBox filters = new HBox(10,
                new Label("从"), fromPicker, new Label("到"), toPicker,
                keywordField, tagBox, typeBox, searchButton, resetButton);
        filters.setAlignment(Pos.CENTER_LEFT);
        filters.setPadding(new Insets(12, 0, 12, 0));

        HBox header = new HBox(12, title, UiUtils.grow(), summaryLabel);
        header.setAlignment(Pos.CENTER_LEFT);

        VBox top = new VBox(4, header, hint, filters);
        return top;
    }

    private Node buildTable() {
        table.setItems(rows);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label("这个区间还没有记录"));

        TableColumn<Entry, String> dateCol = new TableColumn<>("日期");
        dateCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().date().toString()));
        dateCol.setPrefWidth(110);
        dateCol.setMaxWidth(140);

        TableColumn<Entry, String> typeCol = new TableColumn<>("类型");
        typeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().type().label()));
        typeCol.setPrefWidth(100);
        typeCol.setMaxWidth(120);
        typeCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty ? null : value);
                getStyleClass().removeAll("type-good", "type-bad", "type-improve");
                if (!empty && value != null) {
                    if (value.equals(EntryType.GOOD.label())) {
                        getStyleClass().add("type-good");
                    } else if (value.equals(EntryType.BAD.label())) {
                        getStyleClass().add("type-bad");
                    } else {
                        getStyleClass().add("type-improve");
                    }
                }
            }
        });

        TableColumn<Entry, String> contentCol = new TableColumn<>("内容");
        contentCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().content()));
        contentCol.setPrefWidth(420);

        TableColumn<Entry, String> tagsCol = new TableColumn<>("标签");
        tagsCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().tagsAsText()));
        tagsCol.setPrefWidth(180);

        TableColumn<Entry, String> checkCol = new TableColumn<>("改进结果");
        checkCol.setCellValueFactory(c -> {
            ImprovementCheck check = currentChecks.get(c.getValue().id());
            String text = c.getValue().type() == EntryType.IMPROVE
                    ? (check == null ? "未确认" : check.result().label())
                    : "-";
            return new SimpleStringProperty(text);
        });
        checkCol.setPrefWidth(120);
        checkCol.setMaxWidth(140);

        table.getColumns().addAll(List.of(dateCol, typeCol, contentCol, tagsCol, checkCol));

        table.widthProperty().addListener((obs, oldWidth, newWidth) -> {
            double other = 110 + 100 + 180 + 120;
            contentCol.setPrefWidth(Math.max(260, newWidth.doubleValue() - other - 24));
        });
        contentCol.setPrefWidth(460);
        table.setRowFactory(tv -> {
            javafx.scene.control.TableRow<Entry> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    openEditDialog(row.getItem());
                }
            });
            return row;
        });

        Button editButton = UiUtils.secondary("编辑选中");
        editButton.setOnAction(e -> {
            Entry selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) {
                UiUtils.warn("请先选中一行");
                return;
            }
            openEditDialog(selected);
        });

        Button deleteButton = UiUtils.danger("删除选中");
        deleteButton.setOnAction(e -> deleteSelected());

        HBox actions = new HBox(10, editButton, deleteButton, UiUtils.hint("删除后无法恢复，请谨慎操作"));
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.setPadding(new Insets(12, 0, 0, 0));

        VBox box = new VBox(10, table, actions);
        VBox.setVgrow(table, Priority.ALWAYS);
        return box;
    }

    private Map<Long, ImprovementCheck> currentChecks = Map.of();

    private void deleteSelected() {
        Entry selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) {
            UiUtils.warn("请先选中一行");
            return;
        }
        if (!UiUtils.confirm("删除这条记录？",
                selected.date() + " 的「" + selected.content() + "」将被永久删除，相关改进确认也会一起删除。")) {
            return;
        }
        try {
            ctx.entries().delete(selected.id());
            doSearch();
        } catch (SQLException e) {
            UiUtils.error("删除失败：" + e.getMessage());
        }
    }

    @Override
    public void refresh() {
        reloadTags();
        doSearch();
    }

    private void reloadTags() {
        try {
            List<String> names = ctx.tags().findAllNames();
            String selected = tagBox.getValue();
            tagBox.setItems(FXCollections.observableArrayList(
                    java.util.stream.Stream.concat(java.util.stream.Stream.of("全部标签"), names.stream()).toList()));
            tagBox.setValue(selected != null && (selected.equals("全部标签") || names.contains(selected))
                    ? selected : "全部标签");
        } catch (SQLException e) {
            UiUtils.error("读取标签失败：" + e.getMessage());
        }
    }

    private void doSearch() {
        LocalDate from = fromPicker.getValue() == null ? LocalDate.now().minusDays(30) : fromPicker.getValue();
        LocalDate to = toPicker.getValue() == null ? LocalDate.now() : toPicker.getValue();
        if (from.isAfter(to)) {
            LocalDate tmp = from;
            from = to;
            to = tmp;
            fromPicker.setValue(from);
            toPicker.setValue(to);
        }
        String keyword = keywordField.getText();
        String tag = tagBox.getValue() == null || "全部标签".equals(tagBox.getValue()) ? null : tagBox.getValue();
        EntryType type = EntryType.fromLabel(typeBox.getValue());
        try {
            List<Entry> result = ctx.entries().search(from, to, keyword, tag, type);
            currentChecks = ctx.checks().mapAll();
            rows.setAll(result);
            long improveCount = result.stream().filter(e -> e.type() == EntryType.IMPROVE).count();
            summaryLabel.setText("共 " + result.size() + " 条记录，其中改进项 " + improveCount + " 条");
        } catch (SQLException e) {
            UiUtils.error("查询失败：" + e.getMessage());
        }
    }

    private void openEditDialog(Entry entry) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("编辑记录");
        dialog.setHeaderText(null);
        ButtonType saveType = new ButtonType("保存", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);

        DatePicker datePicker = new DatePicker(entry.date());
        ComboBox<EntryType> typeCombo = new ComboBox<>(FXCollections.observableArrayList(EntryType.values()));
        typeCombo.setValue(entry.type());
        typeCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(EntryType type) {
                return type == null ? "" : type.label();
            }

            @Override
            public EntryType fromString(String string) {
                return EntryType.fromLabel(string);
            }
        });

        TextArea contentArea = new TextArea(entry.content());
        contentArea.setWrapText(true);
        contentArea.setPrefRowCount(3);

        TextField tagsField = new TextField(entry.tagsAsText());
        tagsField.setPromptText("多个标签用逗号分隔，可空");

        ComboBox<CheckResult> resultCombo = new ComboBox<>(FXCollections.observableArrayList(CheckResult.values()));
        resultCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(CheckResult result) {
                return result == null ? "" : result.label();
            }

            @Override
            public CheckResult fromString(String string) {
                return CheckResult.fromLabel(string);
            }
        });
        ImprovementCheck existing = currentChecks.get(entry.id());
        resultCombo.setValue(existing == null ? CheckResult.PENDING : existing.result());
        TextField noteField = new TextField(existing == null ? "" : existing.note());
        noteField.setPromptText("改进备注，可空");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(16));
        grid.addRow(0, new Label("日期"), datePicker);
        grid.addRow(1, new Label("类型"), typeCombo);
        grid.addRow(2, new Label("内容"), contentArea);
        grid.addRow(3, new Label("标签"), tagsField);
        grid.addRow(4, new Label("改进结果"), resultCombo);
        grid.addRow(5, new Label("备注"), noteField);
        GridPane.setHgrow(contentArea, Priority.ALWAYS);
        GridPane.setHgrow(tagsField, Priority.ALWAYS);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().setPrefWidth(520);

        dialog.showAndWait().ifPresent(button -> {
            if (button != saveType) {
                return;
            }
            String content = contentArea.getText() == null ? "" : contentArea.getText().trim();
            if (content.isEmpty()) {
                UiUtils.warn("内容不能为空，修改未保存");
                return;
            }
            try {
                List<String> tags = tagsField.getText() == null || tagsField.getText().isBlank()
                        ? List.of()
                        : List.of(tagsField.getText().split("[,，、;；]"));
                EntryType newType = typeCombo.getValue() == null ? entry.type() : typeCombo.getValue();
                ctx.entries().update(entry.id(), datePicker.getValue(), newType, content, tags);

                CheckResult result = resultCombo.getValue();
                if (newType == EntryType.IMPROVE && result != null && result != CheckResult.PENDING) {
                    ctx.checks().upsert(entry.id(), datePicker.getValue().plusDays(1), result, noteField.getText());
                } else if (newType != EntryType.IMPROVE || result == CheckResult.PENDING) {
                    ctx.checks().deleteByEntry(entry.id());
                }
                doSearch();
            } catch (SQLException e) {
                UiUtils.error("保存失败：" + e.getMessage());
            }
        });
    }
}
