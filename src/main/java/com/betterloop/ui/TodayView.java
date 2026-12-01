package com.betterloop.ui;

import com.betterloop.AppContext;
import com.betterloop.model.CheckResult;
import com.betterloop.model.Entry;
import com.betterloop.model.EntryType;
import com.betterloop.model.ImprovementCheck;
import com.betterloop.model.PendingImprovement;
import javafx.animation.PauseTransition;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 今日工作台：三类录入、昨日改进待确认、按日期补记。
 */
public class TodayView extends BorderPane implements Refreshable {

    private final AppContext ctx;
    private final DatePicker datePicker = new DatePicker(LocalDate.now());
    private final Label statusLabel = new Label();
    private final Label pendingTitle = new Label("昨日改进待确认");
    private final VBox pendingBox = new VBox(8);
    private final Map<EntryType, EditorCard> editors = new EnumMap<>(EntryType.class);

    public TodayView(AppContext ctx) {
        this.ctx = ctx;
        setPadding(new Insets(20, 24, 20, 24));
        setTop(buildHeader());
        setCenter(buildBody());
        refresh();
    }

    private Node buildHeader() {
        Label title = UiUtils.title("今日工作台");
        Label dateHint = UiUtils.hint("默认今天，也可以选一个过去的日期补记。");

        datePicker.setOnAction(e -> refresh());
        Button todayButton = UiUtils.secondary("回到今天");
        todayButton.setOnAction(e -> {
            datePicker.setValue(LocalDate.now());
            refresh();
        });

        statusLabel.getStyleClass().add("status-label");

        HBox topRow = new HBox(12, title, UiUtils.grow(), statusLabel);
        topRow.setAlignment(Pos.CENTER_LEFT);

        HBox dateRow = new HBox(10, new Label("记录日期"), datePicker, todayButton, dateHint);
        dateRow.setAlignment(Pos.CENTER_LEFT);
        dateRow.setPadding(new Insets(10, 0, 14, 0));

        VBox header = new VBox(4, topRow, dateRow);
        return header;
    }

    private Node buildBody() {
        pendingTitle.getStyleClass().add("card-title");
        VBox pendingCard = new VBox(10, pendingTitle, pendingBox);
        pendingCard.getStyleClass().addAll("card", "pending-card");
        pendingCard.setPadding(new Insets(16));

        VBox host = new VBox(16, pendingCard);
        for (EntryType type : EntryType.values()) {
            EditorCard card = new EditorCard(type);
            editors.put(type, card);
            host.getChildren().add(card);
        }
        host.setPadding(new Insets(0, 2, 20, 2));

        ScrollPane scroll = new ScrollPane(host);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: transparent;");
        scroll.getStyleClass().add("page-scroll");
        return scroll;
    }

    @Override
    public void refresh() {
        LocalDate date = datePicker.getValue() == null ? LocalDate.now() : datePicker.getValue();
        try {
            List<String> tagNames = ctx.tags().findAllNames();
            List<Entry> dayEntries = ctx.entries().findByDate(date);
            Map<Long, ImprovementCheck> checks = ctx.checks().mapAll();
            for (EditorCard card : editors.values()) {
                card.refreshTags(tagNames);
                card.refreshEntries(dayEntries, checks);
            }
            refreshPending(date);
            statusLabel.setText("当天共 " + dayEntries.size() + " 条记录");
        } catch (SQLException e) {
            UiUtils.error("读取数据失败：" + e.getMessage());
        }
    }

    private void refreshPending(LocalDate date) throws SQLException {
        List<Entry> unchecked = ctx.entries().findUncheckedImprovementsBefore(date);
        pendingBox.getChildren().clear();
        pendingTitle.setText(unchecked.isEmpty()
                ? "昨日改进待确认"
                : "昨日改进待确认（" + unchecked.size() + " 项）");
        if (unchecked.isEmpty()) {
            pendingBox.getChildren().add(UiUtils.hint("没有积压的改进项，昨天的计划已经处理完了 👍"));
            return;
        }
        for (Entry entry : unchecked) {
            pendingBox.getChildren().add(pendingRow(PendingImprovement.of(entry, date)));
        }
    }

    private Node pendingRow(PendingImprovement pending) {
        Entry entry = pending.entry();
        Label content = new Label(entry.content());
        content.setWrapText(true);
        content.getStyleClass().add("pending-content");
        HBox.setHgrow(content, Priority.ALWAYS);
        content.setMaxWidth(Double.MAX_VALUE);

        Label meta = new Label(entry.date() + " · " + pending.describeWaiting());
        meta.getStyleClass().add("hint");

        ComboBox<CheckResult> resultBox = new ComboBox<>(FXCollections.observableArrayList(
                CheckResult.SUCCESS, CheckResult.PARTIAL, CheckResult.FAILED));
        resultBox.setValue(CheckResult.SUCCESS);
        resultBox.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(CheckResult result) {
                return result == null ? "" : result.label();
            }

            @Override
            public CheckResult fromString(String string) {
                return CheckResult.fromLabel(string);
            }
        });

        TextField noteField = new TextField();
        noteField.setPromptText("备注，例如：昨晚 23:40 才睡");
        HBox.setHgrow(noteField, Priority.ALWAYS);

        Button confirmButton = UiUtils.primary("确认");
        confirmButton.setOnAction(e -> {
            try {
                CheckResult result = resultBox.getValue();
                ctx.checks().upsert(entry.id(), currentDate(), result, noteField.getText());
                flash("已记录：" + entry.content() + " → " + result.label());
                refresh();
            } catch (SQLException ex) {
                UiUtils.error("保存确认结果失败：" + ex.getMessage());
            }
        });

        HBox top = new HBox(10, content, meta);
        top.setAlignment(Pos.CENTER_LEFT);
        HBox bottom = new HBox(10, resultBox, noteField, confirmButton);
        bottom.setAlignment(Pos.CENTER_LEFT);

        VBox row = new VBox(8, top, bottom);
        row.getStyleClass().add("pending-row");
        return row;
    }

    private LocalDate currentDate() {
        return datePicker.getValue() == null ? LocalDate.now() : datePicker.getValue();
    }

    private void flash(String message) {
        statusLabel.setText(message);
        PauseTransition pause = new PauseTransition(Duration.seconds(4));
        pause.setOnFinished(e -> statusLabel.setText("当天共 " + countToday() + " 条记录"));
        pause.play();
    }

    private int countToday() {
        try {
            return ctx.entries().findByDate(currentDate()).size();
        } catch (SQLException e) {
            return 0;
        }
    }

    /**
     * 单个类型的录入卡片。
     */
    private final class EditorCard extends VBox {

        private final EntryType type;
        private final TextArea input = new TextArea();
        private final FlowPane tagPane = new FlowPane(8, 6);
        private final VBox listBox = new VBox(6);
        private final List<CheckBox> tagChecks = new ArrayList<>();

        EditorCard(EntryType type) {
            this.type = type;
            setSpacing(10);
            getStyleClass().add("card");
            setPadding(new Insets(16));

            Label title = new Label(typeTitle());
            title.getStyleClass().add("card-title");

            input.setPromptText(promptText());
            input.setWrapText(true);
            input.setPrefRowCount(2);

            Button addButton = UiUtils.primary("添加记录");
            addButton.setOnAction(e -> addEntry());
            HBox actions = new HBox(12, addButton, UiUtils.hint("可勾选多个标签，也可以留空"));
            actions.setAlignment(Pos.CENTER_LEFT);

            listBox.setSpacing(6);
            getChildren().addAll(title, input, tagPane, actions, new Separator(), listBox);
        }

        private String typeTitle() {
            return switch (type) {
                case GOOD -> "今天做得好的";
                case BAD -> "今天做得差的";
                case IMPROVE -> "明天需要改进的";
            };
        }

        private String promptText() {
            return switch (type) {
                case GOOD -> "例如：早上 7 点起床，跑步 3 公里";
                case BAD -> "例如：刷短视频到 1 点，早上起不来";
                case IMPROVE -> "例如：23:00 前放下手机，睡前不刷屏";
            };
        }

        void refreshTags(List<String> names) {
            List<String> selected = selectedTags();
            tagChecks.clear();
            tagPane.getChildren().clear();
            for (String name : names) {
                CheckBox box = new CheckBox(name);
                box.setSelected(selected.contains(name));
                tagChecks.add(box);
                tagPane.getChildren().add(box);
            }
        }

        private List<String> selectedTags() {
            List<String> selected = new ArrayList<>();
            for (CheckBox box : tagChecks) {
                if (box.isSelected()) {
                    selected.add(box.getText());
                }
            }
            return selected;
        }

        void refreshEntries(List<Entry> dayEntries, Map<Long, ImprovementCheck> checks) {
            listBox.getChildren().clear();
            List<Entry> mine = dayEntries.stream().filter(e -> e.type() == type).toList();
            if (mine.isEmpty()) {
                listBox.getChildren().add(UiUtils.hint("还没有记录"));
                return;
            }
            for (Entry entry : mine) {
                listBox.getChildren().add(entryRow(entry, checks.get(entry.id())));
            }
        }

        private Node entryRow(Entry entry, ImprovementCheck check) {
            Label content = new Label(entry.content());
            content.setWrapText(true);
            content.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(content, Priority.ALWAYS);

            HBox tags = new HBox(6);
            for (String tag : entry.tags()) {
                Label chip = new Label(tag);
                chip.getStyleClass().add("tag-chip");
                tags.getChildren().add(chip);
            }

            Button deleteButton = UiUtils.danger("删除");
            deleteButton.setOnAction(e -> {
                if (!UiUtils.confirm("删除这条记录？", entry.date() + " 的「" + entry.content() + "」将被永久删除。")) {
                    return;
                }
                try {
                    ctx.entries().delete(entry.id());
                    flash("已删除一条记录");
                    refresh();
                } catch (SQLException ex) {
                    UiUtils.error("删除失败：" + ex.getMessage());
                }
            });

            Label checkLabel = new Label();
            if (check != null) {
                checkLabel.setText("改进结果：" + check.result().label()
                        + (check.note().isBlank() ? "" : "（" + check.note() + "）"));
                checkLabel.getStyleClass().add("check-label");
            }

            HBox right = new HBox(8, tags, checkLabel, deleteButton);
            right.setAlignment(Pos.CENTER_RIGHT);

            HBox row = new HBox(10, content, right);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("entry-row");
            return row;
        }

        private void addEntry() {
            String content = input.getText() == null ? "" : input.getText().trim();
            if (content.isEmpty()) {
                UiUtils.warn("内容不能为空");
                return;
            }
            try {
                ctx.entries().insert(currentDate(), type, content, selectedTags());
                input.clear();
                for (CheckBox box : tagChecks) {
                    box.setSelected(false);
                }
                flash("已添加：" + content);
                refresh();
            } catch (SQLException ex) {
                UiUtils.error("保存记录失败：" + ex.getMessage());
            }
        }

        private Region spacer() {
            return UiUtils.grow();
        }
    }
}
