package com.netscope.ui.view;

import com.netscope.api.model.AnalyticsReport;
import com.netscope.api.model.DataProvenance;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.SimulationEvent;
import com.netscope.api.model.SimulationSnapshot;
import com.netscope.api.model.TimelineMetric;
import com.netscope.api.model.UserPreferences;
import com.netscope.api.service.SimulationService;
import com.netscope.ui.NavigationSection;
import com.netscope.ui.NetScopeContext;
import com.netscope.ui.theme.NetScopeTheme;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.chart.AreaChart;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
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

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Network Analytics Dashboard featuring live KPIs, JavaFX charts, activity timeline,
 * and explicit provenance indicators distinguishing mock baseline data from actual simulation runs.
 */
public class AnalyticsDashboardView extends ScrollPane {

    private final NetScopeContext context;
    private final VBox root = new VBox(16);

    private final Label provenanceBadge = NetScopeTheme.badge("MOCK DATA", NetScopeTheme.WARNING);
    private final Label provenanceDesc = new Label();

    private final Label devKpi = new Label();
    private final Label connKpi = new Label();
    private final Label deliveryKpi = new Label();
    private final Label latencyKpi = new Label();
    private final Label lossKpi = new Label();

    private final AreaChart<String, Number> latencyChart;
    private final BarChart<String, Number> trafficBarChart;
    private final VBox timelineFeed = new VBox(8);

    private final Consumer<com.netscope.api.model.NetworkTopology> topologyListener;
    private final SimulationService.SimulationListener simulationListener;
    private final Consumer<UserPreferences> prefListener;

    public AnalyticsDashboardView(NetScopeContext context) {
        this.context = context;
        NetScopeTheme.styleDarkScrollPane(this);
        setFitToWidth(true);

        latencyChart = createLatencyChart();
        trafficBarChart = createTrafficBarChart();

        root.setPadding(new Insets(20));
        root.setStyle("-fx-background-color: transparent;");
        setContent(root);

        buildLayout();
        refresh();

        this.topologyListener = t -> Platform.runLater(this::refresh);
        this.simulationListener = s -> Platform.runLater(this::refresh);
        this.prefListener = p -> Platform.runLater(() -> {
            buildLayout();
            refresh();
        });
        context.network().addTopologyListener(topologyListener);
        context.simulation().addListener(simulationListener);
        context.preferences().addListener(prefListener);
    }

    public void dispose() {
        context.network().removeTopologyListener(topologyListener);
        context.simulation().removeListener(simulationListener);
        context.preferences().removeListener(prefListener);
    }

    private void buildLayout() {
        root.getChildren().clear();

        // Provenance Banner
        HBox banner = new HBox(12);
        banner.setAlignment(Pos.CENTER_LEFT);
        banner.setPadding(new Insets(12, 16, 12, 16));
        banner.setStyle(NetScopeTheme.cardStyle());

        VBox bannerText = new VBox(3);
        HBox titleRow = new HBox(10, NetScopeTheme.cardTitle("Telemetry & Analytics Provenance"), provenanceBadge);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        provenanceDesc.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 12));
        provenanceDesc.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        provenanceDesc.setWrapText(true);
        bannerText.getChildren().addAll(titleRow, provenanceDesc);
        HBox.setHgrow(bannerText, Priority.ALWAYS);

        Button goSimBtn = new Button("Open Packet Simulation");
        NetScopeTheme.styleSecondaryButton(goSimBtn);
        goSimBtn.setOnAction(e -> context.navigateTo(NavigationSection.SIMULATION));

        Button refreshBtn = new Button("Refresh Metrics");
        NetScopeTheme.stylePrimaryButton(refreshBtn, NetScopeTheme.accentHex(context.preferences().get().accentTheme()));
        refreshBtn.setOnAction(e -> refresh());

        banner.getChildren().addAll(bannerText, goSimBtn, refreshBtn);

        // KPI Cards
        FlowPane kpis = new FlowPane(12, 12);
        kpis.getChildren().addAll(
                kpiCard("Total Devices", devKpi, "#22D3EE"),
                kpiCard("Active Connections", connKpi, NetScopeTheme.INFO),
                kpiCard("Delivery Rate", deliveryKpi, NetScopeTheme.SUCCESS),
                kpiCard("Simulated Latency", latencyKpi, "#A78BFA"),
                kpiCard("Packet Loss", lossKpi, NetScopeTheme.DANGER)
        );

        // Charts Row
        HBox chartsRow = new HBox(14);
        VBox leftChartCard = new VBox(8, NetScopeTheme.cardTitle("Simulated Latency & Utilization Timeline"), latencyChart);
        leftChartCard.setPadding(new Insets(14));
        leftChartCard.setStyle(NetScopeTheme.cardStyle());
        HBox.setHgrow(leftChartCard, Priority.ALWAYS);

        VBox rightChartCard = new VBox(8, NetScopeTheme.cardTitle("Delivered vs Dropped & Node Mix"), trafficBarChart);
        rightChartCard.setPadding(new Insets(14));
        rightChartCard.setStyle(NetScopeTheme.cardStyle());
        HBox.setHgrow(rightChartCard, Priority.ALWAYS);

        chartsRow.getChildren().addAll(leftChartCard, rightChartCard);

        // Activity Timeline Card
        VBox timelineCard = new VBox(10);
        timelineCard.setPadding(new Insets(16));
        timelineCard.setStyle(NetScopeTheme.cardStyle());
        timelineCard.getChildren().addAll(NetScopeTheme.cardTitle("Network Activity Timeline"), timelineFeed);

        root.getChildren().addAll(banner, kpis, chartsRow, timelineCard);
    }

    private VBox kpiCard(String title, Label valueLbl, String colorHex) {
        VBox card = new VBox(4);
        card.setPadding(new Insets(14));
        card.setPrefWidth(195);
        card.setMinWidth(175);
        card.setStyle(NetScopeTheme.cardStyle());
        valueLbl.setFont(Font.font(NetScopeTheme.FONT_MONO, FontWeight.BOLD, 21));
        valueLbl.setTextFill(Color.web(colorHex));
        card.getChildren().addAll(NetScopeTheme.fieldLabel(title), valueLbl);
        return card;
    }

    private AreaChart<String, Number> createLatencyChart() {
        CategoryAxis xAxis = new CategoryAxis();
        NumberAxis yAxis = new NumberAxis();
        xAxis.setTickLabelFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        yAxis.setTickLabelFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        yAxis.setLabel("ms / %");

        AreaChart<String, Number> chart = new AreaChart<>(xAxis, yAxis);
        chart.setPrefHeight(270);
        chart.setAnimated(false);
        chart.setStyle("-fx-background-color: transparent;");
        return chart;
    }

    private BarChart<String, Number> createTrafficBarChart() {
        CategoryAxis xAxis = new CategoryAxis();
        NumberAxis yAxis = new NumberAxis();
        xAxis.setTickLabelFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        yAxis.setTickLabelFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        yAxis.setLabel("Count");

        BarChart<String, Number> chart = new BarChart<>(xAxis, yAxis);
        chart.setPrefHeight(270);
        chart.setAnimated(false);
        chart.setStyle("-fx-background-color: transparent;");
        return chart;
    }

    public void refresh() {
        try {
            SimulationSnapshot snap = context.simulation().getSnapshot();
            AnalyticsReport report = context.analytics().generateReport(context.network().getTopology(), snap);

            String provColor = switch (report.provenance()) {
                case LIVE_SIMULATION -> NetScopeTheme.SUCCESS;
                case HYBRID -> NetScopeTheme.INFO;
                case MOCK_DATA -> NetScopeTheme.WARNING;
            };
            provenanceBadge.setText(report.provenance().getLabel().toUpperCase());
            provenanceBadge.setStyle(NetScopeTheme.badge(provenanceBadge.getText(), provColor).getStyle());
            provenanceDesc.setText(report.sourceDescription());

            devKpi.setText(report.onlineDevices() + " / " + report.totalDevices());
            connKpi.setText(report.activeConnections() + " / " + report.totalConnections());
            deliveryKpi.setText(report.totalPackets() == 0 ? "—" : String.format("%.1f%%", report.packetDeliveryRatePercent()));
            latencyKpi.setText(String.format("%.1f ms", report.averageLatencyMs()));
            lossKpi.setText(report.totalPackets() == 0 ? "—" : String.format("%.1f%%", report.packetLossPercent()));

            updateCharts(report);
            updateTimelineFeed(report, snap);
        } catch (Exception ex) {
            provenanceBadge.setText("UNAVAILABLE");
            provenanceBadge.setStyle(NetScopeTheme.badge("UNAVAILABLE", NetScopeTheme.DANGER).getStyle());
            provenanceDesc.setText("Analytics refresh error: " + ex.getMessage());
        }
    }

    private void updateCharts(AnalyticsReport report) {
        latencyChart.getData().clear();
        XYChart.Series<String, Number> latSeries = new XYChart.Series<>();
        latSeries.setName(report.provenance() == DataProvenance.MOCK_DATA ? "Mock Avg Latency (ms)" : "Simulated Latency (ms)");
        XYChart.Series<String, Number> utilSeries = new XYChart.Series<>();
        utilSeries.setName(report.provenance() == DataProvenance.MOCK_DATA ? "Mock Utilization (%)" : "Traffic Activity (%)");

        for (TimelineMetric m : report.timeline()) {
            latSeries.getData().add(new XYChart.Data<>(m.timestampLabel(), m.averageLatencyMs()));
            utilSeries.getData().add(new XYChart.Data<>(m.timestampLabel(), m.utilizationPercent()));
        }
        latencyChart.getData().add(latSeries);
        latencyChart.getData().add(utilSeries);

        trafficBarChart.getData().clear();
        XYChart.Series<String, Number> delSeries = new XYChart.Series<>();
        delSeries.setName("Delivered");
        XYChart.Series<String, Number> drpSeries = new XYChart.Series<>();
        drpSeries.setName("Dropped");

        for (TimelineMetric m : report.timeline()) {
            delSeries.getData().add(new XYChart.Data<>(m.timestampLabel(), m.deliveredPackets()));
            drpSeries.getData().add(new XYChart.Data<>(m.timestampLabel(), m.droppedPackets()));
        }
        trafficBarChart.getData().add(delSeries);
        trafficBarChart.getData().add(drpSeries);

        Platform.runLater(() -> {
            styleChartPlot(latencyChart, "#22D3EE", "#38BDF8");
            styleChartPlot(trafficBarChart, NetScopeTheme.SUCCESS, NetScopeTheme.DANGER);
        });
    }

    private void styleChartPlot(XYChart<String, Number> chart, String color1, String color2) {
        Node plot = chart.lookup(".chart-plot-background");
        if (plot != null) {
            plot.setStyle("-fx-background-color: #0A1324;");
        }
        Node legend = chart.lookup(".chart-legend");
        if (legend != null) {
            legend.setStyle("-fx-background-color: #0D1729; -fx-border-color: #223454; -fx-border-radius: 6; -fx-background-radius: 6;");
        }
        for (Node lbl : chart.lookupAll(".chart-legend-item")) {
            lbl.setStyle("-fx-text-fill: #CBD5E1;");
        }
        for (Node axis : chart.lookupAll(".axis")) {
            axis.setStyle("-fx-tick-label-fill: #94A3B8;");
        }
        for (Node lbl : chart.lookupAll(".axis-label")) {
            lbl.setStyle("-fx-text-fill: #94A3B8;");
        }
        for (Node line : chart.lookupAll(".chart-horizontal-grid-lines")) {
            line.setStyle("-fx-stroke: #1D2E4D;");
        }
        for (Node line : chart.lookupAll(".chart-vertical-grid-lines")) {
            line.setStyle("-fx-stroke: #15233C;");
        }
        for (Node n : chart.lookupAll(".series0")) {
            if (chart instanceof BarChart) {
                n.setStyle("-fx-bar-fill: " + color1 + ";");
            } else {
                n.setStyle("-fx-stroke: " + color1 + "; -fx-fill: " + color1 + "33;");
            }
        }
        for (Node n : chart.lookupAll(".series1")) {
            if (chart instanceof BarChart) {
                n.setStyle("-fx-bar-fill: " + color2 + ";");
            } else {
                n.setStyle("-fx-stroke: " + color2 + "; -fx-fill: " + color2 + "22;");
            }
        }
        for (Node n : chart.lookupAll(".chart-series-area-line.series0")) {
            n.setStyle("-fx-stroke: " + color1 + "; -fx-stroke-width: 2.2;");
        }
        for (Node n : chart.lookupAll(".chart-series-area-fill.series0")) {
            n.setStyle("-fx-fill: " + color1 + "2E;");
        }
        for (Node n : chart.lookupAll(".chart-series-area-line.series1")) {
            n.setStyle("-fx-stroke: " + color2 + "; -fx-stroke-width: 2.0;");
        }
        for (Node n : chart.lookupAll(".chart-series-area-fill.series1")) {
            n.setStyle("-fx-fill: " + color2 + "22;");
        }
        for (Node n : chart.lookupAll(".chart-area-symbol.series0")) {
            n.setStyle("-fx-background-color: " + color1 + ", #0A1324;");
        }
        for (Node n : chart.lookupAll(".chart-area-symbol.series1")) {
            n.setStyle("-fx-background-color: " + color2 + ", #0A1324;");
        }
    }

    private void updateTimelineFeed(AnalyticsReport report, SimulationSnapshot snap) {
        timelineFeed.getChildren().clear();

        // Hardware composition summary row
        StringBuilder mix = new StringBuilder("Topology Composition: ");
        for (Map.Entry<DeviceType, Integer> entry : report.deviceTypeCounts().entrySet()) {
            mix.append(entry.getKey().getShortPrefix()).append("=").append(entry.getValue()).append("  ");
        }
        Label mixLbl = new Label(mix.toString().trim());
        mixLbl.setFont(Font.font(NetScopeTheme.FONT_MONO, 11.5));
        mixLbl.setTextFill(Color.web("#22D3EE"));
        timelineFeed.getChildren().add(mixLbl);

        List<SimulationEvent> events = snap.recentEvents();
        if (events.isEmpty()) {
            Label empty = new Label("No simulation events recorded yet. Timeline chart above uses mock baseline points until Packet Simulation is executed.");
            empty.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 12));
            empty.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
            empty.setWrapText(true);
            timelineFeed.getChildren().add(empty);
            return;
        }

        int start = Math.max(0, events.size() - 10);
        for (int i = events.size() - 1; i >= start; i--) {
            SimulationEvent evt = events.get(i);
            HBox row = new HBox(10);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(7, 10, 7, 10));
            row.setStyle("-fx-background-color: #0D1729; -fx-background-radius: 8; -fx-border-color: #1F304D; -fx-border-radius: 8;");

            Label tick = NetScopeTheme.badge("T" + evt.tick(), NetScopeTheme.INFO);
            Label msg = new Label(evt.message());
            msg.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 12));
            msg.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));
            msg.setWrapText(true);
            Region sp = new Region();
            HBox.setHgrow(sp, Priority.ALWAYS);
            row.getChildren().addAll(tick, msg, sp);
            timelineFeed.getChildren().add(row);
        }
    }
}
