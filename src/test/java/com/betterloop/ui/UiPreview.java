package com.betterloop.ui;

import com.betterloop.AppContext;
import com.betterloop.model.CheckResult;
import com.betterloop.model.EntryType;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.WritableImage;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/**
 * 开发期界面预览：不需要人工打开窗口，直接把各页面渲染成 PNG，方便检查排版。
 */
public final class UiPreview {

    private static final int WIDTH = Integer.getInteger("preview.width", 1180);
    private static final int HEIGHT = Integer.getInteger("preview.height", 840);

    public static void main(String[] args) throws Exception {
        Path outDir = Paths.get("target", "preview");
        Files.createDirectories(outDir);
        Path dbPath = outDir.resolve("preview.db");
        Files.deleteIfExists(dbPath);

        CountDownLatch latch = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                AppContext ctx = new AppContext(dbPath);
                seed(ctx);
                MainView view = new MainView(ctx);
                Scene scene = new Scene(view, WIDTH, HEIGHT);
                var css = UiPreview.class.getResource("/style.css");
                if (css != null) {
                    scene.getStylesheets().add(css.toExternalForm());
                }
                view.resize(WIDTH, HEIGHT);
                for (int i = 0; i < view.tabs().getTabs().size(); i++) {
                    view.tabs().getSelectionModel().select(i);
                    ScrollPane scroll = findScroll(view);
                    if (scroll != null) {
                        scroll.setVvalue(0);
                    }
                    view.applyCss();
                    view.layout();
                    WritableImage image = view.snapshot(null, null);
                    Path file = outDir.resolve("tab-" + i + ".png");
                    ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
                    System.out.println("snapshot -> " + file.toAbsolutePath());

                    if (scroll != null) {
                        scroll.setVvalue(1.0);
                        view.applyCss();
                        view.layout();
                        WritableImage bottom = view.snapshot(null, null);
                        Path bottomFile = outDir.resolve("tab-" + i + "-bottom.png");
                        ImageIO.write(SwingFXUtils.fromFXImage(bottom, null), "png", bottomFile.toFile());
                        System.out.println("snapshot -> " + bottomFile.toAbsolutePath());
                    }
                }
                ctx.close();
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                latch.countDown();
            }
        });
        latch.await();
        Platform.exit();
        System.exit(0);
    }

    private static ScrollPane findScroll(javafx.scene.Node node) {
        if (node instanceof ScrollPane scroll) {
            return scroll;
        }
        if (node instanceof javafx.scene.Parent parent) {
            for (javafx.scene.Node child : parent.getChildrenUnmodifiable()) {
                ScrollPane found = findScroll(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void seed(AppContext ctx) throws SQLException {
        LocalDate today = LocalDate.now();
        record Seed(LocalDate date, EntryType type, String content, List<String> tags, CheckResult result) {
        }
        List<Seed> seeds = List.of(
                new Seed(today, EntryType.GOOD, "早上 7 点起床，跑了 3 公里", List.of("作息", "运动"), null),
                new Seed(today, EntryType.GOOD, "把周报提前写完了", List.of("工作"), null),
                new Seed(today, EntryType.BAD, "下午刷了两小时短视频", List.of("作息", "情绪"), null),
                new Seed(today, EntryType.IMPROVE, "23:00 前放下手机，不带手机上床", List.of("作息"), null),
                new Seed(today.minusDays(1), EntryType.IMPROVE, "睡前不刷手机", List.of("作息"), null),
                new Seed(today.minusDays(1), EntryType.IMPROVE, "午饭后散步 15 分钟", List.of("运动"), CheckResult.SUCCESS),
                new Seed(today.minusDays(1), EntryType.GOOD, "喝够了两升水", List.of("饮食", "作息"), null),
                new Seed(today.minusDays(1), EntryType.BAD, "会议迟到 10 分钟", List.of("工作"), null),
                new Seed(today.minusDays(2), EntryType.IMPROVE, "少喝含糖饮料", List.of("饮食"), CheckResult.FAILED),
                new Seed(today.minusDays(2), EntryType.BAD, "又点了奶茶", List.of("饮食"), null),
                new Seed(today.minusDays(3), EntryType.IMPROVE, "少喝含糖饮料", List.of("饮食"), CheckResult.FAILED),
                new Seed(today.minusDays(3), EntryType.GOOD, "复习了一章专业课", List.of("学习"), null),
                new Seed(today.minusDays(4), EntryType.IMPROVE, "少喝含糖饮料", List.of("饮食"), CheckResult.FAILED),
                new Seed(today.minusDays(4), EntryType.BAD, "熬夜到 1 点", List.of("作息"), null),
                new Seed(today.minusDays(5), EntryType.GOOD, "和朋友去打球", List.of("运动", "社交"), null),
                new Seed(today.minusDays(6), EntryType.BAD, "和室友因为打扫卫生吵了一架", List.of("情绪", "社交"), null));

        for (Seed seed : seeds) {
            long id = ctx.entries().insert(seed.date(), seed.type(), seed.content(), seed.tags());
            if (seed.result() != null) {
                ctx.checks().upsert(id, seed.date().plusDays(1), seed.result(), "");
            }
        }
    }
}
