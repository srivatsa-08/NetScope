package com.netscope.ui.view;

import com.netscope.api.exception.NetScopeException;
import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.Packet;
import com.netscope.api.model.PacketProtocol;
import com.netscope.api.model.PacketStatus;
import com.netscope.api.model.RouteResult;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.SimulationConfig;
import com.netscope.api.model.SimulationEvent;
import com.netscope.api.model.SimulationSnapshot;
import com.netscope.api.model.SimulationState;
import com.netscope.api.model.UserPreferences;
import com.netscope.api.service.SimulationService;
import com.netscope.ui.NetScopeContext;
import com.netscope.ui.components.TopologyCanvasPane;
import com.netscope.ui.theme.NetScopeTheme;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Slider;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.util.StringConverter;

import java.util.List;
import java.util.function.Consumer;

/**
 * Interactive packet simulation studio with animated transit, lifecycle controls,
 * link fault injection, packet status inspection, and real-time event timeline.
 */
public class PacketSimulationView extends BorderPane {

    private final NetScopeContext context;
    private final TopologyCanvasPane canvas;

    private final ComboBox<Device> sourceCombo = new ComboBox<>();
    private final ComboBox<Device> destCombo = new ComboBox<>();
    private final ComboBox<PacketProtocol> protocolCombo = new ComboBox<>();
    private final ComboBox<RoutingAlgorithm> algorithmCombo = new ComboBox<>();
    private final TextField packetSizeField = new TextField("512");
    private final TextField packetCountField = new TextField("8");
    private final Slider speedSlider = new Slider(0.25, 4.0, 1.0);
    private final Label speedValueLabel = new Label("1.0x");

    private final Button startBtn = new Button("Start");
    private final Button pauseResumeBtn = new Button("Pause");
    private final Button stepBtn = new Button("Step");
    private final Button resetBtn = new Button("Reset");

    private final Label stateBadge = NetScopeTheme.badge("IDLE", NetScopeTheme.TEXT_SECONDARY);
    private final Label mockBadge = NetScopeTheme.badge("MOCK SIMULATION ENGINE", NetScopeTheme.WARNING);
    private final Label statsSummary = new Label("Delivered: 0  •  Dropped: 0  •  Queued/Active: 0  •  Avg Latency: 0.0 ms");

    private final ListView<Connection> linkControlList = new ListView<>();
    private final ListView<Packet> packetListView = new ListView<>();
    private final ListView<SimulationEvent> eventLogList = new ListView<>();

    private String lastRenderedEventMarker = "";
    private final Consumer<NetworkTopology> topologyListener;
    private final SimulationService.SimulationListener simulationListener;
    private final Consumer<UserPreferences> prefListener;

    public PacketSimulationView(NetScopeContext context) {
        this.context = context;
        this.canvas = new TopologyCanvasPane(context.preferences());
        this.canvas.setMode(TopologyCanvasPane.InteractionMode.READ_ONLY);

        setPadding(new Insets(14));
        setStyle("-fx-background-color: transparent;");

        setTop(buildControlsBar());
        setCenter(buildMainSplit());
        setBottom(buildLegendAndStatsBar());

        refreshDevices(context.network().getTopology());
        updateSnapshot(context.simulation().getSnapshot());
        Platform.runLater(canvas::fitToScreen);

        this.topologyListener = t -> Platform.runLater(() -> refreshDevices(t));
        this.simulationListener = s -> Platform.runLater(() -> updateSnapshot(s));
        this.prefListener = prefs -> Platform.runLater(() -> {
            String accent = NetScopeTheme.accentHex(prefs.accentTheme());
            NetScopeTheme.stylePrimaryButton(startBtn, accent);
            speedValueLabel.setTextFill(Color.web(accent));
            if (context.simulation().getSnapshot().state() == SimulationState.IDLE) {
                speedSlider.setValue(prefs.animationSpeed());
                packetSizeField.setText(String.valueOf(prefs.defaultPacketSizeBytes()));
                algorithmCombo.setValue(prefs.defaultAlgorithm());
            }
        });

        context.network().addTopologyListener(topologyListener);
        context.simulation().addListener(simulationListener);
        context.preferences().addListener(prefListener);
    }

    public void dispose() {
        context.network().removeTopologyListener(topologyListener);
        context.simulation().removeListener(simulationListener);
        context.preferences().removeListener(prefListener);
        canvas.dispose();
    }

    public TopologyCanvasPane getCanvas() {
        return canvas;
    }

    private VBox buildControlsBar() {
        String accent = NetScopeTheme.accentHex(context.preferences().get().accentTheme());
        VBox wrapper = new VBox(10);
        wrapper.setPadding(new Insets(12, 14, 12, 14));
        wrapper.setStyle(NetScopeTheme.cardStyle());
        BorderPane.setMargin(wrapper, new Insets(0, 0, 12, 0));

        HBox headerRow = new HBox(10);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        headerRow.getChildren().addAll(
                NetScopeTheme.cardTitle("Packet Simulation Controls"),
                stateBadge
        );
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        mockBadge.setVisible(context.simulation().isMockImplementation());
        headerRow.getChildren().addAll(spacer, mockBadge);

        FlowPane controls = new FlowPane(10, 8);
        controls.setAlignment(Pos.CENTER_LEFT);

        configureDeviceCombo(sourceCombo);
        configureDeviceCombo(destCombo);
        sourceCombo.setPrefWidth(155);
        destCombo.setPrefWidth(155);

        protocolCombo.getItems().setAll(PacketProtocol.values());
        protocolCombo.setValue(PacketProtocol.TCP);
        protocolCombo.setPrefWidth(130);
        NetScopeTheme.styleComboBox(protocolCombo);

        algorithmCombo.getItems().setAll(RoutingAlgorithm.values());
        algorithmCombo.setValue(context.preferences().get().defaultAlgorithm());
        algorithmCombo.setPrefWidth(180);
        NetScopeTheme.styleComboBox(algorithmCombo);

        packetSizeField.setPrefWidth(68);
        packetCountField.setPrefWidth(54);
        NetScopeTheme.styleTextInput(packetSizeField);
        NetScopeTheme.styleTextInput(packetCountField);
        packetSizeField.setText(String.valueOf(context.preferences().get().defaultPacketSizeBytes()));

        speedSlider.setPrefWidth(105);
        speedSlider.setValue(context.preferences().get().animationSpeed());
        speedValueLabel.setText(String.format("%.2gx", speedSlider.getValue()));
        speedValueLabel.setFont(Font.font(NetScopeTheme.FONT_MONO, FontWeight.BOLD, 12));
        speedValueLabel.setTextFill(Color.web(accent));
        speedSlider.valueProperty().addListener((obs, o, n) -> {
            double val = Math.round(n.doubleValue() * 4.0) / 4.0;
            speedValueLabel.setText(String.format("%.2gx", val));
            context.simulation().updateSpeed(val);
        });

        NetScopeTheme.stylePrimaryButton(startBtn, accent);
        NetScopeTheme.styleSecondaryButton(pauseResumeBtn);
        NetScopeTheme.styleSecondaryButton(stepBtn);
        NetScopeTheme.styleDangerButton(resetBtn);

        startBtn.setOnAction(e -> startSimulation());
        pauseResumeBtn.setOnAction(e -> togglePauseResume());
        stepBtn.setOnAction(e -> stepSimulation());
        resetBtn.setOnAction(e -> context.simulation().reset());

        Button fitBtn = new Button("Fit View");
        NetScopeTheme.styleSecondaryButton(fitBtn);
        fitBtn.setOnAction(e -> canvas.fitToScreen());

        controls.getChildren().addAll(
                labeledField("Source", sourceCombo),
                labeledField("Destination", destCombo),
                labeledField("Protocol", protocolCombo),
                labeledField("Routing", algorithmCombo),
                labeledField("Size (B)", packetSizeField),
                labeledField("Count", packetCountField),
                labeledField("Speed", new HBox(6, speedSlider, speedValueLabel)),
                new HBox(8, startBtn, pauseResumeBtn, stepBtn, resetBtn, fitBtn)
        );

        sourceCombo.setOnAction(e -> previewRoute());
        destCombo.setOnAction(e -> previewRoute());
        algorithmCombo.setOnAction(e -> previewRoute());

        wrapper.getChildren().addAll(headerRow, controls);
        return wrapper;
    }

    private SplitPane buildMainSplit() {
        VBox rightSide = new VBox(12);
        rightSide.setMinWidth(290);
        rightSide.setPrefWidth(360);

        VBox linksCard = buildLinkControlCard();
        VBox packetsCard = buildPacketsCard();
        VBox logCard = buildEventLogCard();
        VBox.setVgrow(packetsCard, Priority.SOMETIMES);
        VBox.setVgrow(logCard, Priority.ALWAYS);

        rightSide.getChildren().addAll(linksCard, packetsCard, logCard);

        SplitPane split = new SplitPane(canvas, rightSide);
        split.setStyle("-fx-background-color: transparent; -fx-padding: 0;");
        split.setDividerPositions(0.67);
        SplitPane.setResizableWithParent(rightSide, false);
        return split;
    }

    private VBox buildLinkControlCard() {
        VBox card = new VBox(8);
        card.setPadding(new Insets(12));
        card.setStyle(NetScopeTheme.cardStyle());
        card.setPrefHeight(165);

        HBox head = new HBox(8, NetScopeTheme.cardTitle("Link Fault & Restoration"),
                NetScopeTheme.badge("LIVE TOGGLE", NetScopeTheme.INFO));
        head.setAlignment(Pos.CENTER_LEFT);

        styleDarkList(linkControlList);
        linkControlList.setPlaceholder(emptyListPlaceholder("No links in topology"));
        linkControlList.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Connection item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setStyle("-fx-background-color: transparent;");
                    return;
                }
                HBox row = new HBox(8);
                row.setAlignment(Pos.CENTER_LEFT);
                row.setPadding(new Insets(4, 6, 4, 6));

                boolean isDown = item.status() == ConnectionStatus.DOWN;
                String srcName = resolveDeviceName(item.sourceDeviceId());
                String dstName = resolveDeviceName(item.targetDeviceId());
                Label name = new Label(srcName + " ↔ " + dstName);
                name.setFont(Font.font(NetScopeTheme.FONT_FAMILY, FontWeight.SEMI_BOLD, 11.5));
                name.setTextFill(Color.web(isDown ? "#FCA5A5" : NetScopeTheme.TEXT_PRIMARY));

                Region sp = new Region();
                HBox.setHgrow(sp, Priority.ALWAYS);

                Button toggleBtn = new Button(isDown ? "Restore" : "Fail Link");
                if (isDown) {
                    NetScopeTheme.styleSecondaryButton(toggleBtn);
                } else {
                    NetScopeTheme.styleDangerButton(toggleBtn);
                }
                toggleBtn.setPadding(new Insets(3, 8, 3, 8));
                toggleBtn.setOnAction(e -> {
                    try {
                        if (isDown) {
                            context.simulation().restoreConnection(item.id());
                            context.showToast("Restored link " + srcName + " ↔ " + dstName, NetScopeContext.ToastType.SUCCESS);
                        } else {
                            context.simulation().failConnection(item.id());
                            context.showToast("Injected failure on " + srcName + " ↔ " + dstName, NetScopeContext.ToastType.WARNING);
                        }
                    } catch (NetScopeException ex) {
                        context.showToast(ex.getMessage(), NetScopeContext.ToastType.ERROR);
                    }
                });

                row.getChildren().addAll(name, sp, toggleBtn);
                setGraphic(row);
                setStyle("-fx-background-color: #0D1729; -fx-background-radius: 6;");
            }
        });
        VBox.setVgrow(linkControlList, Priority.ALWAYS);
        card.getChildren().addAll(head, linkControlList);
        return card;
    }

    private VBox buildPacketsCard() {
        VBox card = new VBox(8);
        card.setPadding(new Insets(12));
        card.setStyle(NetScopeTheme.cardStyle());
        card.setPrefHeight(165);

        card.getChildren().add(NetScopeTheme.cardTitle("Packet States"));
        styleDarkList(packetListView);
        packetListView.setPlaceholder(emptyListPlaceholder("Start or Step simulation to inspect packets"));
        packetListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Packet p, boolean empty) {
                super.updateItem(p, empty);
                if (empty || p == null) {
                    setGraphic(null);
                    setStyle("-fx-background-color: transparent;");
                    return;
                }
                String color = switch (p.status()) {
                    case QUEUED -> NetScopeTheme.WARNING;
                    case IN_TRANSIT -> "#22D3EE";
                    case DELIVERED -> NetScopeTheme.SUCCESS;
                    case DROPPED -> NetScopeTheme.DANGER;
                };
                HBox row = new HBox(8);
                row.setAlignment(Pos.CENTER_LEFT);
                row.setPadding(new Insets(4, 6, 4, 6));

                Label id = new Label(p.id() + " (" + p.protocol().name() + ")");
                id.setFont(Font.font(NetScopeTheme.FONT_MONO, FontWeight.BOLD, 11));
                id.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));

                Label detail = new Label(p.status() == PacketStatus.DROPPED
                        ? p.dropReason()
                        : String.format("Hop %d/%d • %.1f ms", p.currentHopIndex(), Math.max(0, p.routePath().size() - 1), p.accumulatedLatencyMs()));
                detail.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 10.5));
                detail.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));

                Region sp = new Region();
                HBox.setHgrow(sp, Priority.ALWAYS);

                row.getChildren().addAll(id, detail, sp, NetScopeTheme.badge(p.status().getLabel(), color));
                setGraphic(row);
                setStyle("-fx-background-color: #0D1729; -fx-background-radius: 6;");
            }
        });
        VBox.setVgrow(packetListView, Priority.ALWAYS);
        card.getChildren().add(packetListView);
        return card;
    }

    private VBox buildEventLogCard() {
        VBox card = new VBox(8);
        card.setPadding(new Insets(12));
        card.setStyle(NetScopeTheme.cardStyle());

        card.getChildren().add(NetScopeTheme.cardTitle("Event Timeline & Simulation Logs"));
        styleDarkList(eventLogList);
        eventLogList.setPlaceholder(emptyListPlaceholder("No simulation events recorded yet"));
        eventLogList.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(SimulationEvent evt, boolean empty) {
                super.updateItem(evt, empty);
                if (empty || evt == null) {
                    setGraphic(null);
                    setStyle("-fx-background-color: transparent;");
                    return;
                }
                VBox box = new VBox(2);
                box.setPadding(new Insets(4, 6, 4, 6));
                Label top = new Label("[Tick " + evt.tick() + "] " + evt.type().name());
                top.setFont(Font.font(NetScopeTheme.FONT_MONO, FontWeight.BOLD, 10.5));
                String clr = switch (evt.type()) {
                    case PACKET_DELIVERED, LINK_RESTORED -> NetScopeTheme.SUCCESS;
                    case PACKET_DROPPED, LINK_FAILED -> NetScopeTheme.DANGER;
                    case PACKET_QUEUED -> NetScopeTheme.WARNING;
                    default -> "#38BDF8";
                };
                top.setTextFill(Color.web(clr));

                Label msg = new Label(evt.message());
                msg.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 11));
                msg.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
                msg.setWrapText(true);
                box.getChildren().addAll(top, msg);
                setGraphic(box);
                setStyle("-fx-background-color: #0D1729; -fx-background-radius: 6;");
            }
        });
        VBox.setVgrow(eventLogList, Priority.ALWAYS);
        card.getChildren().add(eventLogList);
        return card;
    }

    private HBox buildLegendAndStatsBar() {
        HBox bar = new HBox(16);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(10, 14, 10, 14));
        bar.setStyle(NetScopeTheme.cardStyle());
        BorderPane.setMargin(bar, new Insets(12, 0, 0, 0));

        bar.getChildren().addAll(
                legendDot("Queued", NetScopeTheme.WARNING),
                legendDot("In Transit", "#22D3EE"),
                legendDot("Delivered", NetScopeTheme.SUCCESS),
                legendDot("Dropped", NetScopeTheme.DANGER)
        );
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        statsSummary.setFont(Font.font(NetScopeTheme.FONT_MONO, 11.5));
        statsSummary.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));
        bar.getChildren().addAll(sp, statsSummary);
        return bar;
    }

    private HBox legendDot(String label, String colorHex) {
        HBox box = new HBox(6);
        box.setAlignment(Pos.CENTER_LEFT);
        Circle dot = new Circle(5, Color.web(colorHex));
        Label lbl = new Label(label);
        lbl.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 11.5));
        lbl.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        box.getChildren().addAll(dot, lbl);
        return box;
    }

    private VBox labeledField(String title, javafx.scene.Node control) {
        VBox v = new VBox(4);
        v.getChildren().addAll(NetScopeTheme.fieldLabel(title), control);
        return v;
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

    private <T> void styleDarkList(ListView<T> listView) {
        listView.setStyle("-fx-background-color: #09111F; -fx-control-inner-background: #09111F; -fx-border-color: #1F304D; -fx-border-radius: 8; -fx-background-radius: 8;");
    }

    private void refreshDevices(NetworkTopology topology) {
        canvas.setTopology(topology);
        linkControlList.getItems().setAll(topology.connections());

        String prevSrc = sourceCombo.getValue() != null ? sourceCombo.getValue().id() : null;
        String prevDst = destCombo.getValue() != null ? destCombo.getValue().id() : null;

        List<Device> devices = topology.devices();
        sourceCombo.getItems().setAll(devices);
        destCombo.getItems().setAll(devices);

        if (!devices.isEmpty()) {
            sourceCombo.setValue(devices.stream().filter(d -> d.id().equals(prevSrc)).findFirst().orElse(devices.get(0)));
            Device fallbackDst = devices.size() > 1 ? devices.get(devices.size() - 1) : devices.get(0);
            destCombo.setValue(devices.stream().filter(d -> d.id().equals(prevDst)).findFirst().orElse(fallbackDst));
        }
        previewRoute();
    }

    private void previewRoute() {
        Device src = sourceCombo.getValue();
        Device dst = destCombo.getValue();
        RoutingAlgorithm alg = algorithmCombo.getValue();
        if (src != null && dst != null && alg != null) {
            RouteResult route = context.routing().calculateRoute(context.network().getTopology(), src.id(), dst.id(), alg);
            canvas.setHighlightedRoute(route);
        } else {
            canvas.setHighlightedRoute(null);
        }
    }

    private boolean startSimulation() {
        try {
            Device src = sourceCombo.getValue();
            Device dst = destCombo.getValue();
            if (src == null || dst == null) {
                context.showToast("Add at least two devices before running simulation.", NetScopeContext.ToastType.WARNING);
                return false;
            }
            int size = Integer.parseInt(packetSizeField.getText().trim());
            int count = Integer.parseInt(packetCountField.getText().trim());
            double speed = Math.max(0.25, speedSlider.getValue());
            SimulationConfig config = new SimulationConfig(
                    src.id(),
                    dst.id(),
                    algorithmCombo.getValue(),
                    protocolCombo.getValue(),
                    size,
                    count,
                    32,
                    speed,
                    true
            );
            context.simulation().start(context.network().getTopology(), config);
            previewRoute();
            return true;
        } catch (NumberFormatException nfe) {
            context.showToast("Packet size and count must be valid integers.", NetScopeContext.ToastType.ERROR);
            return false;
        } catch (NetScopeException | IllegalArgumentException ex) {
            context.showToast(ex.getMessage(), NetScopeContext.ToastType.WARNING);
            return false;
        }
    }

    private void togglePauseResume() {
        SimulationState state = context.simulation().getSnapshot().state();
        if (state == SimulationState.RUNNING) {
            context.simulation().pause();
        } else if (state == SimulationState.PAUSED) {
            context.simulation().resume();
        }
    }

    private void stepSimulation() {
        try {
            if (context.simulation().getSnapshot().state() == SimulationState.IDLE) {
                if (startSimulation()) {
                    context.simulation().pause();
                    context.simulation().step();
                }
            } else {
                context.simulation().step();
            }
        } catch (NetScopeException ex) {
            context.showToast(ex.getMessage(), NetScopeContext.ToastType.WARNING);
        }
    }

    private Label emptyListPlaceholder(String text) {
        Label lbl = new Label(text);
        lbl.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 11.5));
        lbl.setTextFill(Color.web(NetScopeTheme.TEXT_MUTED));
        return lbl;
    }

    private String resolveDeviceName(String deviceId) {
        return context.network().findDevice(deviceId).map(Device::name).orElse(deviceId);
    }

    private void updateSnapshot(SimulationSnapshot snap) {
        canvas.renderPackets(snap.packets());
        packetListView.getItems().setAll(snap.packets());
        List<SimulationEvent> events = snap.recentEvents();
        String marker = events.isEmpty() ? "empty" : (events.size() + ":" + events.get(events.size() - 1).id());
        if (!marker.equals(lastRenderedEventMarker)) {
            lastRenderedEventMarker = marker;
            eventLogList.getItems().setAll(events.reversed());
        }

        stateBadge.setText(snap.state().getLabel().toUpperCase() + " • TICK " + snap.currentTick());
        String stateColor = switch (snap.state()) {
            case RUNNING -> NetScopeTheme.SUCCESS;
            case PAUSED -> NetScopeTheme.WARNING;
            case COMPLETED -> "#22D3EE";
            case IDLE -> NetScopeTheme.TEXT_SECONDARY;
        };
        stateBadge.setStyle(NetScopeTheme.badge(stateBadge.getText(), stateColor).getStyle());

        pauseResumeBtn.setText(snap.state() == SimulationState.PAUSED ? "Resume" : "Pause");
        pauseResumeBtn.setDisable(snap.state() == SimulationState.IDLE || snap.state() == SimulationState.COMPLETED);

        statsSummary.setText(String.format("Delivered: %d  •  Dropped: %d  •  Active/Queued: %d  •  Avg Latency: %.1f ms  •  Throughput: %.2f Mbps",
                snap.deliveredCount(), snap.droppedCount(), snap.queuedCount() + snap.inTransitCount(),
                snap.averageLatencyMs(), snap.throughputMbps()));
    }
}
