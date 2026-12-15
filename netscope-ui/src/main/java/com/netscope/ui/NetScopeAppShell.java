package com.netscope.ui;

import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.SimulationSnapshot;
import com.netscope.api.model.UserPreferences;
import com.netscope.api.sample.SampleTopologies;
import com.netscope.api.service.AnalyticsService;
import com.netscope.api.service.NetworkService;
import com.netscope.api.service.RoutingService;
import com.netscope.api.service.SimulationService;
import com.netscope.api.service.StorageService;
import com.netscope.api.service.TopologyTemplateService;
import com.netscope.ui.components.DeviceIconFactory;
import com.netscope.ui.theme.NetScopeTheme;
import com.netscope.ui.theme.PreferencesStore;
import com.netscope.ui.view.AnalyticsDashboardView;
import com.netscope.ui.view.NetworkWorkspaceView;
import com.netscope.ui.view.OverviewView;
import com.netscope.ui.view.PacketSimulationView;
import com.netscope.ui.view.RoutingAnalysisView;
import com.netscope.ui.view.SettingsView;
import com.netscope.ui.view.TopologyLibraryView;
import javafx.animation.FadeTransition;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Main application shell for NetScope — Interactive Network Simulation Studio.
 * Coordinates header, menus, collapsible animated sidebar, 7 content sections, toast notifications, and status bar.
 */
public class NetScopeAppShell extends BorderPane {

    private static final double SIDEBAR_EXPANDED = 224.0;
    private static final double SIDEBAR_COLLAPSED = 68.0;

    private final Stage stage;
    private final NetScopeContext context;
    private final PreferencesStore preferencesStore = PreferencesStore.createPersistent();

    private final Map<NavigationSection, Node> sectionViews = new EnumMap<>(NavigationSection.class);
    private final Map<NavigationSection, Button> navButtons = new EnumMap<>(NavigationSection.class);
    private final Map<NavigationSection, Label> navLabels = new EnumMap<>(NavigationSection.class);

    private final StackPane contentHost = new StackPane();
    private final VBox toastContainer = new VBox(8);
    private final VBox sidebar = new VBox(8);

    private final Label headerSectionTitle = new Label();
    private final Label headerSectionSubtitle = new Label();
    private final Label statusMessageLabel = new Label("Ready");
    private final Label statusTopologyLabel = new Label();
    private final Label statusSimLabel = new Label();

    private NavigationSection activeSection = NavigationSection.OVERVIEW;
    private boolean sidebarCollapsed = false;
    private final Set<NavigationSection> fittedOnFirstVisit = EnumSet.noneOf(NavigationSection.class);
    private Node headerBrandLogo;
    private Label headerAppTag;

    private NetworkWorkspaceView workspaceView;
    private PacketSimulationView simulationView;
    private RoutingAnalysisView routingView;
    private AnalyticsDashboardView analyticsView;
    private TopologyLibraryView libraryView;
    private SettingsView settingsView;
    private OverviewView overviewView;

    private Timeline sidebarTimeline;
    private final List<PauseTransition> activeToastTimers = new ArrayList<>();
    private final Consumer<NetworkTopology> shellTopologyListener;
    private final SimulationService.SimulationListener shellSimulationListener;
    private final Consumer<UserPreferences> shellPrefListener;

    public NetScopeAppShell(
            Stage stage,
            NetworkService networkService,
            RoutingService routingService,
            SimulationService simulationService,
            AnalyticsService analyticsService,
            StorageService storageService,
            TopologyTemplateService templateService
    ) {
        this.stage = stage;
        this.context = new NetScopeContext(
                networkService,
                routingService,
                simulationService,
                analyticsService,
                storageService,
                templateService,
                preferencesStore,
                this::navigateTo,
                this::showToast,
                this::setStatusMessage
        );

        setBackground(NetScopeTheme.appGradientBackground());
        initViews();

        setTop(buildTopChrome());
        setLeft(buildSidebar());
        setCenter(buildCenterStack());
        setBottom(buildStatusBar());

        navigateTo(NavigationSection.OVERVIEW);
        updateStatusTelemetry(networkService.getTopology(), simulationService.getSnapshot());

        this.shellTopologyListener = t -> Platform.runLater(() ->
                updateStatusTelemetry(t, simulationService.getSnapshot()));
        this.shellSimulationListener = s -> Platform.runLater(() ->
                updateStatusTelemetry(networkService.getTopology(), s));
        this.shellPrefListener = p -> Platform.runLater(() -> {
            refreshNavStyles();
            refreshHeaderAccent();
        });

        networkService.addTopologyListener(shellTopologyListener);
        simulationService.addListener(shellSimulationListener);
        preferencesStore.addListener(shellPrefListener);
        if (stage != null) {
            stage.setOnHidden(e -> dispose());
        }
    }

    public void dispose() {
        context.network().removeTopologyListener(shellTopologyListener);
        context.simulation().removeListener(shellSimulationListener);
        preferencesStore.removeListener(shellPrefListener);
        if (sidebarTimeline != null) {
            sidebarTimeline.stop();
            sidebarTimeline = null;
        }
        for (PauseTransition pt : activeToastTimers) {
            pt.stop();
        }
        activeToastTimers.clear();
        overviewView.dispose();
        workspaceView.dispose();
        simulationView.dispose();
        routingView.dispose();
        analyticsView.dispose();
        libraryView.dispose();
        settingsView.dispose();
    }

    private void initViews() {
        overviewView = new OverviewView(context);
        workspaceView = new NetworkWorkspaceView(context);
        simulationView = new PacketSimulationView(context);
        routingView = new RoutingAnalysisView(context);
        analyticsView = new AnalyticsDashboardView(context);
        libraryView = new TopologyLibraryView(context);
        settingsView = new SettingsView(context);

        sectionViews.put(NavigationSection.OVERVIEW, overviewView);
        sectionViews.put(NavigationSection.WORKSPACE, workspaceView);
        sectionViews.put(NavigationSection.SIMULATION, simulationView);
        sectionViews.put(NavigationSection.ROUTING, routingView);
        sectionViews.put(NavigationSection.ANALYTICS, analyticsView);
        sectionViews.put(NavigationSection.LIBRARY, libraryView);
        sectionViews.put(NavigationSection.SETTINGS, settingsView);
    }

    private VBox buildTopChrome() {
        VBox top = new VBox(0);
        top.getChildren().addAll(buildMenuBar(), buildHeaderBar());
        return top;
    }

    private MenuBar buildMenuBar() {
        MenuBar menuBar = new MenuBar();
        menuBar.setStyle("-fx-background-color: #060B15; -fx-border-color: #16233B; -fx-border-width: 0 0 1 0; -fx-padding: 2 8 2 8;");

        Menu fileMenu = styledMenu("File");
        MenuItem newWorkspace = styledItem("New Empty Workspace", () -> {
            context.simulation().reset();
            context.network().clearTopology();
            navigateTo(NavigationSection.WORKSPACE);
            showToast("Created empty workspace.", NetScopeContext.ToastType.INFO);
        });
        MenuItem loadOffice = styledItem("Load Reference Office Network", () -> {
            context.simulation().reset();
            context.network().loadTopology(SampleTopologies.officeNetwork());
            navigateTo(NavigationSection.WORKSPACE);
            Platform.runLater(() -> workspaceView.getCanvas().fitToScreen());
            showToast("Loaded Enterprise Office Network.", NetScopeContext.ToastType.SUCCESS);
        });
        MenuItem saveQuick = styledItem("Quick Save Snapshot", () -> {
            try {
                var slot = context.storage().saveTopology(context.network().getTopology(),
                        context.network().getTopology().name() + " (Quick)");
                libraryView.refreshSavedSlots();
                showToast("Saved snapshot: " + slot.name(), NetScopeContext.ToastType.SUCCESS);
            } catch (Exception ex) {
                showToast("Save failed: " + ex.getMessage(), NetScopeContext.ToastType.ERROR);
            }
        });
        MenuItem openLibrary = styledItem("Open Topology Library & JSON...", () -> navigateTo(NavigationSection.LIBRARY));
        MenuItem exitItem = styledItem("Exit NetScope", () -> Platform.exit());
        fileMenu.getItems().addAll(newWorkspace, loadOffice, saveQuick, openLibrary, new SeparatorMenuItem(), exitItem);

        Menu editMenu = styledMenu("Edit");
        MenuItem undoItem = styledItem("Undo Topology Edit", () -> {
            if (!context.network().undo()) {
                showToast("Nothing to undo.", NetScopeContext.ToastType.INFO);
            }
        });
        MenuItem redoItem = styledItem("Redo Topology Edit", () -> {
            if (!context.network().redo()) {
                showToast("Nothing to redo.", NetScopeContext.ToastType.INFO);
            }
        });
        editMenu.getItems().addAll(undoItem, redoItem);

        Menu simMenu = styledMenu("Simulation");
        MenuItem openSim = styledItem("Open Simulation Studio", () -> navigateTo(NavigationSection.SIMULATION));
        MenuItem pauseItem = styledItem("Pause Active Simulation", () -> context.simulation().pause());
        MenuItem resumeItem = styledItem("Resume Simulation", () -> context.simulation().resume());
        MenuItem resetItem = styledItem("Reset Simulation", () -> context.simulation().reset());
        simMenu.getItems().addAll(openSim, new SeparatorMenuItem(), pauseItem, resumeItem, resetItem);

        Menu viewMenu = styledMenu("View");
        MenuItem toggleNav = styledItem("Toggle Navigation Sidebar", this::toggleSidebar);
        MenuItem fitScreen = styledItem("Fit Active Topology to Screen", () -> {
            workspaceView.getCanvas().fitToScreen();
            simulationView.getCanvas().fitToScreen();
            routingView.getCanvas().fitToScreen();
        });
        MenuItem resetZoom = styledItem("Reset Canvas Zoom (100%)", () -> {
            workspaceView.getCanvas().resetView();
            simulationView.getCanvas().resetView();
            routingView.getCanvas().resetView();
        });
        viewMenu.getItems().addAll(toggleNav, fitScreen, resetZoom);

        Menu helpMenu = styledMenu("Help");
        MenuItem aboutItem = styledItem("About NetScope & Team Modules", this::showAboutDialog);
        helpMenu.getItems().add(aboutItem);

        menuBar.getMenus().addAll(fileMenu, editMenu, simMenu, viewMenu, helpMenu);
        return menuBar;
    }

    private HBox buildHeaderBar() {
        String accent = NetScopeTheme.accentHex(preferencesStore.get().accentTheme());
        HBox header = new HBox(14);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(10, 18, 10, 14));
        header.setStyle("-fx-background-color: #0B1324; -fx-border-color: #1B2C4A; -fx-border-width: 0 0 1 0;");

        Button collapseBtn = new Button("☰");
        NetScopeTheme.styleSecondaryButton(collapseBtn);
        collapseBtn.setOnAction(e -> toggleSidebar());

        headerBrandLogo = DeviceIconFactory.createBrandLogo(32, accent);
        VBox brandText = new VBox(1);
        Label appName = new Label("NetScope");
        appName.setFont(Font.font(NetScopeTheme.FONT_FAMILY, FontWeight.BOLD, 16));
        appName.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));
        headerAppTag = new Label("NETWORK SIMULATION STUDIO");
        headerAppTag.setFont(Font.font(NetScopeTheme.FONT_FAMILY, FontWeight.BOLD, 9.5));
        headerAppTag.setTextFill(Color.web(accent));
        brandText.getChildren().addAll(appName, headerAppTag);

        Region div = new Region();
        div.setPrefSize(1, 28);
        div.setStyle("-fx-background-color: #223454;");

        VBox sectionInfo = new VBox(1);
        headerSectionTitle.setFont(Font.font(NetScopeTheme.FONT_FAMILY, FontWeight.SEMI_BOLD, 14.5));
        headerSectionTitle.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));
        headerSectionSubtitle.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 11.5));
        headerSectionSubtitle.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        sectionInfo.getChildren().addAll(headerSectionTitle, headerSectionSubtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        boolean anyMock = context.network().isMockImplementation()
                || context.routing().isMockImplementation()
                || context.simulation().isMockImplementation()
                || context.analytics().isMockImplementation()
                || context.storage().isMockImplementation()
                || context.templates().isMockImplementation();
        Label modePill = NetScopeTheme.badge(anyMock ? "MOCK SERVICES ACTIVE" : "PRODUCTION MODULES",
                anyMock ? NetScopeTheme.WARNING : NetScopeTheme.SUCCESS);

        Button minBtn = new Button("—");
        Button maxBtn = new Button("□");
        Button closeBtn = new Button("✕");
        NetScopeTheme.styleSecondaryButton(minBtn);
        NetScopeTheme.styleSecondaryButton(maxBtn);
        NetScopeTheme.styleDangerButton(closeBtn);
        minBtn.setPadding(new Insets(4, 9, 4, 9));
        maxBtn.setPadding(new Insets(4, 9, 4, 9));
        closeBtn.setPadding(new Insets(4, 9, 4, 9));

        minBtn.setOnAction(e -> stage.setIconified(true));
        maxBtn.setOnAction(e -> stage.setMaximized(!stage.isMaximized()));
        closeBtn.setOnAction(e -> Platform.exit());

        header.getChildren().addAll(collapseBtn, headerBrandLogo, brandText, div, sectionInfo, spacer, modePill, minBtn, maxBtn, closeBtn);
        return header;
    }

    private VBox buildSidebar() {
        sidebar.setPrefWidth(SIDEBAR_EXPANDED);
        sidebar.setMinWidth(SIDEBAR_EXPANDED);
        sidebar.setMaxWidth(SIDEBAR_EXPANDED);
        sidebar.setPadding(new Insets(14, 10, 14, 10));
        sidebar.setStyle("-fx-background-color: #091120; -fx-border-color: #1B2C4A; -fx-border-width: 0 1 0 0;");

        for (NavigationSection section : NavigationSection.values()) {
            Button btn = createNavButton(section);
            navButtons.put(section, btn);
            sidebar.getChildren().add(btn);
        }

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        Label versionLbl = new Label("v1.0 • Java 21 + FX 21");
        versionLbl.setFont(Font.font(NetScopeTheme.FONT_MONO, 10.5));
        versionLbl.setTextFill(Color.web(NetScopeTheme.TEXT_MUTED));
        versionLbl.setPadding(new Insets(0, 0, 0, 8));

        sidebar.getChildren().addAll(spacer, versionLbl);
        return sidebar;
    }

    private Button createNavButton(NavigationSection section) {
        String accent = NetScopeTheme.accentHex(preferencesStore.get().accentTheme());
        SVGPath icon = navIcon(section);
        icon.setFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        icon.setScaleX(0.85);
        icon.setScaleY(0.85);

        StackPane iconWrap = new StackPane(icon);
        iconWrap.setMinSize(22, 22);
        iconWrap.setMaxSize(22, 22);

        Label text = new Label(section.getTitle());
        text.setFont(Font.font(NetScopeTheme.FONT_FAMILY, FontWeight.SEMI_BOLD, 12.5));
        text.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));
        navLabels.put(section, text);

        HBox content = new HBox(11, iconWrap, text);
        content.setAlignment(Pos.CENTER_LEFT);

        Button btn = new Button();
        btn.setGraphic(content);
        btn.setMaxWidth(Double.MAX_VALUE);
        btn.setAlignment(Pos.CENTER_LEFT);
        btn.setPadding(new Insets(10, 12, 10, 12));
        btn.setOnAction(e -> navigateTo(section));
        btn.setOnMouseEntered(e -> {
            if (activeSection != section) {
                btn.setStyle(navButtonStyle(false, true, accent));
            }
        });
        btn.setOnMouseExited(e -> {
            if (activeSection != section) {
                btn.setStyle(navButtonStyle(false, false, accent));
            }
        });
        return btn;
    }

    private StackPane buildCenterStack() {
        StackPane stack = new StackPane();
        toastContainer.setAlignment(Pos.BOTTOM_RIGHT);
        toastContainer.setPickOnBounds(false);
        toastContainer.setPadding(new Insets(18));
        toastContainer.setMaxWidth(400);
        StackPane.setAlignment(toastContainer, Pos.BOTTOM_RIGHT);

        stack.getChildren().addAll(contentHost, toastContainer);
        return stack;
    }

    private HBox buildStatusBar() {
        HBox bar = new HBox(16);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(7, 16, 7, 16));
        bar.setStyle("-fx-background-color: #060B15; -fx-border-color: #1B2C4A; -fx-border-width: 1 0 0 0;");

        statusMessageLabel.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 11.5));
        statusMessageLabel.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));

        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);

        statusTopologyLabel.setFont(Font.font(NetScopeTheme.FONT_MONO, 11));
        statusTopologyLabel.setTextFill(Color.web(NetScopeTheme.INFO));

        statusSimLabel.setFont(Font.font(NetScopeTheme.FONT_MONO, 11));
        statusSimLabel.setTextFill(Color.web(NetScopeTheme.SUCCESS));

        bar.getChildren().addAll(statusMessageLabel, sp, statusTopologyLabel, statusSimLabel);
        return bar;
    }

    public void navigateTo(NavigationSection section) {
        this.activeSection = section;
        headerSectionTitle.setText(section.getTitle());
        headerSectionSubtitle.setText(section.getSubtitle());

        Node target = sectionViews.get(section);
        contentHost.getChildren().setAll(target);

        // Smooth transition
        target.setOpacity(0.0);
        target.setTranslateY(6);
        FadeTransition ft = new FadeTransition(Duration.millis(170), target);
        ft.setFromValue(0.0);
        ft.setToValue(1.0);
        TranslateTransition tt = new TranslateTransition(Duration.millis(170), target);
        tt.setFromY(6);
        tt.setToY(0);
        ft.play();
        tt.play();

        if (section == NavigationSection.ANALYTICS) {
            analyticsView.refresh();
        } else if (section == NavigationSection.OVERVIEW) {
            overviewView.refresh();
        } else if (section == NavigationSection.LIBRARY) {
            libraryView.refreshSavedSlots();
        } else if (section == NavigationSection.WORKSPACE && fittedOnFirstVisit.add(section)) {
            Platform.runLater(() -> workspaceView.getCanvas().fitToScreen());
        } else if (section == NavigationSection.SIMULATION && fittedOnFirstVisit.add(section)) {
            Platform.runLater(() -> simulationView.getCanvas().fitToScreen());
        } else if (section == NavigationSection.ROUTING && fittedOnFirstVisit.add(section)) {
            Platform.runLater(() -> routingView.getCanvas().fitToScreen());
        }

        refreshNavStyles();
        setStatusMessage("Viewing " + section.getTitle());
    }

    private void refreshHeaderAccent() {
        if (headerAppTag != null) {
            headerAppTag.setTextFill(Color.web(NetScopeTheme.accentHex(preferencesStore.get().accentTheme())));
        }
    }

    private void toggleSidebar() {
        sidebarCollapsed = !sidebarCollapsed;
        double targetWidth = sidebarCollapsed ? SIDEBAR_COLLAPSED : SIDEBAR_EXPANDED;

        for (Label lbl : navLabels.values()) {
            lbl.setVisible(!sidebarCollapsed);
            lbl.setManaged(!sidebarCollapsed);
        }

        if (sidebarTimeline != null) {
            sidebarTimeline.stop();
        }
        sidebarTimeline = new Timeline(new KeyFrame(Duration.millis(190),
                new KeyValue(sidebar.prefWidthProperty(), targetWidth),
                new KeyValue(sidebar.minWidthProperty(), targetWidth),
                new KeyValue(sidebar.maxWidthProperty(), targetWidth)
        ));
        sidebarTimeline.play();
    }

    private void refreshNavStyles() {
        String accent = NetScopeTheme.accentHex(preferencesStore.get().accentTheme());
        for (Map.Entry<NavigationSection, Button> entry : navButtons.entrySet()) {
            boolean active = entry.getKey() == activeSection;
            entry.getValue().setStyle(navButtonStyle(active, false, accent));
        }
    }

    private String navButtonStyle(boolean active, boolean hover, String accent) {
        if (active) {
            return "-fx-background-color: " + accent + "22;"
                    + "-fx-border-color: transparent transparent transparent " + accent + ";"
                    + "-fx-border-width: 0 0 0 3;"
                    + "-fx-background-radius: 8;"
                    + "-fx-cursor: hand;";
        }
        if (hover) {
            return "-fx-background-color: #13213B;"
                    + "-fx-border-color: transparent;"
                    + "-fx-background-radius: 8;"
                    + "-fx-cursor: hand;";
        }
        return "-fx-background-color: transparent;"
                + "-fx-border-color: transparent;"
                + "-fx-background-radius: 8;"
                + "-fx-cursor: hand;";
    }

    private void showToast(String message, NetScopeContext.ToastType type) {
        Platform.runLater(() -> {
            String color = switch (type) {
                case SUCCESS -> NetScopeTheme.SUCCESS;
                case WARNING -> NetScopeTheme.WARNING;
                case ERROR -> NetScopeTheme.DANGER;
                case INFO -> NetScopeTheme.INFO;
            };
            Label toast = new Label(message);
            toast.setWrapText(true);
            toast.setMaxWidth(360);
            toast.setStyle("-fx-background-color: #0D182C; -fx-text-fill: " + NetScopeTheme.TEXT_PRIMARY
                    + "; -fx-border-color: " + color + "; -fx-border-width: 1 1 1 4;"
                    + "-fx-border-radius: 8; -fx-background-radius: 8; -fx-padding: 10 14 10 14;"
                    + "-fx-font-family: '" + NetScopeTheme.FONT_FAMILY + "'; -fx-font-size: 12.5px;");
            toast.setEffect(NetScopeTheme.cardShadow());

            toastContainer.getChildren().add(toast);
            setStatusMessage(message);

            PauseTransition delay = new PauseTransition(Duration.seconds(3.2));
            activeToastTimers.add(delay);
            delay.setOnFinished(e -> {
                activeToastTimers.remove(delay);
                FadeTransition fade = new FadeTransition(Duration.millis(260), toast);
                fade.setFromValue(1.0);
                fade.setToValue(0.0);
                fade.setOnFinished(ev -> toastContainer.getChildren().remove(toast));
                fade.play();
            });
            delay.play();
        });
    }

    private void setStatusMessage(String message) {
        Platform.runLater(() -> statusMessageLabel.setText(message));
    }

    private void updateStatusTelemetry(NetworkTopology topology, SimulationSnapshot snapshot) {
        statusTopologyLabel.setText(String.format("Topology: %s (%d nodes, %d links)",
                topology.name(), topology.devices().size(), topology.connections().size()));
        statusSimLabel.setText(String.format("Sim: %s (Tick %d)",
                snapshot.state().getLabel(), snapshot.currentTick()));
    }

    private Menu styledMenu(String title) {
        Menu menu = new Menu();
        Label lbl = new Label(title);
        lbl.setStyle("-fx-text-fill: #E2E8F0; -fx-font-family: '" + NetScopeTheme.FONT_FAMILY + "'; -fx-font-size: 12px; -fx-font-weight: 600;");
        menu.setGraphic(lbl);
        return menu;
    }

    private MenuItem styledItem(String title, Runnable action) {
        MenuItem item = new MenuItem(title);
        item.setOnAction(e -> action.run());
        return item;
    }

    private void showAboutDialog() {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("About NetScope");
        alert.setHeaderText("NetScope — Interactive Network Simulation Studio");
        alert.setContentText(
                "Multi-module Java 21 + JavaFX 21 desktop studio.\n\n"
                        + "Team Module Ownership:\n"
                        + "• netscope-api / netscope-ui / netscope-app: Project Lead\n"
                        + "• netscope-engine: Acer Nitro teammate\n"
                        + "• netscope-routing: Lenovo LOQ teammate\n"
                        + "• netscope-storage: Old Lenovo teammate"
        );
        alert.showAndWait();
    }

    private SVGPath navIcon(NavigationSection section) {
        SVGPath path = new SVGPath();
        path.setContent(switch (section) {
            case OVERVIEW -> "M3 13h8V3H3v10zm0 8h8v-6H3v6zm10 0h8V11h-8v10zm0-18v6h8V3h-8z";
            case WORKSPACE -> "M4 6h5v5H4V6zm11 0h5v5h-5V6zM9 15h6v5H9v-5zM9 8h6v2H9V8zm-1 3h2v4H8v-4zm6 0h2v4h-2v-4z";
            case SIMULATION -> "M8 5v14l11-7z";
            case ROUTING -> "M4 18l6-6 4 4 6-8-1.4-1.2L14 13l-4-4-7.4 7.4L4 18z";
            case ANALYTICS -> "M5 19h3V10H5v9zm5 0h3V5h-3v14zm5 0h3v-6h-3v6z";
            case LIBRARY -> "M4 6h16v3H4V6zm0 5h16v3H4v-3zm0 5h10v3H4v-3z";
            case SETTINGS -> "M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8zm8.9 4a7.8 7.8 0 0 0-.1-1l2.1-1.6-2-3.5-2.5 1a7.3 7.3 0 0 0-1.7-1l-.4-2.6h-4l-.4 2.6a7.3 7.3 0 0 0-1.7 1l-2.5-1-2 3.5L5.2 11a7.8 7.8 0 0 0 0 2l-2.1 1.6 2 3.5 2.5-1c.5.4 1.1.7 1.7 1l.4 2.6h4l.4-2.6c.6-.3 1.2-.6 1.7-1l2.5 1 2-3.5-2.1-1.6c.1-.3.1-.7.1-1z";
        });
        return path;
    }
}
