package org.tumsda.mis.ui;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;

public final class ModulePanel extends JPanel {
    public enum Module {
        MEMBERS("Members", "Manage member profiles, membership status and contact details.",
                new String[]{"MEMBER ID", "FULL NAME", "MINISTRY", "PHONE", "STATUS"},
                new Object[][]{
                        {"TUM-02481", "Neema Joseph", "Choir", "+255 712 345 678", "Active"},
                        {"TUM-02480", "Daniel Mushi", "Youth", "+255 754 218 930", "Active"},
                        {"TUM-02479", "Rehema Paulo", "Women’s Ministry", "+255 687 102 456", "Active"},
                        {"TUM-02478", "Emanuel David", "Ushering", "+255 713 804 221", "New member"},
                        {"TUM-02477", "Esther Simon", "Children’s Ministry", "+255 765 345 190", "Active"}
                }),
        GIVING("Giving", "Review and manage tithes, offerings and other contributions.",
                new String[]{"REFERENCE", "DATE", "CATEGORY", "RECORDED BY", "AMOUNT (TZS)", "STATUS"},
                new Object[][]{
                        {"GIV-00842", "04 Dec 2026", "Tithe", "Peter Joseph", "450,000", "Recorded"},
                        {"GIV-00841", "04 Dec 2026", "Sunday offering", "Peter Joseph", "1,280,000", "Recorded"},
                        {"GIV-00840", "03 Dec 2026", "Building fund", "Sarah Mwinyi", "350,000", "Recorded"},
                        {"GIV-00839", "02 Dec 2026", "Thanksgiving", "Peter Joseph", "120,000", "Recorded"}
                }),
        EXPENSES("Expenses", "Track expenditure, supporting documents and approval status.",
                new String[]{"REFERENCE", "DATE", "DESCRIPTION", "CATEGORY", "AMOUNT (TZS)", "STATUS"},
                new Object[][]{
                        {"EXP-00216", "03 Dec 2026", "Power and utilities", "Utilities", "286,000", "Approved"},
                        {"EXP-00215", "02 Dec 2026", "Youth event supplies", "Ministry", "185,000", "Pending"},
                        {"EXP-00214", "01 Dec 2026", "Office stationery", "Administration", "74,500", "Approved"}
                }),
        ASSETS("Assets", "View church property, locations, condition and maintenance.",
                new String[]{"ASSET ID", "ASSET", "CATEGORY", "LOCATION", "CONDITION", "STATUS"},
                new Object[][]{
                        {"AST-00182", "Sound mixing console", "Audio equipment", "Main sanctuary", "Good", "In use"},
                        {"AST-00181", "Projector — Epson", "Electronics", "Fellowship hall", "Fair", "In use"},
                        {"AST-00180", "Office desktop PC", "IT equipment", "Church office", "Good", "In use"}
                }),
        MINISTRIES("Ministries", "Coordinate ministry teams, leaders and participation.",
                new String[]{"MINISTRY", "LEADER", "MEMBERS", "LAST ACTIVITY", "STATUS"},
                new Object[][]{
                        {"Youth Ministry", "Daniel Mushi", "86", "Youth Fellowship", "Active"},
                        {"Choir", "Neema Joseph", "42", "Sunday Worship", "Active"},
                        {"Women’s Ministry", "Rehema Paulo", "73", "Prayer Breakfast", "Active"},
                        {"Children’s Ministry", "Esther Simon", "38", "Sabbath School", "Active"}
                }),
        EVENTS("Events", "Plan church services, meetings and community activities.",
                new String[]{"EVENT", "DATE & TIME", "VENUE", "ORGANIZER", "ATTENDANCE"},
                new Object[][]{
                        {"Sunday Worship Service", "06 Dec 2026 • 9:00 AM", "Main sanctuary", "Church Office", "—"},
                        {"Midweek Prayer Meeting", "09 Dec 2026 • 6:00 PM", "Fellowship hall", "Prayer Ministry", "—"},
                        {"Youth Fellowship", "12 Dec 2026 • 3:00 PM", "Church grounds", "Youth Ministry", "—"}
                }),
        REPORTS("Reports", "Explore operational and financial summaries for authorized users.",
                new String[]{"REPORT", "CATEGORY", "PERIOD", "LAST GENERATED", "ACCESS"},
                new Object[][]{
                        {"Membership Summary", "Membership", "Current", "01 Dec 2026", "Available"},
                        {"Monthly Giving", "Finance", "Nov 2026", "02 Dec 2026", "Restricted"},
                        {"Asset Register", "Assets", "Current", "29 Nov 2026", "Available"},
                        {"Event Attendance", "Events", "Oct–Nov 2026", "28 Nov 2026", "Available"}
                }),
        DOCUMENTS("Documents", "Find registered church documents and authorized files.",
                new String[]{"DOCUMENT", "CATEGORY", "REFERENCE", "ADDED BY", "UPDATED"},
                new Object[][]{
                        {"Church Constitution", "Governance", "DOC-00018", "Church Secretary", "18 Nov 2026"},
                        {"Annual Calendar 2026", "Planning", "DOC-00017", "Church Secretary", "02 Nov 2026"},
                        {"Youth Ministry Plan", "Ministries", "DOC-00016", "Daniel Mushi", "15 Oct 2026"}
                }),
        SETTINGS("Settings", "Manage application preferences and administrative configuration.",
                new String[]{"SETTING", "DESCRIPTION", "CURRENT VALUE", "SCOPE"},
                new Object[][]{
                        {"Church name", "Organization display name", "TUMSDA Church", "Application"},
                        {"Currency", "Default financial currency", "TZS", "Application"},
                        {"Date format", "Date display preference", "dd MMM yyyy", "User"}
                });

        private final String title;
        private final String description;
        private final String[] columns;
        private final Object[][] rows;

        Module(String title, String description, String[] columns, Object[][] rows) {
            this.title = title;
            this.description = description;
            this.columns = columns;
            this.rows = rows;
        }

        public String title() {
            return title;
        }
    }

    public ModulePanel(Module module) {
        setLayout(new BorderLayout());
        setBackground(UiTheme.BACKGROUND);
        JPanel content = new JPanel(new BorderLayout(0, 18));
        content.setBackground(UiTheme.BACKGROUND);
        content.setBorder(new EmptyBorder(25, 28, 26, 28));
        content.add(createHeading(module), BorderLayout.NORTH);
        content.add(createTableCard(module), BorderLayout.CENTER);
        add(content, BorderLayout.CENTER);
    }

    private JPanel createHeading(Module module) {
        JPanel heading = new JPanel(new BorderLayout());
        heading.setOpaque(false);
        JPanel copy = new JPanel();
        copy.setOpaque(false);
        copy.setLayout(new BoxLayout(copy, BoxLayout.Y_AXIS));
        JLabel title = new JLabel(module.title);
        title.setFont(UiTheme.font(22, Font.BOLD));
        title.setForeground(UiTheme.TEXT);
        JLabel description = new JLabel(module.description);
        description.setFont(UiTheme.font(13, Font.PLAIN));
        description.setForeground(UiTheme.MUTED);
        description.setBorder(new EmptyBorder(6, 0, 0, 0));
        copy.add(title);
        copy.add(description);
        JButton action = new JButton(module == Module.REPORTS ? "Export report" : "+  Add " + singular(module));
        action.setBackground(UiTheme.GREEN);
        action.setForeground(Color.WHITE);
        action.setFont(UiTheme.font(12, Font.BOLD));
        action.setBorder(new EmptyBorder(10, 16, 10, 16));
        action.setFocusPainted(false);
        heading.add(copy, BorderLayout.WEST);
        heading.add(action, BorderLayout.EAST);
        return heading;
    }

    private JPanel createTableCard(Module module) {
        RoundedPanel card = new RoundedPanel();
        card.setLayout(new BorderLayout(0, 14));
        card.setBackground(Color.WHITE);
        card.setBorder(new EmptyBorder(18, 18, 14, 18));
        JPanel toolbar = new JPanel(new BorderLayout(12, 0));
        toolbar.setOpaque(false);
        JTextField search = new JTextField("Search " + module.title.toLowerCase() + "...");
        search.setPreferredSize(new Dimension(270, 36));
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        controls.setOpaque(false);
        controls.add(search);
        JComboBox<String> filter = new JComboBox<>(new String[]{"All status", "Active", "Pending", "Archived"});
        filter.setPreferredSize(new Dimension(140, 36));
        controls.add(filter);
        JButton more = new JButton("Filter  ▾");
        more.setPreferredSize(new Dimension(92, 36));
        controls.add(more);
        JLabel count = new JLabel(module.rows.length + " records  •  SAMPLE PREVIEW DATA");
        count.setForeground(UiTheme.MUTED);
        count.setFont(UiTheme.font(10, Font.BOLD));
        toolbar.add(controls, BorderLayout.WEST);
        toolbar.add(count, BorderLayout.EAST);

        JTable table = DashboardPanel.createTable(module.columns, module.rows);
        JScrollPane scrollPane = new JScrollPane(table);
        scrollPane.setBorder(BorderFactory.createLineBorder(UiTheme.BORDER));

        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        JLabel range = new JLabel("Showing 1–" + module.rows.length + " of " + module.rows.length + " sample records");
        range.setForeground(UiTheme.MUTED);
        range.setFont(UiTheme.font(11, Font.PLAIN));
        JPanel paging = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        paging.setOpaque(false);
        JButton previous = new JButton("‹");
        JButton current = new JButton("1");
        JButton next = new JButton("›");
        previous.setEnabled(false);
        next.setEnabled(false);
        current.setForeground(UiTheme.GREEN);
        paging.add(previous);
        paging.add(current);
        paging.add(next);
        footer.add(range, BorderLayout.WEST);
        footer.add(paging, BorderLayout.EAST);
        card.add(toolbar, BorderLayout.NORTH);
        card.add(scrollPane, BorderLayout.CENTER);
        card.add(footer, BorderLayout.SOUTH);
        return card;
    }

    private String singular(Module module) {
        return switch (module) {
            case MEMBERS -> "member";
            case GIVING -> "contribution";
            case EXPENSES -> "expense";
            case ASSETS -> "asset";
            case MINISTRIES -> "ministry";
            case EVENTS -> "event";
            case DOCUMENTS -> "document";
            case SETTINGS -> "setting";
            case REPORTS -> "report";
        };
    }
}
