package com.netscope.ui.view;

import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.SimulationSnapshot;
import com.netscope.api.model.UserPreferences;
import com.netscope.api.service.SimulationService;
import com.netscope.ui.NavigationSection;
import com.netscope.ui.NetScopeContext;
import com.netscope.ui.components.DeviceIconFactory;
import com.netscope.ui.theme.NetScopeTheme;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.function.Consumer;

/**
 * Studio Overview landing screen with live KPIs, quick launch actions, and module readiness status.
 */
public class OverviewView extends ScrollPane {

    private final NetScopeContext context;
    private final VBox content = new VBox(20);

    private final Label devicesKpiValue = new Label("0");
    private final Label devicesKpiSub = new Label();
    private final Label linksKpiValue = new Label("0");
    private final Label linksKpiSub = new Label();
    private final Label simKpiValue = new Label("IDLE");
    private final Label simKpiSub = new Label();
    private final Label routingKpiValue = new Label("READY");
    private final Label routingKpiSub = new Label();

    private final Consumer<NetworkTopology> topologyListener;
    private final SimulationService.SimulationListener simulationListener;
    private final Consumer<UserPreferences> prefListener;

    public OverviewView(NetScopeContext context) {
        this.context = context;
        NetScopeTheme.styleDarkScrollPane(this);
        setFitToWidth(true);

        content.setPadding(new Insets(24));
        content.setStyle("-fx-background-color: transparent;");
        setContent(content);

        buildLayout();
        refresh();

        this.topologyListener = t -> Platform.runLater(this::refresh);
        this.simulationListener = s -> Platform.runLater(this::refresh);
        this.prefListener = p -> Platform.runLater(this::buildLayoutAndRefresh);
        context.network().addTopologyListener(topologyListener);
        context.simulation().addListener(simulationListener);
        context.preferences().addListener(prefListener);
    }

    public void dispose() {
        context.network().removeTopologyListener(topologyListener);
        context.simulation().removeListener(simulationListener);
        context.preferences().removeListener(prefListener);
    }

    private void buildLayoutAndRefresh() {
        buildLayout();
        refresh();
    }

    private void buildLayout() {
        content.getChildren().clear();
        String accent = NetScopeTheme.accentHex(context.preferences().get().accentTheme());

        // Hero Banner
        VBox hero = new VBox(12);
        hero.setPadding(new Insets(24));
        hero.setStyle(NetScopeTheme.elevatedCardStyle(accent));
        hero.setEffect(NetScopeTheme.cardShadow());

        HBox heroTop = new HBox(14);
        heroTop.setAlignment(Pos.CENTER_LEFT);
        heroTop.getChildren().add(DeviceIconFactory.createBrandLogo(44, accent));

        VBox heroText = new VBox(4);
        Label heroTitle = new Label("NetScope — Interactive Network Simulation Studio");
        heroTitle.setFont(Font.font(NetScopeTheme.FONT_FAMILY, FontWeight.BOLD, 22));
        heroTitle.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));
        Label heroSub = new Label("Design multi-tier topologies, compare BFS vs Dijkstra paths, inject live link faults, and inspect simulated packet telemetry.");
        heroSub.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 13));
        heroSub.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        heroSub.setWrapText(true);
        heroText.getChildren().addAll(heroTitle, heroSub);
        HBox.setHgrow(heroText, Priority.ALWAYS);
        heroTop.getChildren().add(heroText);

        Button openWorkspace = new Button("Open Network Workspace");
        NetScopeTheme.stylePrimaryButton(openWorkspace, accent);
        openWorkspace.setOnAction(e -> context.navigateTo(NavigationSection.WORKSPACE));

        Button openSim = new Button("Launch Packet Simulation");
        NetScopeTheme.styleSecondaryButton(openSim);
        openSim.setOnAction(e -> context.navigateTo(NavigationSection.SIMULATION));

        Button openLib = new Button("Browse Topology Library");
        NetScopeTheme.styleSecondaryButton(openLib);
        openLib.setOnAction(e -> context.navigateTo(NavigationSection.LIBRARY));

        HBox heroActions = new HBox(10, openWorkspace, openSim, openLib);
        hero.getChildren().addAll(heroTop, heroActions);

        // KPI Row
        HBox kpiRow = new HBox(14);
        kpiRow.getChildren().addAll(
                kpiCard("Network Devices", devicesKpiValue, devicesKpiSub, accent),
                kpiCard("Topology Links", linksKpiValue, linksKpiSub, NetScopeTheme.INFO),
                kpiCard("Simulation Engine", simKpiValue, simKpiSub, NetScopeTheme.SUCCESS),
                kpiCard("Routing Service", routingKpiValue, routingKpiSub, NetScopeTheme.WARNING)
        );

        // Quick Workflows + Module Integration Status
        HBox lowerRow = new HBox(16);
        VBox quickWorkflows = buildQuickWorkflowsCard(accent);
        VBox moduleStatus = buildModuleIntegrationCard(accent);
        HBox.setHgrow(quickWorkflows, Priority.ALWAYS);
        HBox.setHgrow(moduleStatus, Priority.ALWAYS);
        lowerRow.getChildren().addAll(quickWorkflows, moduleStatus);

        content.getChildren().addAll(hero, kpiRow, lowerRow);
    }

    private VBox kpiCard(String title, Label valueLbl, Label subLbl, String accentHex) {
        VBox card = new VBox(6);
        card.setPadding(new Insets(16));
        card.setStyle(NetScopeTheme.cardStyle());
        card.setEffect(NetScopeTheme.cardShadow());
        HBox.setHgrow(card, Priority.ALWAYS);

        Label titleLbl = NetScopeTheme.fieldLabel(title.toUpperCase());
        valueLbl.setFont(Font.font(NetScopeTheme.FONT_FAMILY, FontWeight.BOLD, 24));
        valueLbl.setTextFill(Color.web(accentHex));
        subLbl.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 11.5));
        subLbl.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        subLbl.setWrapText(true);

        card.getChildren().addAll(titleLbl, valueLbl, subLbl);
        return card;
    }

    private VBox buildQuickWorkflowsCard(String accent) {
        VBox card = new VBox(12);
        card.setPadding(new Insets(18));
        card.setStyle(NetScopeTheme.cardStyle());
        card.setEffect(NetScopeTheme.cardShadow());

        card.getChildren().add(NetScopeTheme.cardTitle("Studio Workflows"));

        FlowPane grid = new FlowPane(10, 10);
        grid.getChildren().addAll(
                workflowTile("Edit Topology", "Drag devices, wire links, inspect IPs & weights.", NavigationSection.WORKSPACE, accent),
                workflowTile("Simulate Traffic", "Animate packets, step ticks, fail links live.", NavigationSection.SIMULATION, NetScopeTheme.SUCCESS),
                workflowTile("Compare Routes", "Inspect BFS min-hop vs Dijkstra min-cost paths.", NavigationSection.ROUTING, NetScopeTheme.INFO),
                workflowTile("Inspect Analytics", "Monitor delivery rate, loss, and latency charts.", NavigationSection.ANALYTICS, NetScopeTheme.WARNING)
        );
        card.getChildren().add(grid);
        return card;
    }

    private VBox workflowTile(String title, String desc, NavigationSection target, String colorHex) {
        VBox tile = new VBox(5);
        tile.setPrefWidth(220);
        tile.setPadding(new Insets(12));
        String base = "-fx-background-color: #0D1729; -fx-background-radius: 10; -fx-border-color: #223454; -fx-border-radius: 10; -fx-cursor: hand;";
        String hover = "-fx-background-color: #13223B; -fx-background-radius: 10; -fx-border-color: " + colorHex + "; -fx-border-radius: 10; -fx-cursor: hand;";
        tile.setStyle(base);
        tile.setOnMouseEntered(e -> tile.setStyle(hover));
        tile.setOnMouseExited(e -> tile.setStyle(base));
        tile.setOnMouseClicked(e -> context.navigateTo(target));

        Label t = new Label(title);
        t.setFont(Font.font(NetScopeTheme.FONT_FAMILY, FontWeight.BOLD, 13));
        t.setTextFill(Color.web(colorHex));
        Label d = new Label(desc);
        d.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 11.5));
        d.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        d.setWrapText(true);
        tile.getChildren().addAll(t, d);
        return tile;
    }

    private VBox buildModuleIntegrationCard(String accent) {
        VBox card = new VBox(10);
        card.setPadding(new Insets(18));
        card.setStyle(NetScopeTheme.cardStyle());
        card.setEffect(NetScopeTheme.cardShadow());

        card.getChildren().add(NetScopeTheme.cardTitle("Module Architecture & Integration Status"));

        boolean engineMock = context.network().isMockImplementation() || context.simulation().isMockImplementation();
        boolean routingMock = context.routing().isMockImplementation() || context.analytics().isMockImplementation();
        boolean storageMock = context.storage().isMockImplementation() || context.templates().isMockImplementation();

        card.getChildren().addAll(
                moduleRow("netscope-api", "Project Lead (Contracts Frozen)", "CONTRACTS READY", NetScopeTheme.SUCCESS),
                moduleRow("netscope-ui", "Project Lead (JavaFX 21)", "JAVAFX 21 ACTIVE", accent),
                moduleRow("netscope-engine", "Acer Nitro (NetworkService + SimulationService)",
                        engineMock ? "MOCK ACTIVE" : "INTEGRATED",
                        engineMock ? NetScopeTheme.WARNING : NetScopeTheme.SUCCESS),
                moduleRow("netscope-routing", "Lenovo LOQ (RoutingService + AnalyticsService)",
                        routingMock ? "MOCK ACTIVE" : "INTEGRATED",
                        routingMock ? NetScopeTheme.WARNING : NetScopeTheme.SUCCESS),
                moduleRow("netscope-storage", "Old Lenovo (StorageService + TopologyTemplateService)",
                        storageMock ? "MOCK ACTIVE" : "INTEGRATED",
                        storageMock ? NetScopeTheme.WARNING : NetScopeTheme.SUCCESS)
        );
        return card;
    }

    private HBox moduleRow(String module, String owner, String statusText, String statusColor) {
        HBox row = new HBox(10);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(8, 10, 8, 10));
        row.setStyle("-fx-background-color: #0D1729; -fx-background-radius: 8; -fx-border-color: #1E2E4A; -fx-border-radius: 8;");

        VBox labels = new VBox(2);
        Label modLbl = new Label(module);
        modLbl.setFont(Font.font(NetScopeTheme.FONT_MONO, FontWeight.BOLD, 12));
        modLbl.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));
        Label ownerLbl = new Label("Owner: " + owner);
        ownerLbl.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 11));
        ownerLbl.setTextFill(Color.web(NetScopeTheme.TEXT_MUTED));
        labels.getChildren().addAll(modLbl, ownerLbl);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label badge = NetScopeTheme.badge(statusText, statusColor);
        row.getChildren().addAll(labels, spacer, badge);
        return row;
    }

    public void refresh() {
        NetworkTopology topology = context.network().getTopology();
        long onlineDevices = topology.devices().stream().filter(d -> d.status() == DeviceStatus.ONLINE).count();
        long activeLinks = topology.connections().stream().filter(c -> c.status() != ConnectionStatus.DOWN).count();

        devicesKpiValue.setText(String.valueOf(topology.devices().size()));
        devicesKpiSub.setText(onlineDevices + " online • Topology: " + topology.name());

        linksKpiValue.setText(String.valueOf(topology.connections().size()));
        linksKpiSub.setText(activeLinks + " active • " + (topology.connections().size() - activeLinks) + " down");

        SimulationSnapshot snap = context.simulation().getSnapshot();
        simKpiValue.setText(snap.state().getLabel().toUpperCase());
        simKpiSub.setText(snap.mockData()
                ? "Mock Engine • Tick " + snap.currentTick() + " • " + snap.deliveredCount() + " delivered"
                : "Live Engine • Tick " + snap.currentTick());

        routingKpiValue.setText(context.routing().isMockImplementation() ? "MOCK BFS/DIJKSTRA" : "LIVE ROUTING");
        routingKpiSub.setText("Default algorithm: " + context.preferences().get().defaultAlgorithm().name());
    }
}
