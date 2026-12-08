package com.netscope.ui.theme;

import javafx.animation.ScaleTransition;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.effect.DropShadow;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.Border;
import javafx.scene.layout.BorderStroke;
import javafx.scene.layout.BorderStrokeStyle;
import javafx.scene.layout.BorderWidths;
import javafx.scene.layout.CornerRadii;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.util.Duration;

/**
 * Central programmatic JavaFX styling, color palette, typography, and animation helpers.
 * Zero external CSS files are used anywhere in NetScope.
 */
public final class NetScopeTheme {

    public static final String BG_APP = "#070D18";
    public static final String BG_SHELL = "#0B1324";
    public static final String BG_PANEL = "#101B30";
    public static final String BG_CARD = "#14223B";
    public static final String BG_CARD_ELEVATED = "#192A48";
    public static final String BG_INPUT = "#0D1729";

    public static final String BORDER_SUBTLE = "#223454";
    public static final String BORDER_STRONG = "#314B75";

    public static final String TEXT_PRIMARY = "#F1F5F9";
    public static final String TEXT_SECONDARY = "#94A3B8";
    public static final String TEXT_MUTED = "#64748B";

    public static final String SUCCESS = "#10B981";
    public static final String WARNING = "#F59E0B";
    public static final String DANGER = "#EF4444";
    public static final String INFO = "#38BDF8";

    public static final String FONT_FAMILY = "Segoe UI";
    public static final String FONT_MONO = "Consolas";

    private NetScopeTheme() {
    }

    public static String accentHex(String themeName) {
        if (themeName == null) {
            return "#22D3EE";
        }
        return switch (themeName) {
            case "Cobalt Electric" -> "#3B82F6";
            case "Emerald Matrix" -> "#10B981";
            case "Amber Telemetry" -> "#F59E0B";
            default -> "#22D3EE";
        };
    }

    public static String accentSoftHex(String themeName) {
        if (themeName == null) {
            return "rgba(34,211,238,0.16)";
        }
        return switch (themeName) {
            case "Cobalt Electric" -> "rgba(59,130,246,0.16)";
            case "Emerald Matrix" -> "rgba(16,185,129,0.16)";
            case "Amber Telemetry" -> "rgba(245,158,11,0.16)";
            default -> "rgba(34,211,238,0.16)";
        };
    }

    public static Background appGradientBackground() {
        LinearGradient gradient = new LinearGradient(
                0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0.0, Color.web("#060B15")),
                new Stop(0.55, Color.web("#0A1324")),
                new Stop(1.0, Color.web("#0D1B33"))
        );
        return new Background(new BackgroundFill(gradient, CornerRadii.EMPTY, Insets.EMPTY));
    }

    public static Background panelBackground(String hex, double radius) {
        return new Background(new BackgroundFill(Color.web(hex), new CornerRadii(radius), Insets.EMPTY));
    }

    public static Border roundedBorder(String hex, double radius, double width) {
        return new Border(new BorderStroke(
                Color.web(hex),
                BorderStrokeStyle.SOLID,
                new CornerRadii(radius),
                new BorderWidths(width)
        ));
    }

    public static DropShadow cardShadow() {
        DropShadow shadow = new DropShadow();
        shadow.setColor(Color.rgb(2, 6, 18, 0.55));
        shadow.setRadius(18);
        shadow.setOffsetY(6);
        return shadow;
    }

    public static DropShadow accentGlow(String accentHex, double radius) {
        DropShadow glow = new DropShadow();
        glow.setColor(Color.web(accentHex, 0.45));
        glow.setRadius(radius);
        glow.setSpread(0.15);
        return glow;
    }

    public static String cardStyle() {
        return "-fx-background-color: linear-gradient(to bottom right, #14223B, #101B30);"
                + "-fx-background-radius: 12;"
                + "-fx-border-color: #223454;"
                + "-fx-border-radius: 12;"
                + "-fx-border-width: 1;";
    }

    public static String elevatedCardStyle(String accentHex) {
        return "-fx-background-color: linear-gradient(to bottom right, #182947, #111D34);"
                + "-fx-background-radius: 12;"
                + "-fx-border-color: " + accentHex + "66;"
                + "-fx-border-radius: 12;"
                + "-fx-border-width: 1.2;";
    }

    public static void stylePrimaryButton(Button button, String accentHex) {
        String base = "-fx-background-color: linear-gradient(to right, " + accentHex + ", #0EA5E9);"
                + "-fx-text-fill: #04101E;"
                + "-fx-font-family: '" + FONT_FAMILY + "';"
                + "-fx-font-weight: bold;"
                + "-fx-font-size: 12.5px;"
                + "-fx-background-radius: 8;"
                + "-fx-padding: 8 15 8 15;"
                + "-fx-cursor: hand;";
        String hover = "-fx-background-color: linear-gradient(to right, #67E8F9, " + accentHex + ");"
                + "-fx-text-fill: #04101E;"
                + "-fx-font-family: '" + FONT_FAMILY + "';"
                + "-fx-font-weight: bold;"
                + "-fx-font-size: 12.5px;"
                + "-fx-background-radius: 8;"
                + "-fx-padding: 8 15 8 15;"
                + "-fx-cursor: hand;";
        button.setStyle(base);
        button.setOnMouseEntered(e -> button.setStyle(hover));
        button.setOnMouseExited(e -> button.setStyle(base));
        attachHoverScale(button, 1.02);
    }

    public static void styleSecondaryButton(Button button) {
        String base = "-fx-background-color: #162541;"
                + "-fx-text-fill: " + TEXT_PRIMARY + ";"
                + "-fx-border-color: #2A4066;"
                + "-fx-border-radius: 8;"
                + "-fx-background-radius: 8;"
                + "-fx-font-family: '" + FONT_FAMILY + "';"
                + "-fx-font-size: 12px;"
                + "-fx-font-weight: 600;"
                + "-fx-padding: 7 13 7 13;"
                + "-fx-cursor: hand;";
        String hover = "-fx-background-color: #1F3358;"
                + "-fx-text-fill: #FFFFFF;"
                + "-fx-border-color: #38BDF8;"
                + "-fx-border-radius: 8;"
                + "-fx-background-radius: 8;"
                + "-fx-font-family: '" + FONT_FAMILY + "';"
                + "-fx-font-size: 12px;"
                + "-fx-font-weight: 600;"
                + "-fx-padding: 7 13 7 13;"
                + "-fx-cursor: hand;";
        button.setStyle(base);
        button.setOnMouseEntered(e -> button.setStyle(hover));
        button.setOnMouseExited(e -> button.setStyle(base));
    }

    public static void styleDangerButton(Button button) {
        String base = "-fx-background-color: rgba(239,68,68,0.16);"
                + "-fx-text-fill: #FCA5A5;"
                + "-fx-border-color: rgba(239,68,68,0.55);"
                + "-fx-border-radius: 8;"
                + "-fx-background-radius: 8;"
                + "-fx-font-family: '" + FONT_FAMILY + "';"
                + "-fx-font-size: 12px;"
                + "-fx-font-weight: 600;"
                + "-fx-padding: 7 13 7 13;"
                + "-fx-cursor: hand;";
        String hover = "-fx-background-color: rgba(239,68,68,0.28);"
                + "-fx-text-fill: #FFFFFF;"
                + "-fx-border-color: #EF4444;"
                + "-fx-border-radius: 8;"
                + "-fx-background-radius: 8;"
                + "-fx-font-family: '" + FONT_FAMILY + "';"
                + "-fx-font-size: 12px;"
                + "-fx-font-weight: 600;"
                + "-fx-padding: 7 13 7 13;"
                + "-fx-cursor: hand;";
        button.setStyle(base);
        button.setOnMouseEntered(e -> button.setStyle(hover));
        button.setOnMouseExited(e -> button.setStyle(base));
    }

    public static void styleTextInput(TextField field) {
        field.setStyle(
                "-fx-background-color: " + BG_INPUT + ";"
                        + "-fx-text-fill: " + TEXT_PRIMARY + ";"
                        + "-fx-prompt-text-fill: " + TEXT_MUTED + ";"
                        + "-fx-border-color: " + BORDER_SUBTLE + ";"
                        + "-fx-border-radius: 7;"
                        + "-fx-background-radius: 7;"
                        + "-fx-padding: 7 10 7 10;"
                        + "-fx-font-family: '" + FONT_FAMILY + "';"
                        + "-fx-font-size: 12.5px;"
        );
    }

    public static void styleTextArea(TextArea area) {
        area.setStyle(
                "-fx-control-inner-background: " + BG_INPUT + ";"
                        + "-fx-background-color: " + BG_INPUT + ";"
                        + "-fx-text-fill: " + TEXT_PRIMARY + ";"
                        + "-fx-prompt-text-fill: " + TEXT_MUTED + ";"
                        + "-fx-border-color: " + BORDER_SUBTLE + ";"
                        + "-fx-border-radius: 7;"
                        + "-fx-background-radius: 7;"
                        + "-fx-font-family: '" + FONT_MONO + "';"
                        + "-fx-font-size: 12px;"
        );
    }

    public static <T> void styleComboBox(ComboBox<T> combo) {
        combo.setStyle(
                "-fx-background-color: " + BG_INPUT + ";"
                        + "-fx-border-color: " + BORDER_SUBTLE + ";"
                        + "-fx-border-radius: 7;"
                        + "-fx-background-radius: 7;"
                        + "-fx-mark-color: #22D3EE;"
                        + "-fx-font-family: '" + FONT_FAMILY + "';"
                        + "-fx-font-size: 12.5px;"
        );
        combo.setButtonCell(new DarkListCell<>());
        combo.setCellFactory(listView -> new DarkListCell<>());
    }

    public static void styleDarkScrollPane(ScrollPane scrollPane) {
        scrollPane.setStyle(
                "-fx-background: " + BG_SHELL + ";"
                        + "-fx-background-color: transparent;"
                        + "-fx-border-color: transparent;"
                        + "-fx-padding: 0;"
        );
    }

    public static Label sectionTitle(String text) {
        Label label = new Label(text);
        label.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 20));
        label.setTextFill(Color.web(TEXT_PRIMARY));
        return label;
    }

    public static Label sectionSubtitle(String text) {
        Label label = new Label(text);
        label.setFont(Font.font(FONT_FAMILY, FontWeight.NORMAL, 12.5));
        label.setTextFill(Color.web(TEXT_SECONDARY));
        label.setWrapText(true);
        return label;
    }

    public static Label cardTitle(String text) {
        Label label = new Label(text);
        label.setFont(Font.font(FONT_FAMILY, FontWeight.SEMI_BOLD, 14));
        label.setTextFill(Color.web(TEXT_PRIMARY));
        return label;
    }

    public static Label fieldLabel(String text) {
        Label label = new Label(text);
        label.setFont(Font.font(FONT_FAMILY, FontWeight.SEMI_BOLD, 11.5));
        label.setTextFill(Color.web(TEXT_SECONDARY));
        return label;
    }

    public static Label badge(String text, String colorHex) {
        Label label = new Label(text);
        label.setStyle(
                "-fx-background-color: " + colorHex + "24;"
                        + "-fx-text-fill: " + colorHex + ";"
                        + "-fx-border-color: " + colorHex + "66;"
                        + "-fx-border-radius: 99;"
                        + "-fx-background-radius: 99;"
                        + "-fx-padding: 3 9 3 9;"
                        + "-fx-font-family: '" + FONT_FAMILY + "';"
                        + "-fx-font-size: 11px;"
                        + "-fx-font-weight: bold;"
        );
        return label;
    }

    public static void attachHoverScale(Node node, double scale) {
        node.setOnMousePressed(e -> {
            ScaleTransition st = new ScaleTransition(Duration.millis(90), node);
            st.setToX(0.98);
            st.setToY(0.98);
            st.play();
        });
        node.setOnMouseReleased(e -> {
            ScaleTransition st = new ScaleTransition(Duration.millis(110), node);
            st.setToX(scale);
            st.setToY(scale);
            st.play();
        });
    }

    private static final class DarkListCell<T> extends ListCell<T> {
        @Override
        protected void updateItem(T item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
                setStyle("-fx-background-color: " + BG_PANEL + "; -fx-text-fill: " + TEXT_PRIMARY + ";");
            } else {
                setText(item.toString());
                String bg = isSelected() ? "#1D3557" : BG_PANEL;
                setStyle("-fx-background-color: " + bg + ";"
                        + "-fx-text-fill: " + TEXT_PRIMARY + ";"
                        + "-fx-font-family: '" + FONT_FAMILY + "';"
                        + "-fx-font-size: 12.5px;"
                        + "-fx-padding: 6 10 6 10;");
            }
        }
    }
}
