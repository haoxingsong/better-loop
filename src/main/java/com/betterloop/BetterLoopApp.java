package com.betterloop;

import com.betterloop.ui.MainView;
import com.betterloop.ui.UiUtils;
import com.betterloop.AppContext;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * BetterLoop 主窗口。
 */
public class BetterLoopApp extends Application {

    private AppContext context;

    @Override
    public void start(Stage stage) {
        try {
            context = new AppContext(AppContext.defaultDbPath());
        } catch (Exception e) {
            UiUtils.error("无法打开数据库：\n" + e.getMessage());
            return;
        }

        Scene scene = new Scene(new MainView(context), 1180, 840);
        var stylesheet = BetterLoopApp.class.getResource("/style.css");
        if (stylesheet != null) {
            scene.getStylesheets().add(stylesheet.toExternalForm());
        }

        stage.setTitle("BetterLoop · 每日复盘");
        stage.setMinWidth(980);
        stage.setMinHeight(680);
        stage.setScene(scene);
        stage.show();
    }

    @Override
    public void stop() {
        if (context != null) {
            context.close();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
