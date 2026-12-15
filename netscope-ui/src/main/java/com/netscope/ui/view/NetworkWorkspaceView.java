package com.netscope.ui.view;

import com.netscope.api.exception.NetScopeException;
import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.sample.SampleTopologies;
import com.netscope.api.model.UserPreferences;
import com.netscope.ui.NetScopeContext;
import com.netscope.ui.components.DeviceIconFactory;
import com.netscope.ui.components.TopologyCanvasPane;
import com.netscope.ui.theme.NetScopeTheme;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * Interactive topology editor with drag-and-drop palette, connection tool, zoom/pan controls,
 * undo/redo stack, and device/link property inspector.
 */
public class NetworkWorkspaceView extends BorderPane {

    private final NetScopeContext context;
    private final TopologyCanvasPane canvas;

    private final ToggleButton selectToolBtn = new ToggleButton("Select / Move");
    private final ToggleButton connectToolBtn = new ToggleButton("Connect Link");
    private final ToggleButton panToolBtn = new ToggleButton("Pan");
    private final Button undoBtn = new Button("Undo");
    private final Button redoBtn = new Button("Redo");
    private final Button deleteBtn = new Button("Delete");
    private final Label zoomLabel = new Label("100%");

    private final VBox inspectorContainer = new VBox(12);
    private final VBox paletteItemsBox = new VBox(10);
    private String selectedDeviceId;
    private String selectedConnectionId;
    private String lastTopologyId;
    private int quickAddCounter = 0;

    private final Consumer<NetworkTopology> topologyListener;
    private final Consumer<UserPreferences> prefListener;

    public NetworkWorkspaceView(NetScopeContext context) {
        this.context = context;
        this.canvas = new TopologyCanvasPane(context.preferences());

        setPadding(new Insets(14));
        setStyle("-fx-background-color: transparent;");

        setTop(buildToolbar());
        setCenter(buildMainSplit());

        wireCanvasCallbacks();
        refreshTopology(context.network().getTopology());
        Platform.runLater(canvas::fitToScreen);

        this.topologyListener = t -> Platform.runLater(() -> refreshTopology(t));
        this.prefListener = p -> Platform.runLater(() -> {
            refreshToolbarStyles();
            rebuildPaletteItems();
            refreshInspector();
        });
        context.network().addTopologyListener(topologyListener);
        context.preferences().addListener(prefListener);

        setOnKeyPressed(e -> {
            if (getScene() != null && getScene().getFocusOwner() instanceof TextInputControl) {
                return;
            }
            if (e.getCode() == KeyCode.DELETE) {
                deleteSelected();
            } else if (e.isControlDown() && e.getCode() == KeyCode.Z) {
                performUndo();
            } else if (e.isControlDown() && e.getCode() == KeyCode.Y) {
                performRedo();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                selectToolBtn.setSelected(true);
                canvas.setMode(TopologyCanvasPane.InteractionMode.SELECT);
            }
        });
    }

    public void dispose() {
        context.network().removeTopologyListener(topologyListener);
        context.preferences().removeListener(prefListener);
        canvas.dispose();
    }

    public TopologyCanvasPane getCanvas() {
        return canvas;
    }

    private HBox buildToolbar() {
        String accent = NetScopeTheme.accentHex(context.preferences().get().accentTheme());
        HBox bar = new HBox(8);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(10, 14, 10, 14));
        bar.setStyle(NetScopeTheme.cardStyle());
        BorderPane.setMargin(bar, new Insets(0, 0, 12, 0));

        ToggleGroup modeGroup = new ToggleGroup();
        selectToolBtn.setToggleGroup(modeGroup);
        connectToolBtn.setToggleGroup(modeGroup);
        panToolBtn.setToggleGroup(modeGroup);
        selectToolBtn.setSelected(true);

        styleToolToggle(selectToolBtn, accent);
        styleToolToggle(connectToolBtn, accent);
        styleToolToggle(panToolBtn, accent);

        selectToolBtn.selectedProperty().addListener((o, oldV, newV) -> refreshToolbarStyles());
        connectToolBtn.selectedProperty().addListener((o, oldV, newV) -> refreshToolbarStyles());
        panToolBtn.selectedProperty().addListener((o, oldV, newV) -> refreshToolbarStyles());

        selectToolBtn.setOnAction(e -> canvas.setMode(TopologyCanvasPane.InteractionMode.SELECT));
        connectToolBtn.setOnAction(e -> canvas.setMode(TopologyCanvasPane.InteractionMode.CONNECT));
        panToolBtn.setOnAction(e -> canvas.setMode(TopologyCanvasPane.InteractionMode.PAN));

        NetScopeTheme.styleSecondaryButton(undoBtn);
        NetScopeTheme.styleSecondaryButton(redoBtn);
        NetScopeTheme.styleDangerButton(deleteBtn);

        undoBtn.setOnAction(e -> performUndo());
        redoBtn.setOnAction(e -> performRedo());
        deleteBtn.setOnAction(e -> deleteSelected());

        Button zoomOutBtn = new Button("-");
        Button zoomInBtn = new Button("+");
        Button fitBtn = new Button("Fit");
        Button resetViewBtn = new Button("Reset View");
        Button clearBtn = new Button("Clear");
        for (Button b : new Button[]{zoomOutBtn, zoomInBtn, fitBtn, resetViewBtn}) {
            NetScopeTheme.styleSecondaryButton(b);
        }
        NetScopeTheme.styleDangerButton(clearBtn);

        zoomOutBtn.setOnAction(e -> canvas.zoomOut());
        zoomInBtn.setOnAction(e -> canvas.zoomIn());
        fitBtn.setOnAction(e -> canvas.fitToScreen());
        resetViewBtn.setOnAction(e -> canvas.resetView());
        clearBtn.setOnAction(e -> {
            context.simulation().reset();
            context.network().clearTopology();
            selectedDeviceId = null;
            selectedConnectionId = null;
            context.showToast("Workspace cleared (Undo available).", NetScopeContext.ToastType.INFO);
        });

        zoomLabel.setFont(Font.font(NetScopeTheme.FONT_MONO, FontWeight.BOLD, 12));
        zoomLabel.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        zoomLabel.setMinWidth(44);
        zoomLabel.setAlignment(Pos.CENTER);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        bar.getChildren().addAll(
                selectToolBtn, connectToolBtn, panToolBtn,
                new Separator(Orientation.VERTICAL),
                undoBtn, redoBtn, deleteBtn,
                spacer,
                zoomOutBtn, zoomLabel, zoomInBtn, fitBtn, resetViewBtn, clearBtn
        );
        return bar;
    }

    private SplitPane buildMainSplit() {
        VBox palettePane = buildDevicePalette();
        VBox inspectorPane = buildInspectorWrapper();

        SplitPane split = new SplitPane(palettePane, canvas, inspectorPane);
        split.setStyle("-fx-background-color: transparent; -fx-padding: 0;");
        split.setDividerPositions(0.19, 0.75);
        SplitPane.setResizableWithParent(palettePane, false);
        SplitPane.setResizableWithParent(inspectorPane, false);
        return split;
    }

    private VBox buildDevicePalette() {
        VBox pane = new VBox(10);
        pane.setMinWidth(190);
        pane.setPrefWidth(215);
        pane.setPadding(new Insets(14));
        pane.setStyle(NetScopeTheme.cardStyle());

        pane.getChildren().addAll(
                NetScopeTheme.cardTitle("Device Palette"),
                NetScopeTheme.sectionSubtitle("Drag onto canvas or click + Add."),
                paletteItemsBox
        );
        rebuildPaletteItems();

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        VBox tips = new VBox(4);
        tips.setPadding(new Insets(10));
        tips.setStyle("-fx-background-color: #0B1426; -fx-background-radius: 8; -fx-border-color: #1F304D; -fx-border-radius: 8;");
        Label tipTitle = NetScopeTheme.fieldLabel("SHORTCUTS");
        Label tipText = new Label("• Drag device to move\n• Connect Link: click A then B\n• Scroll wheel: zoom\n• Ctrl+Z / Ctrl+Y: undo / redo");
        tipText.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 11));
        tipText.setTextFill(Color.web(NetScopeTheme.TEXT_MUTED));
        tipText.setWrapText(true);
        tips.getChildren().addAll(tipTitle, tipText);

        pane.getChildren().addAll(spacer, tips);
        return pane;
    }

    private HBox createPaletteItem(DeviceType type) {
        String accent = NetScopeTheme.accentHex(context.preferences().get().accentTheme());
        HBox item = new HBox(10);
        item.setAlignment(Pos.CENTER_LEFT);
        item.setPadding(new Insets(10));
        String base = "-fx-background-color: #0D1729; -fx-background-radius: 10; -fx-border-color: #223454; -fx-border-radius: 10; -fx-cursor: grab;";
        String hover = "-fx-background-color: #152542; -fx-background-radius: 10; -fx-border-color: " + accent + "; -fx-border-radius: 10; -fx-cursor: grab;";
        item.setStyle(base);
        item.setOnMouseEntered(e -> item.setStyle(hover));
        item.setOnMouseExited(e -> item.setStyle(base));

        Node icon = DeviceIconFactory.createDeviceIcon(type, 30, accent);
        VBox text = new VBox(2);
        Label name = new Label(type.getDisplayName());
        name.setFont(Font.font(NetScopeTheme.FONT_FAMILY, FontWeight.SEMI_BOLD, 12.5));
        name.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));
        Label meta = new Label(type.getShortPrefix() + " • " + type.getDefaultBandwidthMbps() + " Mbps");
        meta.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 10.5));
        meta.setTextFill(Color.web(NetScopeTheme.TEXT_MUTED));
        text.getChildren().addAll(name, meta);
        HBox.setHgrow(text, Priority.ALWAYS);

        Button quickAdd = new Button("+");
        NetScopeTheme.styleSecondaryButton(quickAdd);
        quickAdd.setPadding(new Insets(3, 8, 3, 8));
        quickAdd.setOnAction(e -> {
            quickAddCounter++;
            double[] center = canvas.viewportCenterWorld();
            double offsetX = ((quickAddCounter % 5) - 2) * 32.0;
            double offsetY = (((quickAddCounter / 5) % 3) - 1) * 32.0;
            addDeviceSafe(type, center[0] + offsetX, center[1] + offsetY);
        });

        item.setOnDragDetected(e -> {
            Dragboard db = item.startDragAndDrop(TransferMode.COPY);
            ClipboardContent content = new ClipboardContent();
            content.putString("NETSCOPE_DEVICE:" + type.name());
            db.setContent(content);
            e.consume();
        });

        item.getChildren().addAll(icon, text, quickAdd);
        return item;
    }

    private VBox buildInspectorWrapper() {
        VBox wrapper = new VBox(10);
        wrapper.setMinWidth(240);
        wrapper.setPrefWidth(285);
        wrapper.setPadding(new Insets(14));
        wrapper.setStyle(NetScopeTheme.cardStyle());

        ScrollPane scroll = new ScrollPane(inspectorContainer);
        NetScopeTheme.styleDarkScrollPane(scroll);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        wrapper.getChildren().addAll(NetScopeTheme.cardTitle("Configuration Inspector"), scroll);
        return wrapper;
    }

    private void wireCanvasCallbacks() {
        canvas.setOnDeviceSelected(id -> {
            selectedDeviceId = id;
            selectedConnectionId = null;
            refreshInspector();
            updateActionButtons();
        });
        canvas.setOnConnectionSelected(id -> {
            selectedConnectionId = id;
            selectedDeviceId = null;
            refreshInspector();
            updateActionButtons();
        });
        canvas.setOnDeviceMoved((id, coords) -> {
            try {
                context.network().moveDevice(id, coords[0], coords[1]);
                context.setStatus("Moved device " + id + " to (" + Math.round(coords[0]) + ", " + Math.round(coords[1]) + ")");
            } catch (NetScopeException ex) {
                context.showToast(ex.getMessage(), NetScopeContext.ToastType.ERROR);
            }
        });
        canvas.setOnConnectionRequested((srcId, dstId) -> {
            try {
                Connection conn = context.network().addConnection(srcId, dstId);
                selectedConnectionId = conn.id();
                selectedDeviceId = null;
                canvas.setSelectedConnectionId(conn.id());
                context.showToast("Connected " + srcId + " ↔ " + dstId, NetScopeContext.ToastType.SUCCESS);
            } catch (NetScopeException ex) {
                context.showToast(ex.getMessage(), NetScopeContext.ToastType.WARNING);
            }
        });
        canvas.setOnDeviceDropped(this::addDeviceSafe);
        canvas.setOnZoomChanged(z -> zoomLabel.setText(Math.round(z * 100) + "%"));
        canvas.setOnStatusMessage(context::setStatus);
        canvas.setOnEmptyActions(
                () -> {
                    context.network().loadTopology(SampleTopologies.officeNetwork());
                    Platform.runLater(canvas::fitToScreen);
                    context.showToast("Loaded Enterprise Office Network.", NetScopeContext.ToastType.SUCCESS);
                },
                () -> addDeviceSafe(DeviceType.ROUTER, 360, 240)
        );
    }

    private void addDeviceSafe(DeviceType type, double x, double y) {
        try {
            Device created = context.network().addDevice(type, null, x, y);
            selectedDeviceId = created.id();
            selectedConnectionId = null;
            canvas.setSelectedDeviceId(created.id());
            context.showToast("Added " + created.name() + " (" + created.ipAddress() + ")", NetScopeContext.ToastType.SUCCESS);
        } catch (NetScopeException ex) {
            context.showToast(ex.getMessage(), NetScopeContext.ToastType.ERROR);
        }
    }

    private void refreshTopology(NetworkTopology topology) {
        boolean topologyChanged = lastTopologyId != null && !lastTopologyId.equals(topology.id());
        lastTopologyId = topology.id();
        if (selectedDeviceId != null && topology.devices().stream().noneMatch(d -> d.id().equals(selectedDeviceId))) {
            selectedDeviceId = null;
        }
        if (selectedConnectionId != null && topology.connections().stream().noneMatch(c -> c.id().equals(selectedConnectionId))) {
            selectedConnectionId = null;
        }
        canvas.setTopology(topology);
        if (topologyChanged && context.preferences().get().autoFitOnTemplateLoad()) {
            Platform.runLater(canvas::fitToScreen);
        }
        updateActionButtons();
        refreshInspector();
    }

    private void rebuildPaletteItems() {
        paletteItemsBox.getChildren().clear();
        for (DeviceType type : DeviceType.values()) {
            paletteItemsBox.getChildren().add(createPaletteItem(type));
        }
    }

    private void refreshToolbarStyles() {
        String accent = NetScopeTheme.accentHex(context.preferences().get().accentTheme());
        styleToolToggle(selectToolBtn, accent);
        styleToolToggle(connectToolBtn, accent);
        styleToolToggle(panToolBtn, accent);
    }

    private void updateActionButtons() {
        undoBtn.setDisable(!context.network().canUndo());
        redoBtn.setDisable(!context.network().canRedo());
        deleteBtn.setDisable(selectedDeviceId == null && selectedConnectionId == null);
    }

    private void performUndo() {
        if (context.network().undo()) {
            context.showToast("Undid last topology change.", NetScopeContext.ToastType.INFO);
        }
    }

    private void performRedo() {
        if (context.network().redo()) {
            context.showToast("Redid topology change.", NetScopeContext.ToastType.INFO);
        }
    }

    private void deleteSelected() {
        try {
            if (selectedDeviceId != null) {
                String removed = selectedDeviceId;
                selectedDeviceId = null;
                context.network().removeDevice(removed);
                context.showToast("Removed device " + removed + ".", NetScopeContext.ToastType.INFO);
            } else if (selectedConnectionId != null) {
                String removed = selectedConnectionId;
                selectedConnectionId = null;
                context.network().removeConnection(removed);
                context.showToast("Removed link " + removed + ".", NetScopeContext.ToastType.INFO);
            }
        } catch (NetScopeException ex) {
            context.showToast(ex.getMessage(), NetScopeContext.ToastType.ERROR);
        }
    }

    private void refreshInspector() {
        inspectorContainer.getChildren().clear();
        String accent = NetScopeTheme.accentHex(context.preferences().get().accentTheme());

        if (selectedDeviceId != null) {
            Optional<Device> deviceOpt = context.network().findDevice(selectedDeviceId);
            if (deviceOpt.isPresent()) {
                buildDeviceInspector(deviceOpt.get(), accent);
                return;
            }
        }
        if (selectedConnectionId != null) {
            Optional<Connection> connOpt = context.network().findConnection(selectedConnectionId);
            if (connOpt.isPresent()) {
                buildConnectionInspector(connOpt.get(), accent);
                return;
            }
        }

        // Default topology summary inspector
        NetworkTopology topo = context.network().getTopology();
        Label emptyTitle = new Label("No Element Selected");
        emptyTitle.setFont(Font.font(NetScopeTheme.FONT_FAMILY, FontWeight.SEMI_BOLD, 13.5));
        emptyTitle.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));
        Label emptyDesc = new Label("Click any device or connection on the canvas to inspect and modify its properties.\n\nActive Topology: "
                + topo.name() + "\nDevices: " + topo.devices().size() + "\nConnections: " + topo.connections().size());
        emptyDesc.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 12));
        emptyDesc.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        emptyDesc.setWrapText(true);
        inspectorContainer.getChildren().addAll(emptyTitle, emptyDesc);
    }

    private void buildDeviceInspector(Device device, String accent) {
        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getChildren().addAll(
                DeviceIconFactory.createDeviceIcon(device.type(), 28, accent),
                NetScopeTheme.badge(device.type().getDisplayName(), accent)
        );

        TextField nameField = new TextField(device.name());
        TextField ipField = new TextField(device.ipAddress());
        TextField subnetField = new TextField(device.subnetMask());
        TextField queueField = new TextField(String.valueOf(device.queueCapacity()));
        TextField delayField = new TextField(String.valueOf(device.processingDelayMs()));
        ComboBox<DeviceStatus> statusCombo = new ComboBox<>();
        statusCombo.getItems().setAll(DeviceStatus.values());
        statusCombo.setValue(device.status());
        statusCombo.setMaxWidth(Double.MAX_VALUE);

        TextArea notesArea = new TextArea(device.notes());
        notesArea.setPrefRowCount(3);

        for (TextField f : new TextField[]{nameField, ipField, subnetField, queueField, delayField}) {
            NetScopeTheme.styleTextInput(f);
        }
        NetScopeTheme.styleComboBox(statusCombo);
        NetScopeTheme.styleTextArea(notesArea);

        Button applyBtn = new Button("Apply Device Changes");
        NetScopeTheme.stylePrimaryButton(applyBtn, accent);
        applyBtn.setMaxWidth(Double.MAX_VALUE);
        applyBtn.setOnAction(e -> {
            try {
                int queue = Integer.parseInt(queueField.getText().trim());
                double delay = Double.parseDouble(delayField.getText().trim());
                Device updated = device.withDetails(
                        nameField.getText().trim(),
                        statusCombo.getValue(),
                        ipField.getText().trim(),
                        subnetField.getText().trim(),
                        queue,
                        delay,
                        notesArea.getText()
                );
                context.network().updateDevice(updated);
                context.showToast("Updated " + updated.name(), NetScopeContext.ToastType.SUCCESS);
            } catch (NumberFormatException nfe) {
                context.showToast("Queue capacity and processing delay must be valid numbers.", NetScopeContext.ToastType.ERROR);
            } catch (Exception ex) {
                context.showToast(ex.getMessage(), NetScopeContext.ToastType.ERROR);
            }
        });

        Button removeBtn = new Button("Remove Device");
        NetScopeTheme.styleDangerButton(removeBtn);
        removeBtn.setMaxWidth(Double.MAX_VALUE);
        removeBtn.setOnAction(e -> deleteSelected());

        Label macInfo = new Label("MAC: " + device.macAddress() + "  •  (" + Math.round(device.x()) + ", " + Math.round(device.y()) + ")");
        macInfo.setFont(Font.font(NetScopeTheme.FONT_MONO, 10.5));
        macInfo.setTextFill(Color.web(NetScopeTheme.TEXT_MUTED));

        inspectorContainer.getChildren().addAll(
                header, macInfo,
                NetScopeTheme.fieldLabel("Device Name"), nameField,
                NetScopeTheme.fieldLabel("Operational Status"), statusCombo,
                NetScopeTheme.fieldLabel("IPv4 Address"), ipField,
                NetScopeTheme.fieldLabel("Subnet Mask"), subnetField,
                NetScopeTheme.fieldLabel("Queue Capacity (pkts)"), queueField,
                NetScopeTheme.fieldLabel("Processing Delay (ms)"), delayField,
                NetScopeTheme.fieldLabel("Notes"), notesArea,
                applyBtn, removeBtn
        );
    }

    private void buildConnectionInspector(Connection conn, String accent) {
        Label title = NetScopeTheme.badge("Connection: " + conn.id(), NetScopeTheme.INFO);
        String srcName = context.network().findDevice(conn.sourceDeviceId()).map(Device::name).orElse(conn.sourceDeviceId());
        String dstName = context.network().findDevice(conn.targetDeviceId()).map(Device::name).orElse(conn.targetDeviceId());

        TextField labelField = new TextField(conn.label());
        TextField bwField = new TextField(String.valueOf(conn.bandwidthMbps()));
        TextField latField = new TextField(String.valueOf(conn.latencyMs()));
        TextField costField = new TextField(String.valueOf(conn.cost()));
        TextField lossField = new TextField(String.valueOf(conn.packetLossRate()));

        ComboBox<ConnectionStatus> statusCombo = new ComboBox<>();
        statusCombo.getItems().setAll(ConnectionStatus.values());
        statusCombo.setValue(conn.status());
        statusCombo.setMaxWidth(Double.MAX_VALUE);

        for (TextField f : new TextField[]{labelField, bwField, latField, costField, lossField}) {
            NetScopeTheme.styleTextInput(f);
        }
        NetScopeTheme.styleComboBox(statusCombo);

        Button applyBtn = new Button("Apply Link Properties");
        NetScopeTheme.stylePrimaryButton(applyBtn, accent);
        applyBtn.setMaxWidth(Double.MAX_VALUE);
        applyBtn.setOnAction(e -> {
            try {
                int bw = Integer.parseInt(bwField.getText().trim());
                double lat = Double.parseDouble(latField.getText().trim());
                double cost = Double.parseDouble(costField.getText().trim());
                double loss = Double.parseDouble(lossField.getText().trim());
                Connection updated = new Connection(
                        conn.id(),
                        conn.sourceDeviceId(),
                        conn.targetDeviceId(),
                        labelField.getText().trim(),
                        bw,
                        lat,
                        loss,
                        cost,
                        statusCombo.getValue()
                );
                context.network().updateConnection(updated);
                context.showToast("Updated link " + conn.id(), NetScopeContext.ToastType.SUCCESS);
            } catch (Exception ex) {
                context.showToast("Invalid link values: " + ex.getMessage(), NetScopeContext.ToastType.ERROR);
            }
        });

        Button removeBtn = new Button("Delete Connection");
        NetScopeTheme.styleDangerButton(removeBtn);
        removeBtn.setMaxWidth(Double.MAX_VALUE);
        removeBtn.setOnAction(e -> deleteSelected());

        inspectorContainer.getChildren().addAll(
                title,
                NetScopeTheme.fieldLabel(srcName + " ↔ " + dstName),
                NetScopeTheme.fieldLabel("Link Label"), labelField,
                NetScopeTheme.fieldLabel("Link Status"), statusCombo,
                NetScopeTheme.fieldLabel("Bandwidth (Mbps)"), bwField,
                NetScopeTheme.fieldLabel("Latency (ms)"), latField,
                NetScopeTheme.fieldLabel("Routing Weight / Cost"), costField,
                NetScopeTheme.fieldLabel("Packet Loss Rate (0.0 – 1.0)"), lossField,
                applyBtn, removeBtn
        );
    }

    private void styleToolToggle(ToggleButton btn, String accent) {
        if (btn.isSelected()) {
            btn.setStyle("-fx-background-color: " + accent + "28; -fx-text-fill: " + accent
                    + "; -fx-border-color: " + accent + "; -fx-border-radius: 8; -fx-background-radius: 8;"
                    + "-fx-font-family: '" + NetScopeTheme.FONT_FAMILY + "'; -fx-font-weight: bold; -fx-font-size: 12px; -fx-padding: 7 12 7 12; -fx-cursor: hand;");
        } else {
            btn.setStyle("-fx-background-color: #162541; -fx-text-fill: " + NetScopeTheme.TEXT_SECONDARY
                    + "; -fx-border-color: #2A4066; -fx-border-radius: 8; -fx-background-radius: 8;"
                    + "-fx-font-family: '" + NetScopeTheme.FONT_FAMILY + "'; -fx-font-weight: 600; -fx-font-size: 12px; -fx-padding: 7 12 7 12; -fx-cursor: hand;");
        }
    }
}
