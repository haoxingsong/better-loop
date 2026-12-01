package com.betterloop;

/**
 * 打包用的启动类：自身不继承 Application，便于以普通 jar 方式启动 JavaFX 应用。
 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        BetterLoopApp.main(args);
    }
}
