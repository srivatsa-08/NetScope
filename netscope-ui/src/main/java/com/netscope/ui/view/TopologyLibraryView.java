package com.netscope.ui.view;

import com.netscope.api.exception.NetScopeException;
import com.netscope.api.model.Connection;
import com.netscope.api.model.Device;
import com.netscope.api.model.NetworkSnapshot;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.SaveSlotInfo;
import com.netscope.api.model.TopologyTemplate;
import com.netscope.api.model.UserPreferences;
import com.netscope.ui.NavigationSection;
import com.netscope.ui.NetScopeContext;
import com.netscope.ui.theme.NetScopeTheme;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Gallery of classic and enterprise starter topologies plus saved workspace snapshots and JSON import/export.
 */
public class TopologyLibraryView extends ScrollPane {

    private final NetScopeContext context;
    private final VBox root = new VBox(20);
    private final FlowPane templateCards = new FlowPane(16, 16);
    private final VBox savedSlotsBox = new VBox(8);
    private final TextField saveNameField = new TextField();
    private final Consumer<UserPreferences> prefListener;

    public TopologyLibraryView(NetScopeContext context) {
        this.context = context;
        NetScopeTheme.styleDarkScrollPane(this);
        setFitToWidth(true);

        root.setPadding(new Insets(22));
        root.setStyle("-fx-background-color: transparent;");
        setContent(root);

        buildLayout();
        this.prefListener = p -> Platform.runLater(this::buildLayout);
        context.preferences().addListener(prefListener);
    }

    public void dispose() {
        context.preferences().removeListener(prefListener);
    }

    private void buildLayout() {
        root.getChildren().clear();
        String accent = NetScopeTheme.accentHex(context.preferences().get().accentTheme());

        VBox header = new VBox(4);
        header.getChildren().addAll(
                NetScopeTheme.sectionTitle("Topology Library & Snapshots"),
                NetScopeTheme.sectionSubtitle("Preview built-in reference topologies or persist and exchange snapshots via StorageService.")
        );

        templateCards.getChildren().clear();
        for (TopologyTemplate tpl : context.templates().getTemplates()) {
            templateCards.getChildren().add(createTemplateCard(tpl, accent));
        }

        VBox storageCard = buildStoragePanel(accent);
        root.getChildren().addAll(header, templateCards, storageCard);
        refreshSavedSlots();
    }

    private VBox createTemplateCard(TopologyTemplate template, String accent) {
        VBox card = new VBox(10);
        card.setPrefWidth(305);
        card.setPadding(new Insets(16));
        card.setStyle(NetScopeTheme.cardStyle());
        card.setEffect(NetScopeTheme.cardShadow());

        Canvas preview = renderMiniTopology(template.topology(), 271, 125, accent);
        VBox previewWrap = new VBox(preview);
        previewWrap.setPadding(new Insets(4));
        previewWrap.setStyle("-fx-background-color: #08101E; -fx-background-radius: 8; -fx-border-color: #1F304D; -fx-border-radius: 8;");

        HBox topRow = new HBox(8,
                NetScopeTheme.cardTitle(template.name()),
                NetScopeTheme.badge(template.category().getLabel(), NetScopeTheme.INFO)
        );
        topRow.setAlignment(Pos.CENTER_LEFT);

        Label summary = new Label(template.summary());
        summary.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 11.5));
        summary.setTextFill(Color.web(NetScopeTheme.TEXT_SECONDARY));
        summary.setWrapText(true);
        summary.setMinHeight(46);

        Label meta = new Label(String.format("%d devices  •  %d links  •  Best: %s",
                template.deviceCount(), template.connectionCount(), template.recommendedAlgorithm().name()));
        meta.setFont(Font.font(NetScopeTheme.FONT_MONO, 11));
        meta.setTextFill(Color.web(NetScopeTheme.TEXT_MUTED));

        Button loadBtn = new Button("Load Template into Workspace");
        NetScopeTheme.stylePrimaryButton(loadBtn, accent);
        loadBtn.setMaxWidth(Double.MAX_VALUE);
        loadBtn.setOnAction(e -> {
            try {
                context.simulation().reset();
                context.network().loadTopology(template.topology());
                context.showToast("Loaded template: " + template.name(), NetScopeContext.ToastType.SUCCESS);
                context.navigateTo(NavigationSection.WORKSPACE);
            } catch (Exception ex) {
                context.showToast("Failed to load template: " + ex.getMessage(), NetScopeContext.ToastType.ERROR);
            }
        });

        card.getChildren().addAll(previewWrap, topRow, summary, meta, loadBtn);
        return card;
    }

    private VBox buildStoragePanel(String accent) {
        VBox card = new VBox(12);
        card.setPadding(new Insets(18));
        card.setStyle(NetScopeTheme.cardStyle());

        HBox titleRow = new HBox(10);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        titleRow.getChildren().add(NetScopeTheme.cardTitle("Saved Topology Snapshots"));
        if (context.storage().isMockImplementation()) {
            titleRow.getChildren().add(NetScopeTheme.badge("MOCK STORAGE SERVICE", NetScopeTheme.WARNING));
        }

        saveNameField.setPromptText("Enter snapshot name (e.g. Lab-Topology-v1)");
        NetScopeTheme.styleTextInput(saveNameField);
        HBox.setHgrow(saveNameField, Priority.ALWAYS);

        Button saveBtn = new Button("Save Current Workspace");
        NetScopeTheme.stylePrimaryButton(saveBtn, accent);
        saveBtn.setOnAction(e -> {
            try {
                String name = saveNameField.getText().isBlank()
                        ? context.network().getTopology().name() + " Snapshot"
                        : saveNameField.getText().trim();
                SaveSlotInfo info = context.storage().saveTopology(context.network().getTopology(), name);
                saveNameField.clear();
                refreshSavedSlots();
                context.showToast("Saved snapshot: " + info.name(), NetScopeContext.ToastType.SUCCESS);
            } catch (NetScopeException ex) {
                context.showToast(ex.getMessage(), NetScopeContext.ToastType.ERROR);
            }
        });

        Button exportBtn = new Button("Export JSON");
        NetScopeTheme.styleSecondaryButton(exportBtn);
        exportBtn.setOnAction(e -> openJsonDialog(true));

        Button importBtn = new Button("Import JSON");
        NetScopeTheme.styleSecondaryButton(importBtn);
        importBtn.setOnAction(e -> openJsonDialog(false));

        HBox controls = new HBox(10, saveNameField, saveBtn, exportBtn, importBtn);
        controls.setAlignment(Pos.CENTER_LEFT);

        card.getChildren().addAll(titleRow, controls, savedSlotsBox);
        return card;
    }

    public void refreshSavedSlots() {
        savedSlotsBox.getChildren().clear();
        List<SaveSlotInfo> slots;
        try {
            slots = context.storage().listSavedTopologies();
        } catch (Exception ex) {
            Label err = new Label("Unable to load saved snapshots: " + ex.getMessage());
            err.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 12));
            err.setTextFill(Color.web("#FCA5A5"));
            savedSlotsBox.getChildren().add(err);
            return;
        }
        if (slots.isEmpty()) {
            Label empty = new Label("No saved snapshots yet. Enter a name above to save your current workspace.");
            empty.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 12));
            empty.setTextFill(Color.web(NetScopeTheme.TEXT_MUTED));
            empty.setPadding(new Insets(8, 4, 4, 4));
            savedSlotsBox.getChildren().add(empty);
            return;
        }
        for (SaveSlotInfo slot : slots) {
            HBox row = new HBox(10);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(10, 12, 10, 12));
            row.setStyle("-fx-background-color: #0D1729; -fx-background-radius: 8; -fx-border-color: #1F304D; -fx-border-radius: 8;");

            VBox info = new VBox(2);
            Label name = new Label(slot.name());
            name.setFont(Font.font(NetScopeTheme.FONT_FAMILY, FontWeight.SEMI_BOLD, 13));
            name.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));
            Label meta = new Label(slot.deviceCount() + " devices • " + slot.connectionCount() + " links • " + slot.format());
            meta.setFont(Font.font(NetScopeTheme.FONT_MONO, 11));
            meta.setTextFill(Color.web(NetScopeTheme.TEXT_MUTED));
            info.getChildren().addAll(name, meta);

            Region sp = new Region();
            HBox.setHgrow(sp, Priority.ALWAYS);

            Button loadBtn = new Button("Load");
            NetScopeTheme.styleSecondaryButton(loadBtn);
            loadBtn.setOnAction(e -> {
                try {
                    NetworkSnapshot snap = context.storage().loadTopology(slot.id());
                    context.simulation().reset();
                    context.network().loadTopology(snap.topology());
                    context.showToast("Loaded snapshot: " + slot.name(), NetScopeContext.ToastType.SUCCESS);
                    context.navigateTo(NavigationSection.WORKSPACE);
                } catch (Exception ex) {
                    context.showToast("Failed to load snapshot: " + ex.getMessage(), NetScopeContext.ToastType.ERROR);
                }
            });

            Button delBtn = new Button("Delete");
            NetScopeTheme.styleDangerButton(delBtn);
            delBtn.setOnAction(e -> {
                try {
                    context.storage().deleteSavedTopology(slot.id());
                    refreshSavedSlots();
                    context.showToast("Deleted snapshot: " + slot.name(), NetScopeContext.ToastType.INFO);
                } catch (Exception ex) {
                    context.showToast("Delete failed: " + ex.getMessage(), NetScopeContext.ToastType.ERROR);
                }
            });

            row.getChildren().addAll(info, sp, loadBtn, delBtn);
            savedSlotsBox.getChildren().add(row);
        }
    }

    private void openJsonDialog(boolean exportMode) {
        String exportedJson = null;
        if (exportMode) {
            try {
                exportedJson = context.storage().exportTopologyJson(context.network().getTopology());
            } catch (Exception ex) {
                context.showToast("Export failed: " + ex.getMessage(), NetScopeContext.ToastType.ERROR);
                return;
            }
        }

        Stage dialog = new Stage();
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle(exportMode ? "Export Topology JSON" : "Import Topology JSON");

        VBox box = new VBox(12);
        box.setPadding(new Insets(16));
        box.setBackground(NetScopeTheme.appGradientBackground());

        TextArea area = new TextArea();
        area.setPrefSize(560, 340);
        NetScopeTheme.styleTextArea(area);
        if (exportMode) {
            area.setText(exportedJson);
            area.setEditable(false);
        } else {
            area.setPromptText("Paste NetScope JSON topology payload here...");
        }

        Button actionBtn = new Button(exportMode ? "Close" : "Import into Workspace");
        NetScopeTheme.stylePrimaryButton(actionBtn, NetScopeTheme.accentHex(context.preferences().get().accentTheme()));
        actionBtn.setOnAction(e -> {
            if (exportMode) {
                dialog.close();
                return;
            }
            try {
                NetworkTopology imported = context.storage().importTopologyJson(area.getText());
                context.simulation().reset();
                context.network().loadTopology(imported);
                dialog.close();
                context.showToast("Imported topology: " + imported.name(), NetScopeContext.ToastType.SUCCESS);
                context.navigateTo(NavigationSection.WORKSPACE);
            } catch (Exception ex) {
                context.showToast("Import failed: " + ex.getMessage(), NetScopeContext.ToastType.ERROR);
            }
        });

        HBox footer = new HBox(actionBtn);
        footer.setAlignment(Pos.CENTER_RIGHT);

        box.getChildren().addAll(
                NetScopeTheme.cardTitle(exportMode ? "JSON Snapshot Output" : "Paste Topology JSON"),
                area,
                footer
        );
        dialog.setScene(new Scene(box));
        dialog.showAndWait();
    }

    private Canvas renderMiniTopology(NetworkTopology topology, double width, double height, String accent) {
        Canvas c = new Canvas(width, height);
        GraphicsContext gc = c.getGraphicsContext2D();
        gc.clearRect(0, 0, width, height);

        if (topology.devices().isEmpty()) {
            return c;
        }
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        Map<String, Device> map = new HashMap<>();
        for (Device d : topology.devices()) {
            map.put(d.id(), d);
            minX = Math.min(minX, d.x());
            minY = Math.min(minY, d.y());
            maxX = Math.max(maxX, d.x());
            maxY = Math.max(maxY, d.y());
        }

        double spanX = Math.max(100, maxX - minX);
        double spanY = Math.max(80, maxY - minY);
        double pad = 20;
        double scale = Math.min((width - pad * 2) / spanX, (height - pad * 2) / spanY);
        double offsetX = (width - spanX * scale) / 2.0 - minX * scale;
        double offsetY = (height - spanY * scale) / 2.0 - minY * scale;

        gc.setStroke(Color.web("#3B5C8F"));
        gc.setLineWidth(1.5);
        for (Connection link : topology.connections()) {
            Device a = map.get(link.sourceDeviceId());
            Device b = map.get(link.targetDeviceId());
            if (a != null && b != null) {
                gc.strokeLine(a.x() * scale + offsetX, a.y() * scale + offsetY,
                        b.x() * scale + offsetX, b.y() * scale + offsetY);
            }
        }

        for (Device d : topology.devices()) {
            double x = d.x() * scale + offsetX;
            double y = d.y() * scale + offsetY;
            gc.setFill(Color.web(accent, 0.25));
            gc.fillOval(x - 7, y - 7, 14, 14);
            gc.setFill(Color.web(accent));
            gc.fillOval(x - 3.8, y - 3.8, 7.6, 7.6);
        }
        return c;
    }
}
