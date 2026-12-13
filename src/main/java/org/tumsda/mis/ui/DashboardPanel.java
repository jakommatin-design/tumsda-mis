package org.tumsda.mis.ui;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.geom.Ellipse2D;

public final class DashboardPanel extends JPanel {
    public DashboardPanel() {
        setLayout(new BorderLayout());
        setBackground(UiTheme.BACKGROUND);
        JPanel content = new JPanel();
        content.setBackground(UiTheme.BACKGROUND);
        content.setBorder(new EmptyBorder(22, 28, 28, 28));
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.add(createWelcome());
        content.add(Box.createVerticalStrut(20));
        content.add(createMetrics());
        content.add(Box.createVerticalStrut(20));
        content.add(createChartsAndEvents());
        content.add(Box.createVerticalStrut(20));
        content.add(createActivitySection());
        JScrollPane scroll = new JScrollPane(content);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.getViewport().setBackground(UiTheme.BACKGROUND);
        add(scroll, BorderLayout.CENTER);
    }

    private JPanel createWelcome() {
        WelcomeBanner panel = new WelcomeBanner();
        panel.setLayout(new BorderLayout(20, 0));
        panel.setBorder(new EmptyBorder(19, 24, 19, 22));
        panel.setPreferredSize(new Dimension(700, 154));
        panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 154));

        JLabel eyebrow = new JLabel("CHURCH OPERATIONS  /  OVERVIEW");
        eyebrow.setFont(UiTheme.font(10, Font.BOLD));
        eyebrow.setForeground(new Color(196, 226, 207));
        JLabel title = new JLabel("Welcome back, John");
        title.setFont(UiTheme.font(25, Font.BOLD));
        title.setForeground(Color.WHITE);
        JLabel subtitle = new JLabel("Your church at a glance, all in one place.");
        subtitle.setFont(UiTheme.font(13, Font.PLAIN));
        subtitle.setForeground(new Color(221, 239, 228));
        JPanel copy = new JPanel();
        copy.setOpaque(false);
        copy.setLayout(new BoxLayout(copy, BoxLayout.Y_AXIS));
        copy.add(eyebrow);
        copy.add(Box.createVerticalStrut(8));
        copy.add(title);
        copy.add(Box.createVerticalStrut(6));
        copy.add(subtitle);
        JLabel preview = new JLabel("ILLUSTRATIVE DATA");
        preview.setFont(UiTheme.font(9, Font.BOLD));
        preview.setForeground(new Color(244, 224, 169));
        preview.setBorder(new EmptyBorder(11, 0, 0, 0));
        copy.add(preview);
        JButton action = new JButton("＋  New record");
        action.setBackground(new Color(250, 255, 251));
        action.setForeground(UiTheme.GREEN_DARK);
        action.setFont(UiTheme.font(12, Font.BOLD));
        action.setBorder(new EmptyBorder(11, 16, 11, 16));
        action.setFocusPainted(false);
        JPanel right = new JPanel(new BorderLayout(0, 5));
        right.setOpaque(false);
        JPanel actionArea = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        actionArea.setOpaque(false);
        actionArea.add(action);
        right.add(actionArea, BorderLayout.NORTH);
        right.add(new DashboardIllustration(), BorderLayout.CENTER);
        panel.add(copy, BorderLayout.WEST);
        panel.add(right, BorderLayout.EAST);
        return panel;
    }

    private JPanel createMetrics() {
        JPanel grid = new JPanel(new GridLayout(1, 4, 14, 14));
        grid.setOpaque(false);
        grid.setMaximumSize(new Dimension(Integer.MAX_VALUE, 280));
        grid.add(metricCard("TOTAL MEMBERS", "1,248", "+ 4.8% this month", "♙", UiTheme.GREEN, "Active membership"));
        grid.add(metricCard("GIVING THIS MONTH", "TZS 8.46M", "+ 12.6% vs last month", "＄", UiTheme.BLUE, "All recorded giving"));
        grid.add(metricCard("MONTHLY EXPENSES", "TZS 3.12M", "Within monthly budget", "↗", UiTheme.ORANGE, "Approved & pending"));
        grid.add(metricCard("REGISTERED ASSETS", "186", "8 need attention", "▣", UiTheme.PURPLE, "Across all locations"));
        grid.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                int columns = grid.getWidth() < 900 ? 2 : 4;
                GridLayout layout = (GridLayout) grid.getLayout();
                if (layout.getColumns() != columns) {
                    grid.setLayout(new GridLayout(0, columns, 14, 14));
                    grid.revalidate();
                }
            }
        });
        return grid;
    }

    private JPanel metricCard(String label, String value, String note, String icon, Color accent, String footnote) {
        JPanel card = whiteCard();
        card.setLayout(new BorderLayout(0, 10));
        card.setBorder(new EmptyBorder(16, 17, 15, 17));
        JPanel heading = new JPanel(new BorderLayout());
        heading.setOpaque(false);
        JLabel title = new JLabel(label);
        title.setForeground(UiTheme.MUTED);
        title.setFont(UiTheme.font(10, Font.BOLD));
        JLabel iconLabel = new MetricIcon(icon, accent);
        heading.add(title, BorderLayout.WEST);
        heading.add(iconLabel, BorderLayout.EAST);
        JLabel amount = new JLabel(value);
        amount.setFont(UiTheme.font(23, Font.BOLD));
        amount.setForeground(UiTheme.TEXT);
        JLabel change = new JLabel(note);
        change.setFont(UiTheme.font(11, Font.PLAIN));
        change.setForeground(note.startsWith("+") ? UiTheme.GREEN : UiTheme.MUTED);
        JLabel foot = new JLabel(footnote);
        foot.setFont(UiTheme.font(10, Font.PLAIN));
        foot.setForeground(UiTheme.MUTED);
        JPanel lower = new JPanel();
        lower.setOpaque(false);
        lower.setLayout(new BoxLayout(lower, BoxLayout.Y_AXIS));
        lower.add(change);
        lower.add(Box.createVerticalStrut(3));
        lower.add(foot);
        card.add(heading, BorderLayout.NORTH);
        card.add(amount, BorderLayout.CENTER);
        card.add(lower, BorderLayout.SOUTH);
        return card;
    }

    private JPanel createChartsAndEvents() {
        JPanel row = new JPanel(new GridLayout(1, 2, 14, 0));
        row.setOpaque(false);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 318));
        row.add(createGivingChart());
        row.add(createEventsCard());
        return row;
    }

    private JPanel createGivingChart() {
        RoundedPanel card = whiteCard();
        card.setLayout(new BorderLayout());
        card.setBorder(new EmptyBorder(17, 18, 14, 18));
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(sectionTitle("Giving overview"), BorderLayout.WEST);
        JLabel range = new JLabel("LAST 6 MONTHS  ▾");
        range.setForeground(UiTheme.MUTED);
        range.setFont(UiTheme.font(10, Font.BOLD));
        header.add(range, BorderLayout.EAST);
        JLabel total = new JLabel("<html><b style='font-size:21px'>TZS 42.8M</b> &nbsp; <span style='color:#1c6f4f'>↑ 8.2%</span><br><span style='color:#738179;font-size:11px'>Total giving received</span></html>");
        total.setBorder(new EmptyBorder(12, 0, 0, 0));
        card.add(header, BorderLayout.NORTH);
        JPanel center = new JPanel(new BorderLayout());
        center.setOpaque(false);
        center.add(total, BorderLayout.NORTH);
        center.add(new GivingChart(), BorderLayout.CENTER);
        card.add(center, BorderLayout.CENTER);
        return card;
    }

    private JPanel createEventsCard() {
        RoundedPanel card = whiteCard();
        card.setLayout(new BorderLayout(0, 12));
        card.setBorder(new EmptyBorder(17, 18, 14, 18));
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(sectionTitle("Upcoming events"), BorderLayout.WEST);
        JButton viewAll = new JButton("View calendar  →");
        viewAll.setBorderPainted(false);
        viewAll.setContentAreaFilled(false);
        viewAll.setForeground(UiTheme.GREEN);
        viewAll.setFont(UiTheme.font(11, Font.BOLD));
        header.add(viewAll, BorderLayout.EAST);
        JPanel events = new JPanel();
        events.setOpaque(false);
        events.setLayout(new BoxLayout(events, BoxLayout.Y_AXIS));
        events.add(eventRow("SUN", "06", "Sunday Worship Service", "Main sanctuary  •  9:00 AM", "WORSHIP"));
        events.add(new javax.swing.JSeparator());
        events.add(eventRow("WED", "09", "Midweek Prayer Meeting", "Fellowship hall  •  6:00 PM", "PRAYER"));
        events.add(new javax.swing.JSeparator());
        events.add(eventRow("SAT", "12", "Youth Fellowship", "Church grounds  •  3:00 PM", "YOUTH"));
        events.add(new javax.swing.JSeparator());
        events.add(eventRow("SUN", "13", "New Members Class", "Room 2  •  11:30 AM", "CLASS"));
        card.add(header, BorderLayout.NORTH);
        card.add(events, BorderLayout.CENTER);
        return card;
    }

    private JPanel eventRow(String day, String date, String name, String detail, String tag) {
        JPanel row = new JPanel(new BorderLayout(12, 0));
        row.setOpaque(false);
        row.setBorder(new EmptyBorder(7, 0, 7, 0));
        JPanel dateBox = new RoundedPanel(12, false);
        dateBox.setBackground(UiTheme.GREEN_SOFT);
        dateBox.setPreferredSize(new Dimension(48, 48));
        dateBox.setBorder(new EmptyBorder(0, 0, 0, 0));
        dateBox.setLayout(new BoxLayout(dateBox, BoxLayout.Y_AXIS));
        JLabel dayLabel = new JLabel(day);
        dayLabel.setAlignmentX(CENTER_ALIGNMENT);
        dayLabel.setForeground(UiTheme.GREEN_DARK);
        dayLabel.setFont(UiTheme.font(9, Font.BOLD));
        JLabel dateLabel = new JLabel(date);
        dateLabel.setAlignmentX(CENTER_ALIGNMENT);
        dateLabel.setForeground(UiTheme.GREEN_DARK);
        dateLabel.setFont(UiTheme.font(17, Font.BOLD));
        dateBox.add(Box.createVerticalGlue());
        dateBox.add(dayLabel);
        dateBox.add(dateLabel);
        dateBox.add(Box.createVerticalGlue());
        JPanel description = new JPanel();
        description.setOpaque(false);
        description.setLayout(new BoxLayout(description, BoxLayout.Y_AXIS));
        JLabel title = new JLabel(name);
        title.setForeground(UiTheme.TEXT);
        title.setFont(UiTheme.font(12, Font.BOLD));
        JLabel sub = new JLabel(detail);
        sub.setForeground(UiTheme.MUTED);
        sub.setFont(UiTheme.font(10, Font.PLAIN));
        description.add(Box.createVerticalStrut(5));
        description.add(title);
        description.add(Box.createVerticalStrut(5));
        description.add(sub);
        JLabel category = new JLabel(tag);
        category.setForeground(UiTheme.GREEN);
        category.setFont(UiTheme.font(9, Font.BOLD));
        row.add(dateBox, BorderLayout.WEST);
        row.add(description, BorderLayout.CENTER);
        row.add(category, BorderLayout.EAST);
        return row;
    }

    private JPanel createActivitySection() {
        RoundedPanel card = whiteCard();
        card.setLayout(new BorderLayout(0, 12));
        card.setBorder(new EmptyBorder(17, 18, 14, 18));
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(sectionTitle("Recent activity"), BorderLayout.WEST);
        JLabel demo = new JLabel("SAMPLE PREVIEW DATA");
        demo.setForeground(UiTheme.MUTED);
        demo.setFont(UiTheme.font(9, Font.BOLD));
        header.add(demo, BorderLayout.EAST);
        String[] columns = {"ACTIVITY", "USER", "DATE & TIME", "STATUS"};
        Object[][] data = {
                {"New member profile created", "Sarah Mwinyi", "Today, 10:42 AM", "Completed"},
                {"Offering record submitted", "Peter Joseph", "Today, 09:18 AM", "Pending review"},
                {"Sunday service attendance updated", "Grace Mushi", "Yesterday, 02:35 PM", "Completed"}
        };
        card.add(header, BorderLayout.NORTH);
        card.add(new JScrollPane(createTable(columns, data)), BorderLayout.CENTER);
        return card;
    }

    static JTable createTable(String[] columns, Object[][] data) {
        DefaultTableModel model = new DefaultTableModel(data, columns) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        JTable table = new JTable(model);
        table.setRowHeight(39);
        table.setFont(UiTheme.font(12, Font.PLAIN));
        table.setForeground(UiTheme.TEXT);
        table.setGridColor(UiTheme.BORDER);
        table.setShowVerticalLines(false);
        table.setSelectionBackground(UiTheme.GREEN_SOFT);
        table.setSelectionForeground(UiTheme.TEXT);
        table.getTableHeader().setFont(UiTheme.font(10, Font.BOLD));
        table.getTableHeader().setForeground(UiTheme.MUTED);
        table.getTableHeader().setBackground(new Color(250, 251, 250));
        table.getTableHeader().setPreferredSize(new Dimension(0, 34));
        table.setFillsViewportHeight(true);
        return table;
    }

    private RoundedPanel whiteCard() {
        RoundedPanel panel = new RoundedPanel();
        panel.setBackground(Color.WHITE);
        return panel;
    }

    private JLabel sectionTitle(String text) {
        JLabel label = new JLabel(text);
        label.setFont(UiTheme.font(14, Font.BOLD));
        label.setForeground(UiTheme.TEXT);
        return label;
    }

    private static final class GivingChart extends JPanel {
        private final int[] values = {44, 58, 51, 72, 64, 86};
        private final String[] months = {"JUL", "AUG", "SEP", "OCT", "NOV", "DEC"};

        private GivingChart() {
            setOpaque(false);
            setPreferredSize(new Dimension(400, 150));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int left = 34;
            int right = getWidth() - 12;
            int top = 14;
            int base = getHeight() - 28;
            g.setFont(UiTheme.font(9, Font.PLAIN));
            for (int i = 0; i < 4; i++) {
                int y = top + i * (base - top) / 3;
                g.setColor(UiTheme.BORDER);
                g.drawLine(left, y, right, y);
                g.setColor(UiTheme.MUTED);
                g.drawString((30 - i * 10) + "M", 0, y + 3);
            }
            int slot = (right - left) / values.length;
            for (int i = 0; i < values.length; i++) {
                int barHeight = (base - top - 8) * values[i] / 100;
                int x = left + i * slot + slot / 4;
                int width = slot / 2;
                g.setColor(i == values.length - 1 ? UiTheme.GREEN : new Color(188, 220, 202));
                g.fillRoundRect(x, base - barHeight, width, barHeight, 8, 8);
                g.setColor(UiTheme.MUTED);
                int textWidth = g.getFontMetrics().stringWidth(months[i]);
                g.drawString(months[i], x + (width - textWidth) / 2, getHeight() - 8);
            }
            g.dispose();
        }
    }

    private static final class WelcomeBanner extends RoundedPanel {
        private WelcomeBanner() {
            super(24, true);
        }

        @Override
        protected void paintSurface(Graphics2D graphics, Shape shape) {
            graphics.setPaint(new GradientPaint(0, 0, new Color(20, 82, 59),
                    getWidth(), getHeight(), new Color(48, 139, 94)));
            graphics.fill(shape);
            graphics.clip(shape);
            graphics.setColor(new Color(255, 255, 255, 18));
            graphics.fill(new Ellipse2D.Double(getWidth() - 230, -115, 300, 300));
            graphics.setColor(new Color(255, 255, 255, 13));
            graphics.fill(new Ellipse2D.Double(getWidth() - 185, -72, 210, 210));
            graphics.setColor(new Color(238, 199, 115, 150));
            graphics.fill(new Ellipse2D.Double(getWidth() - 43, 26, 8, 8));
        }
    }

    private static final class DashboardIllustration extends JPanel {
        private DashboardIllustration() {
            setOpaque(false);
            setPreferredSize(new Dimension(184, 72));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            double scale = Math.min(getWidth() / 184.0, getHeight() / 96.0);
            g.translate((getWidth() - 184 * scale) / 2, (getHeight() - 96 * scale) / 2);
            g.scale(scale, scale);

            g.setColor(new Color(255, 255, 255, 46));
            g.fillRoundRect(20, 43, 145, 43, 8, 8);
            g.setColor(new Color(255, 255, 255, 95));
            g.fillRoundRect(31, 54, 123, 32, 4, 4);
            g.setColor(new Color(255, 255, 255, 125));
            g.fillRect(78, 20, 30, 66);
            g.setColor(new Color(251, 223, 157, 215));
            g.fillRect(91, 4, 4, 20);
            g.fillRect(84, 10, 18, 4);
            g.setColor(new Color(27, 96, 66, 150));
            g.fillRoundRect(39, 63, 13, 23, 3, 3);
            g.fillRoundRect(57, 63, 13, 23, 3, 3);
            g.fillRoundRect(116, 63, 13, 23, 3, 3);
            g.fillRoundRect(134, 63, 13, 23, 3, 3);
            g.setColor(new Color(251, 223, 157, 220));
            g.fillRoundRect(86, 65, 14, 21, 7, 7);

            Polygon roof = new Polygon(new int[]{14, 91, 171}, new int[]{48, 28, 48}, 3);
            g.setColor(new Color(255, 255, 255, 76));
            g.fill(roof);
            g.dispose();
        }
    }

    private static final class MetricIcon extends JLabel {
        private final Color accent;

        private MetricIcon(String text, Color accent) {
            super(text, SwingConstants.CENTER);
            this.accent = accent;
            setForeground(accent);
            setFont(UiTheme.font(16, Font.BOLD));
            setPreferredSize(new Dimension(36, 36));
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 24));
            g.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
            g.dispose();
            super.paintComponent(graphics);
        }
    }
}
