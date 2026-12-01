package com.betterloop.ui;

import com.betterloop.AppContext;
import com.betterloop.AppVersion;
import com.betterloop.model.Settings;
import com.betterloop.update.UpdateService;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextArea;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.application.Platform;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;

/**
 * 更新提示与安装流程：启动静默检查、手动检查、下载进度、启动 MSI。
 */
public final class UpdateDialogs {

    private UpdateDialogs() {
    }

    public static Path updateDir() {
        return Paths.get(System.getProperty("user.home"), ".betterloop", "updates");
    }

    /**
     * 启动时静默检查：有新版本才弹窗，网络失败不打扰用户。
     */
    public static void checkOnStartup(Window owner, AppContext ctx) {
        Settings settings = ctx.settings().load();
        if (!settings.autoCheckUpdates()) {
            return;
        }
        Task<Optional<UpdateService.ReleaseInfo>> task = checkTask(ctx);
        task.setOnSucceeded(e -> {
            Optional<UpdateService.ReleaseInfo> found = task.getValue();
            if (found.isEmpty()) {
                return;
            }
            UpdateService.ReleaseInfo info = found.get();
            if (info.version().equals(settings.skippedVersion())) {
                return;
            }
            showPrompt(owner, ctx, info);
        });
        task.setOnFailed(e -> {
            // 启动检查失败保持安静，用户仍可在设置页手动检查
        });
        start(task);
    }

    /**
     * 设置页手动检查：没有新版本或失败时给出明确提示。
     */
    public static void checkManually(Window owner, AppContext ctx) {
        Task<Optional<UpdateService.ReleaseInfo>> task = checkTask(ctx);
        task.setOnSucceeded(e -> {
            Optional<UpdateService.ReleaseInfo> found = task.getValue();
            if (found.isEmpty()) {
                UiUtils.info("已经是最新版本（v" + AppVersion.current() + "）");
            } else {
                showPrompt(owner, ctx, found.get());
            }
        });
        task.setOnFailed(e -> UiUtils.error("检查更新失败：" + messageOf(task.getException())));
        start(task);
    }

    private static Task<Optional<UpdateService.ReleaseInfo>> checkTask(AppContext ctx) {
        return new Task<>() {
            @Override
            protected Optional<UpdateService.ReleaseInfo> call() throws Exception {
                return ctx.updater().checkLatest(AppVersion.current());
            }
        };
    }

    private static void showPrompt(Window owner, AppContext ctx, UpdateService.ReleaseInfo info) {
        ButtonType now = new ButtonType("立即更新", ButtonBar.ButtonData.OK_DONE);
        ButtonType later = new ButtonType("稍后提醒", ButtonBar.ButtonData.CANCEL_CLOSE);
        ButtonType skip = new ButtonType("跳过此版本", ButtonBar.ButtonData.OTHER);

        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.initOwner(owner);
        alert.setTitle("发现新版本");
        alert.setHeaderText("BetterLoop " + info.version() + " 已发布（当前 v" + AppVersion.current() + "）");

        TextArea notes = new TextArea(info.notes().isBlank() ? "该版本没有提供更新说明。" : info.notes());
        notes.setEditable(false);
        notes.setWrapText(true);
        notes.setPrefHeight(260);
        notes.setPrefWidth(560);
        VBox content = new VBox(8, notes, UiUtils.hint("安装包来自 GitHub Releases：" + info.pageUrl()));
        VBox.setVgrow(notes, Priority.ALWAYS);
        content.setPadding(new Insets(4));
        alert.getDialogPane().setContent(content);
        alert.getDialogPane().setPrefWidth(600);
        alert.getButtonTypes().setAll(now, later, skip);

        Optional<ButtonType> result = alert.showAndWait();
        if (result.isEmpty() || result.get() == later) {
            return;
        }
        if (result.get() == skip) {
            skipVersion(ctx, info.version());
            return;
        }
        startDownload(owner, ctx, info);
    }

    private static void startDownload(Window owner, AppContext ctx, UpdateService.ReleaseInfo info) {
        Optional<UpdateService.Asset> installer = info.installer();
        if (installer.isEmpty()) {
            UiUtils.warn("这个版本没有可下载的安装包，请到发布页手动下载：\n" + info.pageUrl());
            return;
        }
        UpdateService.Asset asset = installer.get();

        Task<Path> task = new Task<>() {
            @Override
            protected Path call() throws Exception {
                updateMessage("正在下载 " + asset.name() + "…");
                return ctx.updater().download(asset, updateDir(), percent -> updateProgress(percent, 100));
            }
        };

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("正在下载更新");
        dialog.setHeaderText("BetterLoop " + info.version());
        ProgressBar bar = new ProgressBar(0);
        bar.setPrefWidth(420);
        bar.progressProperty().bind(task.progressProperty());
        Label label = new Label("准备下载…");
        label.textProperty().bind(task.messageProperty());
        VBox box = new VBox(10, label, bar);
        box.setPadding(new Insets(16));
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);
        dialog.setOnCloseRequest(e -> task.cancel());
        dialog.show();

        task.setOnSucceeded(e -> {
            dialog.close();
            Path file = task.getValue();
            boolean install = UiUtils.confirm("下载完成，现在安装 " + info.version() + "？",
                    "点击确定后应用会自动关闭，3 秒后启动安装程序（静默安装，完成后请重新打开 BetterLoop）。\n\n安装包："
                            + file);
            if (!install) {
                UiUtils.info("安装包已保存到：\n" + file + "\n随时可以双击安装。");
                return;
            }
            try {
                ctx.updater().installAsync(file);
                Platform.exit();
                System.exit(0);
            } catch (Exception ex) {
                UiUtils.error("启动安装程序失败：" + messageOf(ex) + "\n可手动双击安装：" + file);
            }
        });
        task.setOnFailed(e -> {
            dialog.close();
            UiUtils.error("下载更新失败：" + messageOf(task.getException()));
        });
        task.setOnCancelled(e -> dialog.close());
        start(task);
    }

    private static void skipVersion(AppContext ctx, String version) {
        try {
            Settings settings = ctx.settings().load().withSkippedVersion(version);
            ctx.settings().save(settings);
        } catch (IOException ignored) {
            // 记住跳过失败不影响使用
        }
    }

    private static String messageOf(Throwable throwable) {
        if (throwable == null) {
            return "未知错误";
        }
        String message = throwable.getMessage();
        return message == null || message.isBlank() ? throwable.getClass().getSimpleName() : message;
    }

    private static void start(Task<?> task) {
        Thread thread = new Thread(task, "update-check");
        thread.setDaemon(true);
        thread.start();
    }
}
