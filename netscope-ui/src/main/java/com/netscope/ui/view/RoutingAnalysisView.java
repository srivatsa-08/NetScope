package com.netscope.ui.view;

import com.netscope.api.model.Device;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.RouteComparison;
import com.netscope.api.model.RouteResult;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.UserPreferences;
import com.netscope.ui.NetScopeContext;
import com.netscope.ui.components.TopologyCanvasPane;
import com.netscope.ui.theme.NetScopeTheme;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.util.StringConverter;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Routing Analysis studio supporting BFS and Dijkstra calculation, route visualization,
 * side-by-side comparison, and explicit unreachable-destination diagnostics.
 */
public class RoutingAnalysisView extends BorderPane {

    private final NetScopeContext context;
    private final TopologyCanvasPane canvas;

    private final ComboBox<Device> sourceCombo = new ComboBox<>();
    private final ComboBox<Device> destCombo = new ComboBox<>();
    private final ComboBox<RoutingAlgorithm> highlightAlgCombo = new ComboBox<>();
    private final Label mockBadge = NetScopeTheme.badge("MOCK ROUTING SERVICE", NetScopeTheme.WARNING);

    private final VBox bfsCard = new VBox(8);
    private final VBox dijkstraCard = new VBox(8);
    private final VBox comparisonBanner = new VBox(6);
    private final Button analyzeBtn = new Button("Analyze & Compare Routes");

    private final Consumer<NetworkTopology> topologyListener;
    private final Consumer<UserPreferences> prefListener;

    public RoutingAnalysisView(NetScopeContext context) {
        this.context = context;
        this.canvas = new TopologyCanvasPane(context.preferences());
        this.canvas.setMode(TopologyCanvasPane.InteractionMode.READ_ONLY);

        setPadding(new Insets(14));
        setStyle("-fx-background-color: transparent;");

        setTop(buildTopBar());
        setCenter(buildSplit());

        refreshTopology(context.network().getTopology());
        Platform.runLater(canvas::fitToScreen);

        this.topologyListener = t -> Platform.runLater(() -> refreshTopology(t));
        this.prefListener = prefs -> Platform.runLater(() -> {
            NetScopeTheme.stylePrimaryButton(analyzeBtn, NetScopeTheme.accentHex(prefs.accentTheme()));
            analyze();
        });
        context.network().addTopologyListener(topologyListener);
        context.preferences().addListener(prefListener);
    }

    public void dispose() {
        context.network().removeTopologyListener(topologyListener);
        context.preferences().removeListener(prefListener);
        canvas.dispose();
    }

    public TopologyCanvasPane getCanvas() {
        return canvas;
    }

    private VBox buildTopBar() {
        String accent = NetScopeTheme.accentHex(context.preferences().get().accentTheme());
        VBox box = new VBox(10);
        box.setPadding(new Insets(12, 14, 12, 14));
        box.setStyle(NetScopeTheme.cardStyle());
        BorderPane.setMargin(box, new Insets(0, 0, 12, 0));

        HBox head = new HBox(10);
        head.setAlignment(Pos.CENTER_LEFT);
        head.getChildren().add(NetScopeTheme.cardTitle("Routing Path Analyzer (BFS vs Dijkstra)"));
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        mockBadge.setVisible(context.routing().isMockImplementation());
        head.getChildren().addAll(sp, mockBadge);

        FlowPane controls = new FlowPane(10, 8);
        controls.setAlignment(Pos.CENTER_LEFT);

        configureDeviceCombo(sourceCombo);
        configureDeviceCombo(destCombo);
        sourceCombo.setPrefWidth(185);
        destCombo.setPrefWidth(185);

        highlightAlgCombo.getItems().setAll(RoutingAlgorithm.values());
        highlightAlgCombo.setValue(context.preferences().get().defaultAlgorithm());
        highlightAlgCombo.setPrefWidth(200);
        NetScopeTheme.styleComboBox(highlightAlgCombo);

        NetScopeTheme.stylePrimaryButton(analyzeBtn, accent);
        analyzeBtn.setOnAction(e -> analyze());

        Button fitBtn = new Button("Fit Topology");
        NetScopeTheme.styleSecondaryButton(fitBtn);
        fitBtn.setOnAction(e -> canvas.fitToScreen());

        sourceCombo.setOnAction(e -> analyze());
        destCombo.setOnAction(e -> analyze());
        highlightAlgCombo.setOnAction(e -> analyze());

        controls.getChildren().addAll(
                labeled("Source Node", sourceCombo),
                labeled("Destination Node", destCombo),
                labeled("Canvas Highlight", highlightAlgCombo),
                analyzeBtn,
                fitBtn
        );

        box.getChildren().addAll(head, controls);
        return box;
    }

    private SplitPane buildSplit() {
        VBox analysisPanel = new VBox(12);
        analysisPanel.setPadding(new Insets(0, 4, 4, 4));

        comparisonBanner.setPadding(new Insets(14));
        comparisonBanner.setStyle(NetScopeTheme.cardStyle());

        bfsCard.setPadding(new Insets(14));
        bfsCard.setStyle(NetScopeTheme.cardStyle());

        dijkstraCard.setPadding(new Insets(14));
        dijkstraCard.setStyle(NetScopeTheme.cardStyle());

        analysisPanel.getChildren().addAll(comparisonBanner, bfsCard, dijkstraCard);

        ScrollPane analysisScroll = new ScrollPane(analysisPanel);
        NetScopeTheme.styleDarkScrollPane(analysisScroll);
        analysisScroll.setFitToWidth(true);
        analysisScroll.setMinWidth(300);
        analysisScroll.setPrefWidth(385);

        SplitPane split = new SplitPane(canvas, analysisScroll);
        split.setStyle("-fx-background-color: transparent; -fx-padding: 0;");
        split.setDividerPositions(0.64);
        SplitPane.setResizableWithParent(analysisScroll, false);
        return split;
    }

    private void refreshTopology(NetworkTopology topology) {
        canvas.setTopology(topology);
        List<Device> devices = topology.devices();
        String prevSrc = sourceCombo.getValue() != null ? sourceCombo.getValue().id() : null;
        String prevDst = destCombo.getValue() != null ? destCombo.getValue().id() : null;

        sourceCombo.getItems().setAll(devices);
        destCombo.getItems().setAll(devices);

        if (!devices.isEmpty()) {
            sourceCombo.setValue(devices.stream().filter(d -> d.id().equals(prevSrc)).findFirst().orElse(devices.get(0)));
            Device fallbackDst = devices.size() > 1 ? devices.get(devices.size() - 1) : devices.get(0);
            destCombo.setValue(devices.stream().filter(d -> d.id().equals(prevDst)).findFirst().orElse(fallbackDst));
        }
        analyze();
    }

    private void analyze() {
        NetworkTopology topology = context.network().getTopology();
        Device src = sourceCombo.getValue();
        Device dst = destCombo.getValue();
        if (src == null || dst == null) {
            canvas.setHighlightedRoute(null);
            comparisonBanner.getChildren().setAll(NetScopeTheme.cardTitle("No Devices Available"),
                    NetScopeTheme.sectionSubtitle("Add devices in Network Workspace or load a template first."));
            bfsCard.getChildren().clear();
            dijkstraCard.getChildren().clear();
            return;
        }

        RouteComparison comparison = context.routing().compareRoutes(topology, src.id(), dst.id());
        RoutingAlgorithm selectedAlg = highlightAlgCombo.getValue() != null ? highlightAlgCombo.getValue() : RoutingAlgorithm.DIJKSTRA;
        RouteResult active = selectedAlg == RoutingAlgorithm.BFS ? comparison.bfsRoute() : comparison.dijkstraRoute();
        canvas.setHighlightedRoute(active);

        renderComparisonBanner(comparison);
        renderRouteCard(bfsCard, comparison.bfsRoute(), topology, selectedAlg == RoutingAlgorithm.BFS, NetScopeTheme.INFO);
        renderRouteCard(dijkstraCard, comparison.dijkstraRoute(), topology, selectedAlg == RoutingAlgorithm.DIJKSTRA,
                NetScopeTheme.accentHex(context.preferences().get().accentTheme()));
    }

    private void renderComparisonBanner(RouteComparison comparison) {
        comparisonBanner.getChildren().clear();
        boolean bothUnreachable = !comparison.bfsRoute().reachable() && !comparison.dijkstraRoute().reachable();
        comparisonBanner.setStyle(bothUnreachable
                ? "-fx-background-color: rgba(239,68,68,0.12); -fx-background-radius: 12; -fx-border-color: rgba(239,68,68,0.55); -fx-border-radius: 12;"
                : NetScopeTheme.cardStyle());

        HBox titleRow = new HBox(8,
                NetScopeTheme.cardTitle(bothUnreachable ? "Unreachable Destination" : "Algorithm Comparison"),
                NetScopeTheme.badge(bothUnreachable ? "NO PATH" : "COMPARED", bothUnreachable ? NetScopeTheme.DANGER : NetScopeTheme.SUCCESS)
        );
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Label rec = new Label(comparison.recommendation());
        rec.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 12));
        rec.setTextFill(Color.web(bothUnreachable ? "#FCA5A5" : NetScopeTheme.TEXT_SECONDARY));
        rec.setWrapText(true);

        comparisonBanner.getChildren().addAll(titleRow, rec);
    }

    private void renderRouteCard(VBox card, RouteResult route, NetworkTopology topology, boolean highlighted, String accentHex) {
        card.getChildren().clear();
        card.setStyle(highlighted ? NetScopeTheme.elevatedCardStyle(accentHex) : NetScopeTheme.cardStyle());

        HBox top = new HBox(8);
        top.setAlignment(Pos.CENTER_LEFT);
        top.getChildren().addAll(
                NetScopeTheme.cardTitle(route.algorithm().getDisplayName()),
                NetScopeTheme.badge(route.reachable() ? "REACHABLE" : "UNREACHABLE",
                        route.reachable() ? accentHex : NetScopeTheme.DANGER)
        );
        if (highlighted) {
            top.getChildren().add(NetScopeTheme.badge("ACTIVE ON CANVAS", NetScopeTheme.SUCCESS));
        }

        if (!route.reachable()) {
            Label reason = new Label(route.summary());
            reason.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 12));
            reason.setTextFill(Color.web("#FCA5A5"));
            reason.setWrapText(true);
            card.getChildren().addAll(top, reason);
            return;
        }

        HBox metrics = new HBox(18);
        metrics.getChildren().addAll(
                metricPill("Hop Count", String.valueOf(route.hopCount()), accentHex),
                metricPill("Path Cost", String.format("%.1f", route.totalCost()), NetScopeTheme.INFO),
                metricPill("Est. Latency", String.format("%.1f ms", route.estimatedLatencyMs()), NetScopeTheme.SUCCESS)
        );

        String pathText = route.devicePath().stream()
                .map(id -> topology.devices().stream().filter(d -> d.id().equals(id)).map(Device::name).findFirst().orElse(id))
                .collect(Collectors.joining("  →  "));
        Label pathLbl = new Label(pathText);
        pathLbl.setFont(Font.font(NetScopeTheme.FONT_MONO, 11.5));
        pathLbl.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));
        pathLbl.setWrapText(true);
        pathLbl.setPadding(new Insets(8));
        pathLbl.setStyle("-fx-background-color: #0B1324; -fx-background-radius: 8; -fx-border-color: #1F304D; -fx-border-radius: 8;");

        Button focusBtn = new Button("Highlight on Canvas");
        NetScopeTheme.styleSecondaryButton(focusBtn);
        focusBtn.setOnAction(e -> highlightAlgCombo.setValue(route.algorithm()));

        card.getChildren().addAll(top, metrics, pathLbl, focusBtn);
    }

    private VBox metricPill(String label, String val, String colorHex) {
        VBox v = new VBox(2);
        Label l = NetScopeTheme.fieldLabel(label);
        Label vl = new Label(val);
        vl.setFont(Font.font(NetScopeTheme.FONT_MONO, FontWeight.BOLD, 16));
        vl.setTextFill(Color.web(colorHex));
        v.getChildren().addAll(l, vl);
        return v;
    }

    private VBox labeled(String title, javafx.scene.Node n) {
        VBox box = new VBox(4);
        box.getChildren().addAll(NetScopeTheme.fieldLabel(title), n);
        return box;
    }

    private void configureDeviceCombo(ComboBox<Device> combo) {
        NetScopeTheme.styleComboBox(combo);
        combo.setConverter(new StringConverter<>() {
            @Override
            public String toString(Device d) {
                return d == null ? "" : d.name() + " (" + d.ipAddress() + ")";
            }

            @Override
            public Device fromString(String s) {
                return null;
            }
        });
    }
}
