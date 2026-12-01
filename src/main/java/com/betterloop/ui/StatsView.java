package com.betterloop.ui;

import com.betterloop.AppContext;
import com.betterloop.model.Entry;
import com.betterloop.model.EntryType;
import com.betterloop.model.ImprovementCheck;
import com.betterloop.model.Settings;
import com.betterloop.service.StatsService;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 统计分析页：时间段聚合、图表、顽固问题清单。
 */
public class StatsView extends BorderPane implements Refreshable {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MM-dd");

    private final AppContext ctx;
    private final ComboBox<String> rangeBox = new ComboBox<>(
            FXCollections.observableArrayList("近一周", "近一月", "自定义"));
    private final DatePicker fromPicker = new DatePicker(LocalDate.now().minusDays(6));
    private final DatePicker toPicker = new DatePicker(LocalDate.now());
    private final Label rangeLabel = new Label();

    private final HBox summaryRow = new HBox(12);
    private final LineChart<String, Number> dailyChart;
    private final NumberAxis dailyYAxis = integerAxis();
    private final PieChart typePie = new PieChart();
    private final BarChart<String, Number> tagChart;
    private final NumberAxis tagYAxis = integerAxis();
    private final LineChart<String, Number> successChart;
    private final VBox goodTagList = new VBox(6);
    private final VBox badTagList = new VBox(6);
    private final VBox improveTagList = new VBox(6);
    private final VBox contentList = new VBox(6);
    private final VBox stubbornList = new VBox(6);

    private final Button aiButton = UiUtils.primary("AI 深度分析");
    private final TextArea aiResult = new TextArea();
    private final Label aiStatus = new Label("还没有分析结果");

    private StatsService.Stats currentStats;
    private List<Entry> currentEntries = List.of();
    private Map<Long, ImprovementCheck> currentChecks = Map.of();
    private ScrollPane pageScroll;

    public StatsView(AppContext ctx) {
        this.ctx = ctx;
        dailyChart = new LineChart<>(new CategoryAxis(), dailyYAxis);
        dailyChart.setAnimated(false);
        dailyChart.setPrefHeight(260);
        dailyChart.setCreateSymbols(true);

        tagChart = new BarChart<>(new CategoryAxis(), tagYAxis);
        tagChart.setAnimated(false);
        tagChart.setPrefHeight(300);

        successChart = new LineChart<>(new CategoryAxis(), new NumberAxis(0, 100, 20));
        successChart.setAnimated(false);
        successChart.setPrefHeight(240);

        typePie.setAnimated(false);
        typePie.setPrefHeight(260);
        typePie.setLabelsVisible(false);

        setPadding(new Insets(20, 24, 20, 24));
        setTop(buildTop());
        setCenter(buildBody());
        refresh();
    }

    /**
     * 计数类 Y 轴：整数刻度。
     */
    private static NumberAxis integerAxis() {
        NumberAxis axis = new NumberAxis();
        axis.setTickUnit(1);
        axis.setMinorTickCount(0);
        axis.setForceZeroInRange(true);
        return axis;
    }

    private Node buildTop() {
        Label title = UiUtils.title("统计分析");
        rangeBox.setValue("近一周");
        rangeBox.setOnAction(e -> {
            if ("自定义".equals(rangeBox.getValue())) {
                return;
            }
            refresh();
        });
        fromPicker.setPrefWidth(150);
        toPicker.setPrefWidth(150);
        Button runButton = UiUtils.primary("统计");
        runButton.setOnAction(e -> refresh());

        HBox controls = new HBox(10, new Label("时间段"), rangeBox,
                new Label("从"), fromPicker, new Label("到"), toPicker, runButton, rangeLabel);
        controls.setAlignment(Pos.CENTER_LEFT);
        controls.setPadding(new Insets(12, 0, 12, 0));

        HBox header = new HBox(12, title, UiUtils.grow(), buildAiButtonHolder());
        header.setAlignment(Pos.CENTER_LEFT);

        return new VBox(2, header, UiUtils.hint("默认统计近一周；选择“自定义”后可自行调整起止日期。"), controls);
    }

    /**
     * AI 深度分析按钮：未配置时置灰并给出提示。
     */
    protected Node buildAiButtonHolder() {
        aiButton.setOnAction(e -> runAiAnalysis());
        aiStatus.getStyleClass().add("hint");
        HBox box = new HBox(10, aiStatus, aiButton);
        box.setAlignment(Pos.CENTER_RIGHT);
        return box;
    }

    private Node buildBody() {
        summaryRow.setAlignment(Pos.CENTER_LEFT);

        HBox charts = new HBox(16, chartCard("每日记录数量", dailyChart), chartCard("记录类型占比", typePie));
        HBox.setHgrow(charts.getChildren().get(0), Priority.ALWAYS);

        VBox host = new VBox(16,
                summaryRow,
                charts,
                chartCard("标签分布（做得好 / 做得差 / 改进）", tagChart),
                chartCard("改进成功率随时间变化", successChart),
                new HBox(16,
                        listCard("做得好的标签排行", goodTagList),
                        listCard("经常做得差的标签", badTagList),
                        listCard("频繁需要改进的标签", improveTagList)),
                new HBox(16,
                        listCard("高频做得好内容", contentList),
                        listCard("顽固问题", stubbornList)),
                aiCard());
        host.setPadding(new Insets(0, 2, 20, 2));

        HBox row = (HBox) host.getChildren().get(4);
        for (Node node : row.getChildren()) {
            HBox.setHgrow(node, Priority.ALWAYS);
        }
        HBox row2 = (HBox) host.getChildren().get(5);
        for (Node node : row2.getChildren()) {
            HBox.setHgrow(node, Priority.ALWAYS);
        }

        ScrollPane scroll = new ScrollPane(host);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: transparent;");
        scroll.getStyleClass().add("page-scroll");
        pageScroll = scroll;
        return scroll;
    }

    private VBox aiCard() {
        aiResult.setEditable(false);
        aiResult.setWrapText(true);
        aiResult.setPrefRowCount(10);
        aiResult.setPromptText("启用 AI 分析后点击右上角「AI 深度分析」，这里会显示语义级的总结与建议。");
        VBox card = UiUtils.card("AI 深度分析结果", aiResult);
        card.setId("aiCard");
        return card;
    }

    private VBox chartCard(String title, Node chart) {
        VBox card = UiUtils.card(title, chart);
        VBox.setVgrow(chart, Priority.ALWAYS);
        return card;
    }

    private VBox listCard(String title, VBox content) {
        VBox card = UiUtils.card(title, content);
        card.setMinWidth(300);
        return card;
    }

    @Override
    public void refresh() {
        applyRange();
        LocalDate from = fromPicker.getValue() == null ? LocalDate.now().minusDays(6) : fromPicker.getValue();
        LocalDate to = toPicker.getValue() == null ? LocalDate.now() : toPicker.getValue();
        if (from.isAfter(to)) {
            LocalDate tmp = from;
            from = to;
            to = tmp;
        }
        fromPicker.setValue(from);
        toPicker.setValue(to);
        try {
            List<Entry> entries = ctx.entries().findByRange(from, to);
            Map<Long, ImprovementCheck> checks = ctx.checks().mapAll();
            StatsService.Stats stats = StatsService.compute(from, to, entries, checks, LocalDate.now());
            currentStats = stats;
            currentEntries = entries;
            currentChecks = checks;
            render(stats);
            updateAiAvailability();
        } catch (SQLException e) {
            UiUtils.error("统计失败：" + e.getMessage());
        }
    }

    private void updateAiAvailability() {
        Settings settings = ctx.settings().load();
        boolean usable = settings.usable();
        aiButton.setDisable(!usable);
        aiButton.setTooltip(new Tooltip(usable
                ? "把当前时间段的记录发给 AI 做语义分析"
                : "先在「设置」页启用 AI 分析并填写 API Key"));
        if (!usable && aiResult.getText().isEmpty()) {
            aiStatus.setText("AI 未配置（可选）");
        }
    }

    private void runAiAnalysis() {
        Settings settings = ctx.settings().load();
        if (!settings.usable()) {
            UiUtils.info("AI 分析是可选功能：请先在「设置」页启用，并填写 Base URL、API Key 和模型名。");
            return;
        }
        if (currentStats == null || currentStats.total() == 0) {
            UiUtils.warn("当前时间段还没有记录，先记录几天再来分析吧");
            return;
        }
        boolean agreed = UiUtils.confirm("把记录内容发送给第三方 API？",
                "本次分析会把 " + currentStats.from() + " ~ " + currentStats.to() + " 的记录文本发送到：\n"
                        + settings.baseUrl() + "\n\n只发送记录内容与统计数字，不会上传数据库文件。确认继续吗？");
        if (!agreed) {
            return;
        }
        StatsService.Stats stats = currentStats;
        List<Entry> entries = currentEntries;
        Map<Long, ImprovementCheck> checks = currentChecks;

        aiButton.setDisable(true);
        aiStatus.setText("正在分析…");
        Task<String> task = new Task<>() {
            @Override
            protected String call() throws Exception {
                return ctx.ai().analyze(settings, stats, entries, checks);
            }
        };
        task.setOnSucceeded(e -> {
            aiButton.setDisable(false);
            aiStatus.setText("分析完成，结果在最下方");
            aiResult.setText(task.getValue());
            if (pageScroll != null) {
                pageScroll.setVvalue(1.0);
            }
        });
        task.setOnFailed(e -> {
            aiButton.setDisable(false);
            String message = task.getException() == null ? "未知错误" : task.getException().getMessage();
            aiStatus.setText("分析失败，可稍后重试");
            UiUtils.error("AI 分析失败：" + message
                    + "\n\n基础统计功能不受影响，可以继续使用。");
        });
        Thread thread = new Thread(task, "ai-analysis");
        thread.setDaemon(true);
        thread.start();
    }

    public StatsService.Stats currentStats() {
        return currentStats;
    }

    private void applyRange() {
        String value = rangeBox.getValue();
        if (value == null) {
            rangeBox.setValue("近一周");
            value = "近一周";
        }
        switch (value) {
            case "近一周" -> {
                fromPicker.setValue(LocalDate.now().minusDays(6));
                toPicker.setValue(LocalDate.now());
            }
            case "近一月" -> {
                fromPicker.setValue(LocalDate.now().minusDays(29));
                toPicker.setValue(LocalDate.now());
            }
            default -> {
                // 自定义：沿用用户选择
            }
        }
    }

    private void render(StatsService.Stats stats) {
        rangeLabel.setText(stats.from() + " ~ " + stats.to());
        renderSummary(stats);
        renderDaily(stats);
        renderPie(stats);
        renderTagChart(stats);
        renderSuccessChart(stats);
        renderTagList(goodTagList, stats.goodTags(), List.of());
        renderTagList(badTagList, stats.badTags(), stats.highFrequencyBadTags());
        renderTagList(improveTagList, stats.improveTags(), List.of());
        renderContents(stats);
        renderStubborn(stats);
    }

    private void renderSummary(StatsService.Stats stats) {
        summaryRow.getChildren().setAll(
                statBox("记录总数", String.valueOf(stats.total())),
                statBox("做得好", String.valueOf(stats.goodCount())),
                statBox("做得差", String.valueOf(stats.badCount())),
                statBox("改进项", String.valueOf(stats.improveCount())),
                statBox("已确认", stats.confirmedCount() + " / 待确认 " + stats.pendingCount()),
                statBox("成功率", String.format("%.0f%%", stats.successRate() * 100)));
    }

    private Node statBox(String caption, String value) {
        Label valueLabel = new Label(value);
        valueLabel.getStyleClass().add("stat-value");
        Label captionLabel = new Label(caption);
        captionLabel.getStyleClass().add("stat-caption");
        VBox box = new VBox(4, valueLabel, captionLabel);
        box.getStyleClass().add("stat-box");
        box.setMinWidth(150);
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    private void renderDaily(StatsService.Stats stats) {
        XYChart.Series<String, Number> series = new XYChart.Series<>();
        series.setName("记录数");
        for (StatsService.DailyCount day : stats.dailyTrend()) {
            series.getData().add(new XYChart.Data<>(day.date().format(DAY), day.count()));
        }
        dailyChart.getData().setAll(series);
        int max = stats.dailyTrend().stream().mapToInt(StatsService.DailyCount::count).max().orElse(1);
        dailyYAxis.setAutoRanging(false);
        dailyYAxis.setLowerBound(0);
        dailyYAxis.setUpperBound(Math.max(3, max + 1));
        dailyYAxis.setTickUnit(1);
    }

    private void renderPie(StatsService.Stats stats) {
        List<PieChart.Data> data = new ArrayList<>();
        data.add(new PieChart.Data("做得好 " + stats.goodCount(), stats.goodCount()));
        data.add(new PieChart.Data("做得差 " + stats.badCount(), stats.badCount()));
        data.add(new PieChart.Data("改进 " + stats.improveCount(), stats.improveCount()));
        typePie.setData(FXCollections.observableArrayList(data));
    }

    private void renderTagChart(StatsService.Stats stats) {
        Set<String> tags = new LinkedHashSet<>();
        stats.goodTags().forEach(t -> tags.add(t.tag()));
        stats.badTags().forEach(t -> tags.add(t.tag()));
        stats.improveTags().forEach(t -> tags.add(t.tag()));
        tags.remove(StatsService.UNTAGGED);

        Map<String, Integer> totals = new LinkedHashMap<>();
        for (String tag : tags) {
            int total = countOf(stats.goodTags(), tag) + countOf(stats.badTags(), tag) + countOf(stats.improveTags(), tag);
            totals.put(tag, total);
        }
        List<String> topTags = totals.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(8)
                .map(Map.Entry::getKey)
                .toList();

        XYChart.Series<String, Number> goodSeries = new XYChart.Series<>();
        goodSeries.setName("做得好");
        XYChart.Series<String, Number> badSeries = new XYChart.Series<>();
        badSeries.setName("做得差");
        XYChart.Series<String, Number> improveSeries = new XYChart.Series<>();
        improveSeries.setName("改进");
        for (String tag : topTags) {
            goodSeries.getData().add(new XYChart.Data<>(tag, countOf(stats.goodTags(), tag)));
            badSeries.getData().add(new XYChart.Data<>(tag, countOf(stats.badTags(), tag)));
            improveSeries.getData().add(new XYChart.Data<>(tag, countOf(stats.improveTags(), tag)));
        }
        tagChart.getData().setAll(List.of(goodSeries, badSeries, improveSeries));

        int max = 0;
        for (String tag : topTags) {
            max = Math.max(max, countOf(stats.goodTags(), tag));
            max = Math.max(max, countOf(stats.badTags(), tag));
            max = Math.max(max, countOf(stats.improveTags(), tag));
        }
        tagYAxis.setAutoRanging(false);
        tagYAxis.setLowerBound(0);
        tagYAxis.setUpperBound(Math.max(3, max + 1));
        tagYAxis.setTickUnit(1);
    }

    private int countOf(List<StatsService.TagCount> counts, String tag) {
        return counts.stream().filter(c -> c.tag().equals(tag)).mapToInt(StatsService.TagCount::count).findFirst().orElse(0);
    }

    private void renderSuccessChart(StatsService.Stats stats) {
        XYChart.Series<String, Number> series = new XYChart.Series<>();
        series.setName("成功率 %");
        for (StatsService.RatePoint point : stats.successTrend()) {
            series.getData().add(new XYChart.Data<>(point.date().format(DAY), Math.round(point.rate() * 100)));
        }
        successChart.getData().setAll(series);
    }

    private void renderTagList(VBox host, List<StatsService.TagCount> counts, List<String> highlights) {
        host.getChildren().clear();
        if (counts.isEmpty()) {
            host.getChildren().add(UiUtils.hint("这个区间没有相关记录"));
            return;
        }
        int max = counts.get(0).count();
        for (StatsService.TagCount count : counts.subList(0, Math.min(counts.size(), 8))) {
            Label name = new Label(count.tag());
            name.setMinWidth(64);
            Label bar = new Label("█".repeat(Math.max(1, Math.round(count.count() * 10f / max))));
            bar.getStyleClass().add("tag-bar");
            Label value = new Label(count.count() + " 次");
            value.getStyleClass().add("hint");
            HBox row = new HBox(8, name, bar, value);
            row.setAlignment(Pos.CENTER_LEFT);
            if (highlights.contains(count.tag())) {
                Label hot = new Label("高频问题");
                hot.getStyleClass().add("hot-chip");
                row.getChildren().add(hot);
            }
            host.getChildren().add(row);
        }
        if (!highlights.isEmpty()) {
            host.getChildren().add(new Separator());
            host.getChildren().add(UiUtils.hint("标记为“高频问题”的标签：出现次数 ≥ 3 次"));
        }
    }

    private void renderContents(StatsService.Stats stats) {
        contentList.getChildren().clear();
        if (stats.topGoodContents().isEmpty()) {
            contentList.getChildren().add(UiUtils.hint("还没有重复出现的好习惯，继续记录就能看出模式"));
            return;
        }
        for (StatsService.ContentCount content : stats.topGoodContents()) {
            Label label = new Label("· " + content.content());
            label.setWrapText(true);
            Label times = new Label("出现 " + content.count() + " 次");
            times.getStyleClass().add("hint");
            contentList.getChildren().add(new VBox(2, label, times));
        }
    }

    private void renderStubborn(StatsService.Stats stats) {
        stubbornList.getChildren().clear();
        if (stats.stubborn().isEmpty()) {
            stubbornList.getChildren().add(UiUtils.hint("没有顽固问题，改进闭环保持得不错"));
            return;
        }
        for (StatsService.Stubborn stubborn : stats.stubborn()) {
            Label label = new Label("· " + stubborn.content());
            label.setWrapText(true);
            Label reason = new Label(stubborn.reason());
            reason.getStyleClass().add("warn-text");
            stubbornList.getChildren().add(new VBox(2, label, reason));
        }
    }
}
