package com.netscope.app;

import javafx.application.Application;

/**
 * Non-Application main launcher compatible with Maven and standard JVM invocations.
 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        Application.launch(NetScopeApplication.class, args);
    }
}
