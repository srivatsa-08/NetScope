package com.netscope.ui.components;

import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;

/**
 * Custom vector device icons and brand emblems built programmatically using JavaFX shapes and SVGPath.
 */
public final class DeviceIconFactory {

    private DeviceIconFactory() {
    }

    public static Node createBrandLogo(double size, String accentHex) {
        Group logo = new Group();
        double half = size / 2.0;

        Circle outer = new Circle(half, half, half - 2);
        outer.setFill(Color.web("#0E1D36"));
        outer.setStroke(Color.web(accentHex));
        outer.setStrokeWidth(2.0);

        Line l1 = new Line(half - size * 0.25, half - size * 0.14, half + size * 0.25, half - size * 0.14);
        Line l2 = new Line(half - size * 0.25, half - size * 0.14, half, half + size * 0.24);
        Line l3 = new Line(half + size * 0.25, half - size * 0.14, half, half + size * 0.24);
        for (Line line : new Line[]{l1, l2, l3}) {
            line.setStroke(Color.web(accentHex, 0.85));
            line.setStrokeWidth(1.8);
        }

        Circle n1 = new Circle(half - size * 0.25, half - size * 0.14, 3.2, Color.web("#F1F5F9"));
        Circle n2 = new Circle(half + size * 0.25, half - size * 0.14, 3.2, Color.web("#F1F5F9"));
        Circle n3 = new Circle(half, half + size * 0.24, 3.6, Color.web(accentHex));

        logo.getChildren().addAll(outer, l1, l2, l3, n1, n2, n3);
        return logo;
    }

    public static Node createDeviceIcon(DeviceType type, double size, String accentHex) {
        return switch (type) {
            case COMPUTER -> createComputerIcon(size, accentHex);
            case ROUTER -> createRouterIcon(size, accentHex);
            case SWITCH -> createSwitchIcon(size, accentHex);
            case SERVER -> createServerIcon(size, accentHex);
        };
    }

    public static Color statusColor(DeviceStatus status) {
        return switch (status) {
            case ONLINE -> Color.web("#10B981");
            case CONGESTED -> Color.web("#F59E0B");
            case OFFLINE -> Color.web("#EF4444");
            case MAINTENANCE -> Color.web("#A855F7");
        };
    }

    private static Node createComputerIcon(double size, String accentHex) {
        Group g = new Group();
        double s = size / 32.0;

        Rectangle monitor = new Rectangle(3.5 * s, 4.5 * s, 25 * s, 16 * s);
        monitor.setArcWidth(4 * s);
        monitor.setArcHeight(4 * s);
        monitor.setFill(Color.web("#0D182B"));
        monitor.setStroke(Color.web(accentHex));
        monitor.setStrokeWidth(1.8);

        Rectangle screenGlow = new Rectangle(6.5 * s, 7.5 * s, 19 * s, 10 * s);
        screenGlow.setArcWidth(2 * s);
        screenGlow.setArcHeight(2 * s);
        screenGlow.setFill(Color.web(accentHex, 0.20));

        Line scanLine = new Line(8.5 * s, 11 * s, 20 * s, 11 * s);
        scanLine.setStroke(Color.web(accentHex, 0.75));
        scanLine.setStrokeWidth(1.4);

        Line scanLine2 = new Line(8.5 * s, 14.5 * s, 16 * s, 14.5 * s);
        scanLine2.setStroke(Color.web("#94A3B8", 0.65));
        scanLine2.setStrokeWidth(1.4);

        Line stand = new Line(16 * s, 20.5 * s, 16 * s, 25.5 * s);
        stand.setStroke(Color.web("#CBD5E1"));
        stand.setStrokeWidth(2.1);

        Rectangle base = new Rectangle(9 * s, 25.2 * s, 14 * s, 2.2 * s);
        base.setArcWidth(1.5 * s);
        base.setArcHeight(1.5 * s);
        base.setFill(Color.web("#CBD5E1"));

        g.getChildren().addAll(monitor, screenGlow, scanLine, scanLine2, stand, base);
        return g;
    }

    private static Node createRouterIcon(double size, String accentHex) {
        Group g = new Group();
        double s = size / 32.0;

        Circle outerRing = new Circle(16 * s, 16 * s, 13 * s);
        outerRing.setFill(Color.web("#0D1B33"));
        outerRing.setStroke(Color.web(accentHex));
        outerRing.setStrokeWidth(2.0);

        Circle innerRing = new Circle(16 * s, 16 * s, 9.5 * s);
        innerRing.setFill(Color.TRANSPARENT);
        innerRing.setStroke(Color.web(accentHex, 0.25));
        innerRing.setStrokeWidth(1.0);

        SVGPath arrows = new SVGPath();
        arrows.setContent(
                "M 16 7.5 L 19 11 L 17 11 L 17 14 L 15 14 L 15 11 L 13 11 Z "
                        + "M 16 24.5 L 13 21 L 15 21 L 15 18 L 17 18 L 17 21 L 19 21 Z "
                        + "M 7.5 16 L 11 13 L 11 15 L 14 15 L 14 17 L 11 17 L 11 19 Z "
                        + "M 24.5 16 L 21 19 L 21 17 L 18 17 L 18 15 L 21 15 L 21 13 Z"
        );
        arrows.setFill(Color.web("#E2E8F0"));
        arrows.setScaleX(s);
        arrows.setScaleY(s);
        arrows.setTranslateX((s - 1.0) * 16.0);
        arrows.setTranslateY((s - 1.0) * 16.0);

        g.getChildren().addAll(outerRing, innerRing, arrows);
        return g;
    }

    private static Node createSwitchIcon(double size, String accentHex) {
        Group g = new Group();
        double s = size / 32.0;

        Rectangle box = new Rectangle(3 * s, 7.5 * s, 26 * s, 17 * s);
        box.setArcWidth(5 * s);
        box.setArcHeight(5 * s);
        box.setFill(Color.web("#0E1D36"));
        box.setStroke(Color.web("#38BDF8"));
        box.setStrokeWidth(1.9);

        Line topArrow = new Line(8 * s, 12.5 * s, 24 * s, 12.5 * s);
        topArrow.setStroke(Color.web(accentHex));
        topArrow.setStrokeWidth(1.8);
        Polygon topHead = new Polygon(24 * s, 12.5 * s, 20 * s, 10 * s, 20 * s, 15 * s);
        topHead.setFill(Color.web(accentHex));

        Line botArrow = new Line(8 * s, 18 * s, 24 * s, 18 * s);
        botArrow.setStroke(Color.web("#E2E8F0"));
        botArrow.setStrokeWidth(1.8);
        Polygon botHead = new Polygon(8 * s, 18 * s, 12 * s, 15.5 * s, 12 * s, 20.5 * s);
        botHead.setFill(Color.web("#E2E8F0"));

        // Port strip along bottom edge
        for (int i = 0; i < 4; i++) {
            Rectangle port = new Rectangle((7 + i * 5) * s, 21.5 * s, 3 * s, 1.5 * s);
            port.setFill(Color.web(i < 2 ? "#10B981" : "#38BDF8", 0.85));
            g.getChildren().add(port);
        }

        g.getChildren().add(0, box);
        g.getChildren().addAll(topArrow, topHead, botArrow, botHead);
        return g;
    }

    private static Node createServerIcon(double size, String accentHex) {
        Group g = new Group();
        double s = size / 32.0;

        Rectangle chassis = new Rectangle(6.5 * s, 3.5 * s, 19 * s, 25 * s);
        chassis.setArcWidth(4 * s);
        chassis.setArcHeight(4 * s);
        chassis.setFill(Color.web("#0D182B"));
        chassis.setStroke(Color.web("#818CF8"));
        chassis.setStrokeWidth(1.9);

        for (int i = 0; i < 3; i++) {
            double y = (7.2 + i * 6.6) * s;
            Rectangle bay = new Rectangle(9.5 * s, y, 13 * s, 4.0 * s);
            bay.setArcWidth(1.5 * s);
            bay.setArcHeight(1.5 * s);
            bay.setFill(Color.web("#17253D"));
            bay.setStroke(Color.web("#2B426B"));
            bay.setStrokeWidth(0.7);

            Line slot = new Line(11 * s, y + 2.0 * s, 17.5 * s, y + 2.0 * s);
            slot.setStroke(Color.web("#64748B"));
            slot.setStrokeWidth(1.2);

            Circle led = new Circle(20.5 * s, y + 2.0 * s, 1.3 * s,
                    i == 0 ? Color.web("#10B981") : Color.web(accentHex));
            g.getChildren().addAll(bay, slot, led);
        }

        g.getChildren().add(0, chassis);
        return g;
    }
}
