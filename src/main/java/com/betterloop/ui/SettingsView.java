package com.betterloop.ui;

import com.betterloop.AppContext;
import com.betterloop.model.Settings;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.sql.SQLException;

/**
 * 设置页：标签管理、AI 配置、数据库位置。
 */
public class SettingsView extends BorderPane implements Refreshable {

    private final AppContext ctx;
    private final ListView<String> tagList = new ListView<>();
    private final TextField newTagField = new TextField();
    private final CheckBox aiEnabled = new CheckBox("启用 AI 深度分析（联网，调用第三方 API）");
    private final TextField baseUrlField = new TextField();
    private final PasswordField apiKeyField = new PasswordField();
    private final TextField modelField = new TextField();
    private final Label aiStatus = new Label();
    private final Label tagStatus = new Label();

    public SettingsView(AppContext ctx) {
        this.ctx = ctx;
        setPadding(new Insets(20, 24, 20, 24));
        setTop(new VBox(2, UiUtils.title("设置"),
                UiUtils.hint("标签与 AI 配置都只保存在本机，不会随代码仓库同步。")));
        setCenter(buildBody());
        refresh();
    }

    private Node buildBody() {
        VBox host = new VBox(16, tagCard(), aiCard(), databaseCard());
        host.setPadding(new Insets(14, 2, 20, 2));

        ScrollPane scroll = new ScrollPane(host);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: transparent;");
        scroll.getStyleClass().add("page-scroll");
        return scroll;
    }

    private VBox tagCard() {
        tagList.setPrefHeight(220);
        newTagField.setPromptText("新增标签，例如：阅读");
        newTagField.setPrefWidth(220);

        Button addButton = UiUtils.primary("添加标签");
        addButton.setOnAction(e -> addTag());
        Button deleteButton = UiUtils.secondary("删除选中标签");
        deleteButton.setOnAction(e -> deleteTag());

        HBox inputRow = new HBox(10, newTagField, addButton, deleteButton);
        inputRow.setAlignment(Pos.CENTER_LEFT);

        VBox box = UiUtils.card("标签管理",
                UiUtils.hint("预置标签：作息、工作、学习、运动、情绪、饮食、社交；删除标签不会删除记录本身。"),
                tagList, inputRow, tagStatus);
        VBox.setVgrow(tagList, Priority.ALWAYS);
        return box;
    }

    private VBox aiCard() {
        baseUrlField.setPrefWidth(360);
        apiKeyField.setPrefWidth(360);
        apiKeyField.setPromptText("sk-...");
        modelField.setPrefWidth(360);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.addRow(0, new Label("Base URL"), baseUrlField);
        grid.addRow(1, new Label("API Key"), apiKeyField);
        grid.addRow(2, new Label("模型名"), modelField);

        Button saveButton = UiUtils.primary("保存配置");
        saveButton.setOnAction(e -> saveSettings());
        Button testButton = UiUtils.secondary("测试连接");
        testButton.setOnAction(e -> testConnection(testButton));
        HBox buttons = new HBox(10, saveButton, testButton, aiStatus);
        buttons.setAlignment(Pos.CENTER_LEFT);

        return UiUtils.card("AI 深度分析（可选）",
                UiUtils.hint("兼容 OpenAI 接口格式，例如 DeepSeek：https://api.deepseek.com/v1 + deepseek-chat。"),
                UiUtils.hint("API Key 只写入本机 ~/.betterloop/config.properties，该文件已被 .gitignore 排除。"),
                aiEnabled, grid, buttons);
    }

    private VBox databaseCard() {
        Label path = new Label(ctx.dbPath().toString());
        path.getStyleClass().add("hint");
        path.setWrapText(true);

        Button openFolder = UiUtils.secondary("打开所在文件夹");
        openFolder.setOnAction(e -> openDataFolder());

        return UiUtils.card("数据存储",
                UiUtils.hint("数据库文件位置（备份时复制这个文件即可）："),
                path,
                new HBox(10, openFolder));
    }

    @Override
    public void refresh() {
        try {
            tagList.getItems().setAll(ctx.tags().findAllNames());
        } catch (SQLException e) {
            UiUtils.error("读取标签失败：" + e.getMessage());
        }
        Settings settings = ctx.settings().load();
        aiEnabled.setSelected(settings.aiEnabled());
        baseUrlField.setText(settings.baseUrl());
        apiKeyField.setText(settings.apiKey());
        modelField.setText(settings.model());
        aiStatus.setText(settings.usable() ? "已配置（Key：" + settings.maskedKey() + "）" : "未启用");
    }

    private void addTag() {
        String name = newTagField.getText() == null ? "" : newTagField.getText().trim();
        if (name.isEmpty()) {
            UiUtils.warn("标签名不能为空");
            return;
        }
        try {
            if (ctx.tags().exists(name)) {
                UiUtils.warn("标签「" + name + "」已存在");
                return;
            }
            ctx.tags().add(name);
            newTagField.clear();
            tagStatus.setText("已添加标签：" + name);
            refresh();
        } catch (SQLException e) {
            UiUtils.error("添加标签失败：" + e.getMessage());
        }
    }

    private void deleteTag() {
        String selected = tagList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            UiUtils.warn("请先在列表中选择一个标签");
            return;
        }
        if (!UiUtils.confirm("删除标签「" + selected + "」？",
                "标签会从所有记录上移除，记录内容本身不会删除。")) {
            return;
        }
        try {
            ctx.tags().delete(selected);
            tagStatus.setText("已删除标签：" + selected);
            refresh();
        } catch (SQLException e) {
            UiUtils.error("删除标签失败：" + e.getMessage());
        }
    }

    private void saveSettings() {
        if (aiEnabled.isSelected() && apiKeyField.getText().isBlank()) {
            UiUtils.warn("启用 AI 分析需要填写 API Key；也可以先保持关闭，离线使用其他功能");
            return;
        }
        Settings settings = new Settings(aiEnabled.isSelected(), baseUrlField.getText(),
                apiKeyField.getText(), modelField.getText());
        try {
            ctx.settings().save(settings);
            aiStatus.setText("已保存（Key：" + settings.maskedKey() + "）");
        } catch (IOException e) {
            UiUtils.error("保存配置失败：" + e.getMessage());
        }
    }

    private void testConnection(Button testButton) {
        Settings settings = new Settings(true, baseUrlField.getText(), apiKeyField.getText(), modelField.getText());
        if (!settings.usable()) {
            UiUtils.warn("请先填写 Base URL、API Key 和模型名");
            return;
        }
        testButton.setDisable(true);
        aiStatus.setText("正在测试连接…");
        Task<String> task = new Task<>() {
            @Override
            protected String call() throws Exception {
                return ctx.ai().testConnection(settings);
            }
        };
        task.setOnSucceeded(e -> {
            testButton.setDisable(false);
            aiStatus.setText("连接成功：" + task.getValue());
            UiUtils.info("连接成功，模型返回：" + task.getValue());
        });
        task.setOnFailed(e -> {
            testButton.setDisable(false);
            String message = task.getException() == null ? "未知错误" : task.getException().getMessage();
            aiStatus.setText("连接失败：" + message);
            UiUtils.error("连接失败：" + message);
        });
        Thread thread = new Thread(task, "ai-test");
        thread.setDaemon(true);
        thread.start();
    }

    private void openDataFolder() {
        try {
            java.awt.Desktop.getDesktop().open(ctx.dbPath().getParent().toFile());
        } catch (IOException | UnsupportedOperationException e) {
            UiUtils.info("请手动打开目录：\n" + ctx.dbPath().getParent());
        }
    }
}
