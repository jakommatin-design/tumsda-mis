package org.tumsda.mis.ui;

import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.RoundRectangle2D;

public class RoundedPanel extends JPanel {
    private final int arc;
    private final boolean elevated;

    public RoundedPanel() {
        this(18, true);
    }

    public RoundedPanel(int arc, boolean elevated) {
        this.arc = arc;
        this.elevated = elevated;
        setOpaque(false);
        setBackground(Color.WHITE);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int width = getWidth();
        int height = getHeight();
        if (elevated) {
            g.setColor(new Color(31, 59, 46, 5));
            g.fillRoundRect(1, 4, width - 2, height - 1, arc, arc);
            g.setColor(new Color(31, 59, 46, 8));
            g.fillRoundRect(1, 2, width - 2, height - 3, arc, arc);
        }
        Shape surface = new RoundRectangle2D.Float(0, 0, width - 1, Math.max(1, height - 5), arc, arc);
        g.clip(surface);
        paintSurface(g, surface);
        g.setColor(UiTheme.BORDER);
        g.draw(surface);
        g.dispose();
    }

    protected void paintSurface(Graphics2D graphics, Shape shape) {
        graphics.setColor(getBackground());
        graphics.fill(shape);
    }
}