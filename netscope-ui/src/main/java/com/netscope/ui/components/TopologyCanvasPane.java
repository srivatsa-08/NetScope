package com.netscope.ui.components;

import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.Packet;
import com.netscope.api.model.PacketStatus;
import com.netscope.api.model.RouteResult;
import com.netscope.api.model.UserPreferences;
import com.netscope.ui.theme.NetScopeTheme;
import com.netscope.ui.theme.PreferencesStore;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.Dragboard;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Interactive, zoomable, pannable network topology canvas with drag-and-drop placement,
 * live link rubber-banding, route highlighting, and animated packet rendering.
 */
public class TopologyCanvasPane extends StackPane {

    public enum InteractionMode {
        SELECT,
        CONNECT,
        PAN,
        READ_ONLY
    }

    private static final double NODE_WIDTH = 96;
    private static final double NODE_HEIGHT = 76;

    private final PreferencesStore preferencesStore;
    private final Canvas gridCanvas = new Canvas();
    private final Pane viewportPane = new Pane();
    private final Group worldGroup = new Group();
    private final Group linksLayer = new Group();
    private final Group packetsLayer = new Group();
    private final Group nodesLayer = new Group();
    private final Group overlayLayer = new Group();

    private final VBox emptyStateOverlay = new VBox(12);
    private final Label emptyDescLabel = new Label();
    private final HBox emptyActionsRow = new HBox(10);
    private final Label modeBanner = new Label();

    private NetworkTopology topology = NetworkTopology.empty("empty", "Empty");
    private InteractionMode mode = InteractionMode.SELECT;
    private String selectedDeviceId;
    private String selectedConnectionId;
    private String pendingConnectSourceId;
    private RouteResult highlightedRoute;
    private List<Packet> currentPackets = List.of();

    private double zoom = 1.0;
    private double panX = 40.0;
    private double panY = 30.0;

    private double dragStartSceneX;
    private double dragStartSceneY;
    private double dragStartPanX;
    private double dragStartPanY;
    private boolean panningCanvas = false;

    private Line rubberBandLine;
    private final Map<String, StackPane> nodeViews = new HashMap<>();
    private final Map<String, Device> livePositions = new HashMap<>();
    private final Map<String, LinkVisual> linkVisuals = new HashMap<>();

    private Consumer<String> onDeviceSelected;
    private Consumer<String> onConnectionSelected;
    private BiConsumer<String, double[]> onDeviceMoved;
    private BiConsumer<String, String> onConnectionRequested;
    private TriConsumer<DeviceType, Double, Double> onDeviceDropped;
    private Consumer<Double> onZoomChanged;
    private Runnable onEmptyLoadSampleRequested;
    private Runnable onEmptyAddNodeRequested;
    private Consumer<String> onStatusMessage;
    private final Consumer<UserPreferences> prefListener;

    @FunctionalInterface
    public interface TriConsumer<A, B, C> {
        void accept(A a, B b, C c);
    }

    public TopologyCanvasPane(PreferencesStore preferencesStore) {
        this.preferencesStore = preferencesStore;

        setStyle("-fx-background-color: #08101E; -fx-background-radius: 12; -fx-border-color: #1F304D; -fx-border-radius: 12; -fx-border-width: 1;");
        setMinSize(360, 260);

        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        clip.setArcWidth(24);
        clip.setArcHeight(24);
        setClip(clip);

        gridCanvas.widthProperty().bind(widthProperty());
        gridCanvas.heightProperty().bind(heightProperty());
        gridCanvas.setMouseTransparent(true);

        worldGroup.getChildren().addAll(linksLayer, overlayLayer, nodesLayer, packetsLayer);
        viewportPane.getChildren().add(worldGroup);

        setupEmptyStateOverlay();
        setupModeBanner();
        getChildren().addAll(gridCanvas, viewportPane, emptyStateOverlay, modeBanner);
        StackPane.setAlignment(modeBanner, Pos.TOP_LEFT);
        StackPane.setMargin(modeBanner, new Insets(12, 0, 0, 12));

        applyTransform();
        installCanvasInteractions();
        installDragAndDrop();

        widthProperty().addListener((obs, o, n) -> drawGrid());
        heightProperty().addListener((obs, o, n) -> drawGrid());
        this.prefListener = prefs -> Platform.runLater(() -> {
            drawGrid();
            rebuildScene();
        });
        preferencesStore.addListener(this.prefListener);
    }

    public void dispose() {
        preferencesStore.removeListener(prefListener);
    }

    public double[] viewportCenterWorld() {
        double cx = (getWidth() > 20 ? getWidth() / 2.0 : 480.0);
        double cy = (getHeight() > 20 ? getHeight() / 2.0 : 300.0);
        return new double[]{snapCoord((cx - panX) / zoom), snapCoord((cy - panY) / zoom)};
    }

    public void setTopology(NetworkTopology topology) {
        this.topology = topology != null ? topology : NetworkTopology.empty("empty", "Empty");
        this.livePositions.clear();
        for (Device d : this.topology.devices()) {
            this.livePositions.put(d.id(), d);
        }
        if (selectedDeviceId != null && this.topology.devices().stream().noneMatch(d -> d.id().equals(selectedDeviceId))) {
            selectedDeviceId = null;
        }
        if (selectedConnectionId != null && this.topology.connections().stream().noneMatch(c -> c.id().equals(selectedConnectionId))) {
            selectedConnectionId = null;
        }
        rebuildScene();
    }

    public void setMode(InteractionMode mode) {
        this.mode = mode;
        cancelPendingConnection();
        updateModeBanner();
        boolean editableEmpty = mode != InteractionMode.READ_ONLY && onEmptyLoadSampleRequested != null;
        emptyActionsRow.setVisible(editableEmpty);
        emptyActionsRow.setManaged(editableEmpty);
        emptyDescLabel.setText(mode == InteractionMode.READ_ONLY
                ? "The active topology has no devices. Open Network Workspace or Topology Library to build or load a network."
                : "Drag a Computer, Router, Switch, or Server from the palette onto the grid, or load the reference Office Network.");
        setCursor(mode == InteractionMode.PAN ? Cursor.OPEN_HAND : (mode == InteractionMode.CONNECT ? Cursor.CROSSHAIR : Cursor.DEFAULT));
    }

    public InteractionMode getMode() {
        return mode;
    }

    public void setSelectedDeviceId(String deviceId) {
        this.selectedDeviceId = deviceId;
        this.selectedConnectionId = null;
        rebuildScene();
    }

    public void setSelectedConnectionId(String connectionId) {
        this.selectedConnectionId = connectionId;
        this.selectedDeviceId = null;
        rebuildScene();
    }

    public void setHighlightedRoute(RouteResult route) {
        this.highlightedRoute = route;
        rebuildScene();
    }

    public void renderPackets(List<Packet> packets) {
        this.currentPackets = packets == null ? List.of() : packets;
        redrawPackets();
    }

    public double getZoom() {
        return zoom;
    }

    public void zoomIn() {
        zoomBy(1.18, getWidth() / 2.0, getHeight() / 2.0);
    }

    public void zoomOut() {
        zoomBy(1.0 / 1.18, getWidth() / 2.0, getHeight() / 2.0);
    }

    public void resetView() {
        zoom = 1.0;
        panX = 40.0;
        panY = 30.0;
        applyTransform();
        drawGrid();
        notifyZoom();
    }

    public void fitToScreen() {
        List<Device> devices = topology.devices();
        if (devices.isEmpty() || getWidth() <= 40 || getHeight() <= 40) {
            resetView();
            return;
        }
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (Device d : devices) {
            minX = Math.min(minX, d.x() - 70);
            minY = Math.min(minY, d.y() - 60);
            maxX = Math.max(maxX, d.x() + 70);
            maxY = Math.max(maxY, d.y() + 70);
        }
        double contentW = Math.max(200, maxX - minX);
        double contentH = Math.max(160, maxY - minY);
        double scaleX = (getWidth() - 80) / contentW;
        double scaleY = (getHeight() - 80) / contentH;
        zoom = Math.max(0.45, Math.min(1.45, Math.min(scaleX, scaleY)));
        double centerX = (minX + maxX) / 2.0;
        double centerY = (minY + maxY) / 2.0;
        panX = getWidth() / 2.0 - centerX * zoom;
        panY = getHeight() / 2.0 - centerY * zoom;
        applyTransform();
        drawGrid();
        notifyZoom();
    }

    public void setOnDeviceSelected(Consumer<String> listener) {
        this.onDeviceSelected = listener;
    }

    public void setOnConnectionSelected(Consumer<String> listener) {
        this.onConnectionSelected = listener;
    }

    public void setOnDeviceMoved(BiConsumer<String, double[]> listener) {
        this.onDeviceMoved = listener;
    }

    public void setOnConnectionRequested(BiConsumer<String, String> listener) {
        this.onConnectionRequested = listener;
    }

    public void setOnDeviceDropped(TriConsumer<DeviceType, Double, Double> listener) {
        this.onDeviceDropped = listener;
    }

    public void setOnZoomChanged(Consumer<Double> listener) {
        this.onZoomChanged = listener;
    }

    public void setOnEmptyActions(Runnable loadSampleAction, Runnable addNodeAction) {
        this.onEmptyLoadSampleRequested = loadSampleAction;
        this.onEmptyAddNodeRequested = addNodeAction;
        boolean editableEmpty = mode != InteractionMode.READ_ONLY && loadSampleAction != null;
        emptyActionsRow.setVisible(editableEmpty);
        emptyActionsRow.setManaged(editableEmpty);
    }

    public void setOnStatusMessage(Consumer<String> listener) {
        this.onStatusMessage = listener;
    }

    private void setupEmptyStateOverlay() {
        emptyStateOverlay.setAlignment(Pos.CENTER);
        emptyStateOverlay.setMaxWidth(420);
        emptyStateOverlay.setMaxHeight(240);
        emptyStateOverlay.setPadding(new Insets(26));
        emptyStateOverlay.setStyle(NetScopeTheme.cardStyle());
        emptyStateOverlay.setEffect(NetScopeTheme.cardShadow());

        Node icon = DeviceIconFactory.createBrandLogo(44, NetScopeTheme.accentHex(preferencesStore.get().accentTheme()));
        Label title = new Label("Workspace Topology Is Empty");
        title.setFont(Font.font(NetScopeTheme.FONT_FAMILY, FontWeight.BOLD, 16));
        title.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));

        emptyDescLabel.setText("Drag a Computer, Router, Switch, or Server from the palette onto the grid, or load the reference Office Network.");
        emptyDescLabel.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 12.5));
        emptyDescLabel.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        emptyDescLabel.setWrapText(true);
        emptyDescLabel.setAlignment(Pos.CENTER);

        Button addBtn = new Button("Add Starter Router");
        NetScopeTheme.styleSecondaryButton(addBtn);
        addBtn.setOnAction(e -> {
            if (onEmptyAddNodeRequested != null) {
                onEmptyAddNodeRequested.run();
            }
        });

        Button loadBtn = new Button("Load Office Network");
        NetScopeTheme.stylePrimaryButton(loadBtn, NetScopeTheme.accentHex(preferencesStore.get().accentTheme()));
        loadBtn.setOnAction(e -> {
            if (onEmptyLoadSampleRequested != null) {
                onEmptyLoadSampleRequested.run();
            }
        });

        emptyActionsRow.getChildren().setAll(addBtn, loadBtn);
        emptyActionsRow.setAlignment(Pos.CENTER);
        emptyActionsRow.setVisible(false);
        emptyActionsRow.setManaged(false);
        emptyStateOverlay.getChildren().addAll(icon, title, emptyDescLabel, emptyActionsRow);
    }

    private void setupModeBanner() {
        modeBanner.setMouseTransparent(true);
        modeBanner.setVisible(false);
    }

    private void updateModeBanner() {
        String accent = NetScopeTheme.accentHex(preferencesStore.get().accentTheme());
        if (mode == InteractionMode.CONNECT) {
            String msg = pendingConnectSourceId == null
                    ? "CONNECT MODE: Click source device, then target device (click empty space to cancel)"
                    : "CONNECT MODE: Now click target device to complete link";
            modeBanner.setText(msg);
            modeBanner.setStyle("-fx-background-color: #0D213B; -fx-text-fill: " + accent + "; -fx-border-color: " + accent
                    + "; -fx-border-radius: 8; -fx-background-radius: 8; -fx-padding: 6 12 6 12; -fx-font-size: 11.5px; -fx-font-weight: bold;");
            modeBanner.setVisible(true);
        } else if (mode == InteractionMode.PAN) {
            modeBanner.setText("PAN MODE: Drag anywhere to move viewport • Scroll to zoom");
            modeBanner.setStyle("-fx-background-color: #0D213B; -fx-text-fill: #CBD5E1; -fx-border-color: #314B75; "
                    + "-fx-border-radius: 8; -fx-background-radius: 8; -fx-padding: 6 12 6 12; -fx-font-size: 11.5px; -fx-font-weight: bold;");
            modeBanner.setVisible(true);
        } else {
            modeBanner.setVisible(false);
        }
    }

    private void installCanvasInteractions() {
        viewportPane.setOnScroll(e -> {
            double factor = e.getDeltaY() > 0 ? 1.12 : 1.0 / 1.12;
            zoomBy(factor, e.getX(), e.getY());
            e.consume();
        });

        viewportPane.setOnMousePressed(e -> {
            boolean backgroundClick = (e.getTarget() == viewportPane || e.getTarget() == gridCanvas);
            boolean panGesture = mode == InteractionMode.PAN
                    || e.getButton() == MouseButton.MIDDLE
                    || e.getButton() == MouseButton.SECONDARY
                    || (backgroundClick && e.getButton() == MouseButton.PRIMARY);

            if (backgroundClick && mode == InteractionMode.CONNECT && pendingConnectSourceId != null) {
                cancelPendingConnection();
                return;
            }
            if (backgroundClick && mode != InteractionMode.READ_ONLY && e.getButton() == MouseButton.PRIMARY && mode != InteractionMode.PAN) {
                selectedDeviceId = null;
                selectedConnectionId = null;
                if (onDeviceSelected != null) {
                    onDeviceSelected.accept(null);
                }
                if (onConnectionSelected != null) {
                    onConnectionSelected.accept(null);
                }
                rebuildScene();
            }
            if (panGesture) {
                panningCanvas = true;
                dragStartSceneX = e.getSceneX();
                dragStartSceneY = e.getSceneY();
                dragStartPanX = panX;
                dragStartPanY = panY;
                setCursor(Cursor.CLOSED_HAND);
            }
        });

        viewportPane.setOnMouseDragged(e -> {
            if (panningCanvas) {
                panX = dragStartPanX + (e.getSceneX() - dragStartSceneX);
                panY = dragStartPanY + (e.getSceneY() - dragStartSceneY);
                applyTransform();
                drawGrid();
            }
        });

        viewportPane.setOnMouseReleased(e -> {
            if (panningCanvas) {
                panningCanvas = false;
                setCursor(mode == InteractionMode.PAN ? Cursor.OPEN_HAND : (mode == InteractionMode.CONNECT ? Cursor.CROSSHAIR : Cursor.DEFAULT));
            }
        });

        viewportPane.setOnMouseMoved(e -> {
            if (mode == InteractionMode.CONNECT && pendingConnectSourceId != null && rubberBandLine != null) {
                Point2D worldPt = worldGroup.sceneToLocal(e.getSceneX(), e.getSceneY());
                rubberBandLine.setEndX(worldPt.getX());
                rubberBandLine.setEndY(worldPt.getY());
            }
        });
    }

    private void installDragAndDrop() {
        setOnDragOver(e -> {
            if (mode != InteractionMode.READ_ONLY && e.getDragboard().hasString()
                    && e.getDragboard().getString().startsWith("NETSCOPE_DEVICE:")) {
                e.acceptTransferModes(TransferMode.COPY);
            }
            e.consume();
        });

        setOnDragDropped(e -> {
            Dragboard db = e.getDragboard();
            boolean success = false;
            if (mode != InteractionMode.READ_ONLY && db.hasString() && db.getString().startsWith("NETSCOPE_DEVICE:")) {
                String typeName = db.getString().substring("NETSCOPE_DEVICE:".length());
                try {
                    DeviceType type = DeviceType.valueOf(typeName);
                    Point2D worldPt = worldGroup.sceneToLocal(e.getSceneX(), e.getSceneY());
                    double wx = snapCoord(worldPt.getX());
                    double wy = snapCoord(worldPt.getY());
                    if (onDeviceDropped != null) {
                        onDeviceDropped.accept(type, wx, wy);
                    }
                    success = true;
                } catch (IllegalArgumentException ignored) {
                    success = false;
                }
            }
            e.setDropCompleted(success);
            e.consume();
        });
    }

    private void rebuildScene() {
        linksLayer.getChildren().clear();
        nodesLayer.getChildren().clear();
        overlayLayer.getChildren().clear();
        nodeViews.clear();
        linkVisuals.clear();

        emptyStateOverlay.setVisible(topology.devices().isEmpty());

        Set<String> routeDeviceIds = new HashSet<>();
        Set<String> routeConnIds = new HashSet<>();
        boolean hasRouteHighlight = highlightedRoute != null && highlightedRoute.reachable();
        if (hasRouteHighlight) {
            routeDeviceIds.addAll(highlightedRoute.devicePath());
            routeConnIds.addAll(highlightedRoute.connectionPath());
        }

        String accent = NetScopeTheme.accentHex(preferencesStore.get().accentTheme());
        boolean showLinkLabels = preferencesStore.get().showLinkLabels();

        for (Connection conn : topology.connections()) {
            Device src = livePositions.get(conn.sourceDeviceId());
            Device dst = livePositions.get(conn.targetDeviceId());
            if (src == null || dst == null) {
                continue;
            }
            boolean isRouteEdge = routeConnIds.contains(conn.id());
            boolean isSelected = conn.id().equals(selectedConnectionId);

            Line hitLine = new Line(src.x(), src.y(), dst.x(), dst.y());
            hitLine.setStroke(Color.TRANSPARENT);
            hitLine.setStrokeWidth(16);
            hitLine.setCursor(Cursor.HAND);

            Line visibleLine = new Line(src.x(), src.y(), dst.x(), dst.y());
            visibleLine.setMouseTransparent(true);

            Color strokeColor;
            double strokeWidth;
            if (conn.status() == ConnectionStatus.DOWN) {
                strokeColor = Color.web(NetScopeTheme.DANGER);
                strokeWidth = 2.6;
                visibleLine.getStrokeDashArray().setAll(8.0, 6.0);
            } else if (isRouteEdge) {
                strokeColor = Color.web(accent);
                strokeWidth = 4.0;
                visibleLine.setEffect(NetScopeTheme.accentGlow(accent, 14));
            } else if (isSelected) {
                strokeColor = Color.web("#F8FAFC");
                strokeWidth = 3.4;
            } else if (conn.status() == ConnectionStatus.DEGRADED) {
                strokeColor = Color.web(NetScopeTheme.WARNING, hasRouteHighlight ? 0.35 : 0.85);
                strokeWidth = 2.4;
                visibleLine.getStrokeDashArray().setAll(5.0, 4.0);
            } else {
                strokeColor = Color.web("#4B6A9B", hasRouteHighlight ? 0.28 : 0.82);
                strokeWidth = 2.2;
            }
            visibleLine.setStroke(strokeColor);
            visibleLine.setStrokeWidth(strokeWidth);

            Label edgeLabel = new Label(formatLinkLabel(conn));
            edgeLabel.setMouseTransparent(true);
            edgeLabel.setVisible(showLinkLabels || isRouteEdge || isSelected || conn.status() != ConnectionStatus.ACTIVE);
            edgeLabel.setStyle("-fx-background-color: rgba(11,19,36,0.88); -fx-text-fill: "
                    + (conn.status() == ConnectionStatus.DOWN ? "#FCA5A5" : (isRouteEdge ? accent : "#94A3B8"))
                    + "; -fx-border-color: " + (isRouteEdge ? accent + "88" : "#223454")
                    + "; -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 2 6 2 6; -fx-font-size: 10px; -fx-font-family: '"
                    + NetScopeTheme.FONT_MONO + "';");
            positionEdgeLabel(edgeLabel, src.x(), src.y(), dst.x(), dst.y());

            hitLine.setOnMouseClicked(e -> {
                if (mode == InteractionMode.PAN || e.getButton() != MouseButton.PRIMARY) {
                    return;
                }
                selectedConnectionId = conn.id();
                selectedDeviceId = null;
                if (onConnectionSelected != null) {
                    onConnectionSelected.accept(conn.id());
                }
                rebuildScene();
                e.consume();
            });

            linksLayer.getChildren().addAll(visibleLine, hitLine, edgeLabel);
            linkVisuals.put(conn.id(), new LinkVisual(conn, visibleLine, hitLine, edgeLabel));
        }

        if (mode == InteractionMode.CONNECT && pendingConnectSourceId != null) {
            Device src = livePositions.get(pendingConnectSourceId);
            if (src != null) {
                rubberBandLine = new Line(src.x(), src.y(), src.x(), src.y());
                rubberBandLine.setStroke(Color.web(accent));
                rubberBandLine.setStrokeWidth(2.4);
                rubberBandLine.getStrokeDashArray().setAll(7.0, 5.0);
                rubberBandLine.setMouseTransparent(true);
                overlayLayer.getChildren().add(rubberBandLine);
            }
        }

        Map<String, Integer> routeHopOrder = new HashMap<>();
        if (hasRouteHighlight) {
            List<String> path = highlightedRoute.devicePath();
            for (int i = 0; i < path.size(); i++) {
                routeHopOrder.put(path.get(i), i);
            }
        }

        for (Device device : topology.devices()) {
            Device current = livePositions.getOrDefault(device.id(), device);
            boolean isSelected = current.id().equals(selectedDeviceId);
            boolean isPendingSource = current.id().equals(pendingConnectSourceId);
            boolean isOnRoute = routeDeviceIds.contains(current.id());
            Integer hopIndex = routeHopOrder.get(current.id());
            StackPane card = buildDeviceNode(current, isSelected, isPendingSource, isOnRoute, hopIndex, accent);
            nodeViews.put(current.id(), card);
            nodesLayer.getChildren().add(card);
        }

        redrawPackets();
    }

    private StackPane buildDeviceNode(Device device, boolean isSelected, boolean isPendingSource, boolean isOnRoute, Integer hopIndex, String accent) {
        StackPane container = new StackPane();
        container.setLayoutX(device.x() - NODE_WIDTH / 2.0);
        container.setLayoutY(device.y() - NODE_HEIGHT / 2.0);
        container.setPrefSize(NODE_WIDTH, NODE_HEIGHT);

        String borderColor = isPendingSource ? "#F59E0B"
                : (isSelected ? accent : (isOnRoute ? accent : "#293F63"));
        double borderWidth = (isSelected || isPendingSource || isOnRoute) ? 2.0 : 1.1;

        VBox box = new VBox(3);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(7, 8, 6, 8));
        box.setStyle("-fx-background-color: linear-gradient(to bottom, #162644, #0E182B);"
                + "-fx-background-radius: 12;"
                + "-fx-border-color: " + borderColor + ";"
                + "-fx-border-radius: 12;"
                + "-fx-border-width: " + borderWidth + ";");

        if (isSelected || isOnRoute || isPendingSource) {
            box.setEffect(NetScopeTheme.accentGlow(isPendingSource ? "#F59E0B" : accent, 15));
        } else {
            box.setEffect(NetScopeTheme.cardShadow());
        }

        Node icon = DeviceIconFactory.createDeviceIcon(device.type(), 30, accent);
        Label nameLbl = new Label(device.name());
        nameLbl.setFont(Font.font(NetScopeTheme.FONT_FAMILY, FontWeight.SEMI_BOLD, 11));
        nameLbl.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));
        nameLbl.setMaxWidth(NODE_WIDTH - 12);

        Label ipLbl = new Label(device.ipAddress());
        ipLbl.setFont(Font.font(NetScopeTheme.FONT_MONO, 9.5));
        ipLbl.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));

        box.getChildren().addAll(icon, nameLbl, ipLbl);

        Circle statusDot = new Circle(4.8, DeviceIconFactory.statusColor(device.status()));
        statusDot.setStroke(Color.web("#0A1220"));
        statusDot.setStrokeWidth(1.5);
        StackPane.setAlignment(statusDot, Pos.TOP_RIGHT);
        StackPane.setMargin(statusDot, new Insets(6, 7, 0, 0));

        container.getChildren().addAll(box, statusDot);
        if (hopIndex != null) {
            Label hopBadge = new Label(hopIndex == 0 ? "SRC" : "#" + hopIndex);
            hopBadge.setMouseTransparent(true);
            hopBadge.setStyle("-fx-background-color: " + accent + "; -fx-text-fill: #04101E;"
                    + "-fx-background-radius: 99; -fx-padding: 1 5 1 5; -fx-font-size: 9px; -fx-font-weight: bold; -fx-font-family: '"
                    + NetScopeTheme.FONT_MONO + "';");
            StackPane.setAlignment(hopBadge, Pos.TOP_LEFT);
            StackPane.setMargin(hopBadge, new Insets(5, 0, 0, 6));
            container.getChildren().add(hopBadge);
        }
        container.setCursor(mode == InteractionMode.PAN ? Cursor.OPEN_HAND : (mode == InteractionMode.CONNECT ? Cursor.CROSSHAIR : Cursor.HAND));

        final double[] dragOffset = new double[2];
        final double[] initialPos = new double[2];
        final boolean[] moved = new boolean[1];

        container.setOnMousePressed(e -> {
            if (mode == InteractionMode.PAN || e.getButton() != MouseButton.PRIMARY) {
                return;
            }
            if (mode == InteractionMode.CONNECT) {
                handleConnectClick(device.id());
                e.consume();
                return;
            }
            selectedDeviceId = device.id();
            selectedConnectionId = null;
            if (onDeviceSelected != null) {
                onDeviceSelected.accept(device.id());
            }
            if (mode == InteractionMode.SELECT) {
                Point2D worldPt = worldGroup.sceneToLocal(e.getSceneX(), e.getSceneY());
                Device curr = livePositions.getOrDefault(device.id(), device);
                dragOffset[0] = curr.x() - worldPt.getX();
                dragOffset[1] = curr.y() - worldPt.getY();
                initialPos[0] = curr.x();
                initialPos[1] = curr.y();
                moved[0] = false;
            }
            rebuildScene();
            e.consume();
        });

        container.setOnMouseDragged(e -> {
            if (mode != InteractionMode.SELECT || e.getButton() != MouseButton.PRIMARY) {
                return;
            }
            Point2D worldPt = worldGroup.sceneToLocal(e.getSceneX(), e.getSceneY());
            double snappedX = snapCoord(worldPt.getX() + dragOffset[0]);
            double snappedY = snapCoord(worldPt.getY() + dragOffset[1]);
            Device curr = livePositions.getOrDefault(device.id(), device).withPosition(snappedX, snappedY);
            livePositions.put(device.id(), curr);

            StackPane view = nodeViews.get(device.id());
            if (view != null) {
                view.setLayoutX(snappedX - NODE_WIDTH / 2.0);
                view.setLayoutY(snappedY - NODE_HEIGHT / 2.0);
            }
            updateAttachedLinks(device.id());
            redrawPackets();
            moved[0] = Math.abs(snappedX - initialPos[0]) > 0.01 || Math.abs(snappedY - initialPos[1]) > 0.01;
            e.consume();
        });

        container.setOnMouseReleased(e -> {
            if (mode == InteractionMode.SELECT && e.getButton() == MouseButton.PRIMARY && moved[0] && onDeviceMoved != null) {
                moved[0] = false;
                Device curr = livePositions.get(device.id());
                if (curr != null) {
                    onDeviceMoved.accept(device.id(), new double[]{curr.x(), curr.y()});
                }
            }
            if (mode != InteractionMode.PAN && e.getButton() == MouseButton.PRIMARY) {
                e.consume();
            }
        });

        return container;
    }

    private void handleConnectClick(String clickedDeviceId) {
        if (pendingConnectSourceId == null) {
            pendingConnectSourceId = clickedDeviceId;
            updateModeBanner();
            rebuildScene();
            if (onStatusMessage != null) {
                onStatusMessage.accept("Select target device to connect...");
            }
        } else {
            String src = pendingConnectSourceId;
            cancelPendingConnection();
            if (onConnectionRequested != null) {
                onConnectionRequested.accept(src, clickedDeviceId);
            }
        }
    }

    private void cancelPendingConnection() {
        pendingConnectSourceId = null;
        rubberBandLine = null;
        overlayLayer.getChildren().clear();
        updateModeBanner();
    }

    private void updateAttachedLinks(String deviceId) {
        for (LinkVisual lv : linkVisuals.values()) {
            if (lv.connection.involves(deviceId)) {
                Device src = livePositions.get(lv.connection.sourceDeviceId());
                Device dst = livePositions.get(lv.connection.targetDeviceId());
                if (src != null && dst != null) {
                    lv.visibleLine.setStartX(src.x());
                    lv.visibleLine.setStartY(src.y());
                    lv.visibleLine.setEndX(dst.x());
                    lv.visibleLine.setEndY(dst.y());
                    lv.hitLine.setStartX(src.x());
                    lv.hitLine.setStartY(src.y());
                    lv.hitLine.setEndX(dst.x());
                    lv.hitLine.setEndY(dst.y());
                    positionEdgeLabel(lv.label, src.x(), src.y(), dst.x(), dst.y());
                }
            }
        }
    }

    private void redrawPackets() {
        packetsLayer.getChildren().clear();
        if (currentPackets.isEmpty()) {
            return;
        }
        boolean glowEnabled = preferencesStore.get().showPacketGlow();
        String accent = NetScopeTheme.accentHex(preferencesStore.get().accentTheme());
        Map<String, Integer> nodeStackCounts = new HashMap<>();

        for (Packet p : currentPackets) {
            Device curr = livePositions.get(p.currentDeviceId());
            if (curr == null) {
                continue;
            }
            Device next = livePositions.get(p.nextDeviceId());
            double px = curr.x();
            double py = curr.y();
            if (p.status() == PacketStatus.IN_TRANSIT && next != null && !curr.id().equals(next.id())) {
                px = curr.x() + (next.x() - curr.x()) * p.hopProgress();
                py = curr.y() + (next.y() - curr.y()) * p.hopProgress();
            } else {
                String stackKey = curr.id() + ":" + p.status().name();
                int idx = nodeStackCounts.merge(stackKey, 1, Integer::sum) - 1;
                double stackOffsetY = (idx % 4) * 14.0;
                double stackOffsetX = (idx / 4) * 16.0;
                if (p.status() == PacketStatus.QUEUED) {
                    px = curr.x() - 34 - stackOffsetX;
                    py = curr.y() - 32 + stackOffsetY;
                } else if (p.status() == PacketStatus.DELIVERED) {
                    px = curr.x() + 30 + stackOffsetX;
                    py = curr.y() - 30 + stackOffsetY;
                } else if (p.status() == PacketStatus.DROPPED) {
                    if (next != null && !curr.id().equals(next.id())) {
                        px = curr.x() + (next.x() - curr.x()) * p.hopProgress();
                        py = curr.y() + (next.y() - curr.y()) * p.hopProgress() + stackOffsetY;
                    } else {
                        px = curr.x();
                        py = curr.y() + 34 + stackOffsetY;
                    }
                }
            }

            Color color = switch (p.status()) {
                case QUEUED -> Color.web(NetScopeTheme.WARNING);
                case IN_TRANSIT -> Color.web(accent);
                case DELIVERED -> Color.web(NetScopeTheme.SUCCESS);
                case DROPPED -> Color.web(NetScopeTheme.DANGER);
            };

            Circle halo = new Circle(px, py, p.status() == PacketStatus.IN_TRANSIT ? 11 : 8, color.deriveColor(0, 1, 1, 0.22));
            Circle core = new Circle(px, py, p.status() == PacketStatus.IN_TRANSIT ? 6.2 : 4.8, color);
            core.setStroke(Color.web("#06101F"));
            core.setStrokeWidth(1.5);
            if (glowEnabled && p.status() == PacketStatus.IN_TRANSIT) {
                core.setEffect(NetScopeTheme.accentGlow(toHex(color), 10));
            }

            packetsLayer.getChildren().addAll(halo, core);
            if (p.status() == PacketStatus.IN_TRANSIT && next != null && !curr.id().equals(next.id())) {
                double dx = next.x() - curr.x();
                double dy = next.y() - curr.y();
                double len = Math.hypot(dx, dy);
                if (len > 1.0) {
                    double ux = dx / len;
                    double uy = dy / len;
                    double tipX = px + ux * 11.0;
                    double tipY = py + uy * 11.0;
                    double baseX = px + ux * 4.5;
                    double baseY = py + uy * 4.5;
                    double perpX = -uy * 4.0;
                    double perpY = ux * 4.0;
                    Polygon arrow = new Polygon(
                            tipX, tipY,
                            baseX + perpX, baseY + perpY,
                            baseX - perpX, baseY - perpY
                    );
                    arrow.setFill(color);
                    packetsLayer.getChildren().add(arrow);
                }
            } else if (p.status() == PacketStatus.DROPPED) {
                Line x1 = new Line(px - 4, py - 4, px + 4, py + 4);
                Line x2 = new Line(px - 4, py + 4, px + 4, py - 4);
                x1.setStroke(Color.web("#FFFFFF"));
                x2.setStroke(Color.web("#FFFFFF"));
                x1.setStrokeWidth(1.6);
                x2.setStrokeWidth(1.6);
                packetsLayer.getChildren().addAll(x1, x2);
            }

            Label tag = new Label(p.id());
            tag.setLayoutX(px + 9);
            tag.setLayoutY(py - 16);
            tag.setStyle("-fx-background-color: rgba(7,13,24,0.9); -fx-text-fill: " + toHex(color)
                    + "; -fx-border-color: " + toHex(color) + "66; -fx-border-radius: 5; -fx-background-radius: 5;"
                    + "-fx-padding: 1 5 1 5; -fx-font-size: 9.5px; -fx-font-weight: bold; -fx-font-family: '"
                    + NetScopeTheme.FONT_MONO + "';");

            packetsLayer.getChildren().add(tag);
        }
    }

    private void positionEdgeLabel(Label label, double x1, double y1, double x2, double y2) {
        double midX = (x1 + x2) / 2.0;
        double midY = (y1 + y2) / 2.0;
        label.setLayoutX(midX - 28);
        label.setLayoutY(midY - 10);
    }

    private String formatLinkLabel(Connection c) {
        if (c.status() == ConnectionStatus.DOWN) {
            return "DOWN";
        }
        return String.format("%.0fms | w=%.0f", c.latencyMs(), c.effectiveCost());
    }

    private double snapCoord(double value) {
        UserPreferences prefs = preferencesStore.get();
        if (!prefs.snapToGrid()) {
            return value;
        }
        int step = prefs.gridSize();
        return Math.round(value / step) * (double) step;
    }

    private void zoomBy(double factor, double pivotX, double pivotY) {
        double oldZoom = zoom;
        double newZoom = Math.max(0.35, Math.min(2.4, oldZoom * factor));
        if (Math.abs(newZoom - oldZoom) < 0.001) {
            return;
        }
        double worldX = (pivotX - panX) / oldZoom;
        double worldY = (pivotY - panY) / oldZoom;
        zoom = newZoom;
        panX = pivotX - worldX * zoom;
        panY = pivotY - worldY * zoom;
        applyTransform();
        drawGrid();
        notifyZoom();
    }

    private void applyTransform() {
        worldGroup.setScaleX(zoom);
        worldGroup.setScaleY(zoom);
        worldGroup.setTranslateX(panX);
        worldGroup.setTranslateY(panY);
        // Keep Bounds initialized cleanly
        Bounds ignored = worldGroup.getBoundsInLocal();
    }

    private void notifyZoom() {
        if (onZoomChanged != null) {
            onZoomChanged.accept(zoom);
        }
    }

    private void drawGrid() {
        double w = gridCanvas.getWidth();
        double h = gridCanvas.getHeight();
        GraphicsContext gc = gridCanvas.getGraphicsContext2D();
        gc.clearRect(0, 0, w, h);

        UserPreferences prefs = preferencesStore.get();
        if (!prefs.gridVisible() || w <= 0 || h <= 0) {
            return;
        }

        double step = prefs.gridSize() * zoom;
        if (step < 10) {
            step *= 2;
        }
        double offsetX = ((panX % step) + step) % step;
        double offsetY = ((panY % step) + step) % step;

        gc.setStroke(Color.web("#16253E", 0.55));
        gc.setLineWidth(1.0);
        for (double x = offsetX; x < w; x += step) {
            gc.strokeLine(x, 0, x, h);
        }
        for (double y = offsetY; y < h; y += step) {
            gc.strokeLine(0, y, w, y);
        }

        // Subtle major cross points
        gc.setFill(Color.web("#2B446E", 0.6));
        for (double x = offsetX; x < w; x += step * 4) {
            for (double y = offsetY; y < h; y += step * 4) {
                gc.fillOval(x - 1.3, y - 1.3, 2.6, 2.6);
            }
        }
    }

    private String toHex(Color c) {
        return String.format("#%02X%02X%02X",
                (int) Math.round(c.getRed() * 255),
                (int) Math.round(c.getGreen() * 255),
                (int) Math.round(c.getBlue() * 255));
    }

    private record LinkVisual(Connection connection, Line visibleLine, Line hitLine, Label label) {
    }
}
