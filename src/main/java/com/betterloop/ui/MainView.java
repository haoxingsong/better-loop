package com.betterloop.ui;

import com.betterloop.AppContext;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.BorderPane;

/**
 * 主界面：把各功能页组织成 Tab。
 */
public class MainView extends BorderPane {

    private final TabPane tabs = new TabPane();

    public MainView(AppContext context) {
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        TodayView todayView = new TodayView(context);
        tabs.getTabs().add(tab("今日", todayView, todayView));
        HistoryView historyView = new HistoryView(context);
        tabs.getTabs().add(tab("历史", historyView, historyView));
        StatsView statsView = new StatsView(context);
        tabs.getTabs().add(tab("统计", statsView, statsView));
        ImportExportView importExportView = new ImportExportView(context);
        tabs.getTabs().add(tab("导入导出", importExportView, importExportView));
        SettingsView settingsView = new SettingsView(context);
        tabs.getTabs().add(tab("设置", settingsView, settingsView));
        setCenter(tabs);
    }

    public TabPane tabs() {
        return tabs;
    }

    private Tab tab(String title, javafx.scene.Node content, Refreshable view) {
        Tab tab = new Tab(title, content);
        tab.setOnSelectionChanged(e -> {
            if (tab.isSelected()) {
                view.refresh();
            }
        });
        return tab;
    }
}
