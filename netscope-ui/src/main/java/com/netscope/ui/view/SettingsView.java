package com.netscope.ui.view;

import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.UserPreferences;
import com.netscope.ui.NetScopeContext;
import com.netscope.ui.theme.NetScopeTheme;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.function.Consumer;

/**
 * Studio preferences view for animation speed, accent theme, canvas grid, and simulation defaults.
 */
public class SettingsView extends ScrollPane {

    private final NetScopeContext context;
    private final VBox root = new VBox(16);

    private ComboBox<String> themeCombo;
    private ComboBox<RoutingAlgorithm> defaultAlgCombo;
    private Slider animSpeedSlider;
    private Label animSpeedLabel;
    private Slider gridSizeSlider;
    private Label gridSizeLabel;
    private CheckBox gridVisibleCheck;
    private CheckBox snapToGridCheck;
    private CheckBox linkLabelsCheck;
    private CheckBox packetGlowCheck;
    private CheckBox autoFitCheck;
    private TextField defaultPacketSizeField;
    private Button applyBtn;
    private final Consumer<UserPreferences> prefListener;

    public SettingsView(NetScopeContext context) {
        this.context = context;
        NetScopeTheme.styleDarkScrollPane(this);
        setFitToWidth(true);

        root.setPadding(new Insets(22));
        root.setMaxWidth(820);
        root.setStyle("-fx-background-color: transparent;");
        setContent(root);

        buildLayout();
        loadFromPreferences(context.preferences().get());
        this.prefListener = prefs -> Platform.runLater(() -> updateAccentStyles(prefs.accentTheme()));
        context.preferences().addListener(prefListener);
    }

    public void dispose() {
        context.preferences().removeListener(prefListener);
    }

    private void updateAccentStyles(String themeName) {
        String accent = NetScopeTheme.accentHex(themeName);
        if (gridSizeLabel != null) {
            gridSizeLabel.setTextFill(Color.web(accent));
        }
        if (animSpeedLabel != null) {
            animSpeedLabel.setTextFill(Color.web(accent));
        }
        if (applyBtn != null) {
            NetScopeTheme.stylePrimaryButton(applyBtn, accent);
        }
    }

    private void buildLayout() {
        String accent = NetScopeTheme.accentHex(context.preferences().get().accentTheme());

        VBox header = new VBox(4);
        header.getChildren().addAll(
                NetScopeTheme.sectionTitle("Studio Settings"),
                NetScopeTheme.sectionSubtitle("Configure visual theme, workspace grid behavior, and default packet simulation parameters.")
        );

        // Theme & Visuals Card
        VBox visualCard = new VBox(12);
        visualCard.setPadding(new Insets(18));
        visualCard.setStyle(NetScopeTheme.cardStyle());
        visualCard.getChildren().add(NetScopeTheme.cardTitle("Theme & Canvas Visuals"));

        themeCombo = new ComboBox<>();
        themeCombo.getItems().setAll("Cyan Pulse", "Cobalt Electric", "Emerald Matrix", "Amber Telemetry");
        NetScopeTheme.styleComboBox(themeCombo);

        gridVisibleCheck = styledCheckBox("Show workspace coordinate grid");
        snapToGridCheck = styledCheckBox("Snap dragged/dropped devices to grid");
        linkLabelsCheck = styledCheckBox("Always display link latency & cost labels");
        packetGlowCheck = styledCheckBox("Enable neon glow halo on active packets");
        autoFitCheck = styledCheckBox("Auto-fit canvas when loading templates");

        gridSizeSlider = new Slider(16, 48, 28);
        gridSizeLabel = new Label("28 px");
        gridSizeLabel.setFont(Font.font(NetScopeTheme.FONT_MONO, FontWeight.BOLD, 12));
        gridSizeLabel.setTextFill(Color.web(accent));
        gridSizeSlider.valueProperty().addListener((o, ov, nv) -> gridSizeLabel.setText(Math.round(nv.doubleValue()) + " px"));

        visualCard.getChildren().addAll(
                settingRow("Accent Theme", themeCombo),
                settingRow("Grid Spacing", new HBox(10, gridSizeSlider, gridSizeLabel)),
                gridVisibleCheck,
                snapToGridCheck,
                linkLabelsCheck,
                packetGlowCheck,
                autoFitCheck
        );

        // Simulation Preferences Card
        VBox simCard = new VBox(12);
        simCard.setPadding(new Insets(18));
        simCard.setStyle(NetScopeTheme.cardStyle());
        simCard.getChildren().add(NetScopeTheme.cardTitle("Simulation Defaults"));

        animSpeedSlider = new Slider(0.25, 4.0, 1.0);
        animSpeedLabel = new Label("1.0x");
        animSpeedLabel.setFont(Font.font(NetScopeTheme.FONT_MONO, FontWeight.BOLD, 12));
        animSpeedLabel.setTextFill(Color.web(accent));
        animSpeedSlider.valueProperty().addListener((o, ov, nv) ->
                animSpeedLabel.setText(String.format("%.2gx", Math.round(nv.doubleValue() * 4.0) / 4.0)));

        defaultAlgCombo = new ComboBox<>();
        defaultAlgCombo.getItems().setAll(RoutingAlgorithm.values());
        NetScopeTheme.styleComboBox(defaultAlgCombo);

        defaultPacketSizeField = new TextField("512");
        defaultPacketSizeField.setPrefWidth(110);
        NetScopeTheme.styleTextInput(defaultPacketSizeField);

        simCard.getChildren().addAll(
                settingRow("Default Animation Speed", new HBox(10, animSpeedSlider, animSpeedLabel)),
                settingRow("Default Routing Algorithm", defaultAlgCombo),
                settingRow("Default Packet Size (bytes)", defaultPacketSizeField)
        );

        // Actions
        applyBtn = new Button("Apply Preferences");
        NetScopeTheme.stylePrimaryButton(applyBtn, accent);
        applyBtn.setOnAction(e -> applyPreferences());

        Button resetBtn = new Button("Reset to Defaults");
        NetScopeTheme.styleDangerButton(resetBtn);
        resetBtn.setOnAction(e -> {
            context.preferences().resetToDefaults();
            loadFromPreferences(context.preferences().get());
            context.showToast("Preferences reset to factory defaults.", NetScopeContext.ToastType.INFO);
        });

        HBox actions = new HBox(12, applyBtn, resetBtn);
        actions.setAlignment(Pos.CENTER_LEFT);

        root.getChildren().addAll(header, visualCard, simCard, actions);
    }

    private HBox settingRow(String labelText, javafx.scene.Node control) {
        HBox row = new HBox(12);
        row.setAlignment(Pos.CENTER_LEFT);
        Label lbl = new Label(labelText);
        lbl.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 12.5));
        lbl.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        row.getChildren().addAll(lbl, sp, control);
        return row;
    }

    private CheckBox styledCheckBox(String text) {
        CheckBox cb = new CheckBox(text);
        cb.setFont(Font.font(NetScopeTheme.FONT_FAMILY, 12.5));
        cb.setTextFill(Color.web(NetScopeTheme.TEXT_PRIMARY));
        cb.setStyle("-fx-cursor: hand;");
        return cb;
    }

    private void loadFromPreferences(UserPreferences prefs) {
        themeCombo.setValue(prefs.accentTheme());
        gridSizeSlider.setValue(prefs.gridSize());
        gridSizeLabel.setText(prefs.gridSize() + " px");
        gridVisibleCheck.setSelected(prefs.gridVisible());
        snapToGridCheck.setSelected(prefs.snapToGrid());
        linkLabelsCheck.setSelected(prefs.showLinkLabels());
        packetGlowCheck.setSelected(prefs.showPacketGlow());
        autoFitCheck.setSelected(prefs.autoFitOnTemplateLoad());
        animSpeedSlider.setValue(prefs.animationSpeed());
        animSpeedLabel.setText(String.format("%.2gx", prefs.animationSpeed()));
        defaultAlgCombo.setValue(prefs.defaultAlgorithm());
        defaultPacketSizeField.setText(String.valueOf(prefs.defaultPacketSizeBytes()));
    }

    private void applyPreferences() {
        try {
            int packetSize = Integer.parseInt(defaultPacketSizeField.getText().trim());
            double speed = Math.round(animSpeedSlider.getValue() * 4.0) / 4.0;
            int gridSize = (int) Math.round(gridSizeSlider.getValue());
            UserPreferences updated = new UserPreferences(
                    Math.max(0.25, speed),
                    gridVisibleCheck.isSelected(),
                    snapToGridCheck.isSelected(),
                    gridSize,
                    themeCombo.getValue(),
                    defaultAlgCombo.getValue(),
                    packetSize,
                    linkLabelsCheck.isSelected(),
                    packetGlowCheck.isSelected(),
                    autoFitCheck.isSelected()
            );
            context.preferences().update(updated);
            context.simulation().updateSpeed(updated.animationSpeed());
            context.showToast("Preferences applied.", NetScopeContext.ToastType.SUCCESS);
        } catch (Exception ex) {
            context.showToast("Invalid setting: " + ex.getMessage(), NetScopeContext.ToastType.ERROR);
        }
    }
}
