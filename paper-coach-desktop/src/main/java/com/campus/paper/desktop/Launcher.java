package com.campus.paper.desktop;

/**
 * 启动入口放在独立类里：JavaFX 从 classpath 启动时不能用继承 Application 的类作为 main。
 */
public class Launcher {

    public static void main(String[] args) {
        DesktopApp.main(args);
    }
}
