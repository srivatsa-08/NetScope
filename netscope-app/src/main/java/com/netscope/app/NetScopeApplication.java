package com.netscope.app;

import com.netscope.ui.NetScopeAppShell;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * JavaFX Application entry point performing dependency wiring via ServiceRegistry.
 */
public class NetScopeApplication extends Application {

    private ServiceRegistry registry;
    private NetScopeAppShell shell;

    @Override
    public void start(Stage primaryStage) {
        registry = ServiceRegistry.createProduction();

        shell = new NetScopeAppShell(
                primaryStage,
                registry.networkService(),
                registry.routingService(),
                registry.simulationService(),
                registry.analyticsService(),
                registry.storageService(),
                registry.templateService()
        );

        Scene scene = new Scene(shell, 1340, 740);
        primaryStage.setTitle("NetScope — Interactive Network Simulation Studio");
        primaryStage.setMinWidth(1120);
        primaryStage.setMinHeight(680);
        primaryStage.setScene(scene);
        primaryStage.show();
    }

    @Override
    public void stop() {
        if (shell != null) {
            shell.dispose();
        }
        if (registry != null) {
            registry.close();
        }
        Platform.exit();
    }
}
