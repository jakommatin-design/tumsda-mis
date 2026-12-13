package org.tumsda.mis.ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.LinkedHashMap;
import java.util.Map;

public final class MainFrame extends javax.swing.JFrame {
    private final CardLayout pageLayout = new CardLayout();
    private final JPanel pageContainer = new JPanel(pageLayout);
    private final Map<String, JButton> navigationButtons = new LinkedHashMap<>();
    private final JLabel pageTitle = new JLabel("Dashboard");

    public MainFrame() {
        setTitle("TUMSDA MIS");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(1120, 720));
        setSize(1440, 900);
        setLocationRelativeTo(null);
        getContentPane().setBackground(UiTheme.BACKGROUND);
        setLayout(new BorderLayout());
        add(createSidebar(), BorderLayout.WEST);
        add(createWorkspace(), BorderLayout.CENTER);

        pageContainer.add(new DashboardPanel(), "Dashboard");
        for (ModulePanel.Module module : ModulePanel.Module.values()) {
            pageContainer.add(new ModulePanel(module), module.title());
        }
        showPage("Dashboard");
    }

    private JPanel createSidebar() {
        JPanel sidebar = new JPanel();
        sidebar.setBackground(UiTheme.NAV_BACKGROUND);
        sidebar.setPreferredSize(new Dimension(248, 0));
        sidebar.setBorder(new EmptyBorder(22, 16, 18, 16));
        sidebar.setLayout(new BoxLayout(sidebar, BoxLayout.Y_AXIS));

        JPanel brand = new JPanel(new BorderLayout(12, 0));
        brand.setOpaque(false);
        brand.setBorder(new EmptyBorder(2, 4, 28, 4));
        JLabel mark = new JLabel("T", SwingConstants.CENTER);
        mark.setOpaque(true);
        mark.setBackground(new java.awt.Color(235, 247, 239));
        mark.setForeground(UiTheme.GREEN_DARK);
        mark.setFont(UiTheme.font(20, Font.BOLD));
        mark.setPreferredSize(new Dimension(42, 42));
        JLabel brandText = new JLabel("<html><b>TUMSDA</b><br><span style='font-size:10px'>MANAGEMENT SYSTEM</span></html>");
        brandText.setForeground(java.awt.Color.WHITE);
        brandText.setFont(UiTheme.font(14, Font.PLAIN));
        brand.add(mark, BorderLayout.WEST);
        brand.add(brandText, BorderLayout.CENTER);
        sidebar.add(brand);

        addSectionLabel(sidebar, "WORKSPACE");
        addNav(sidebar, "Dashboard", "▦");
        addNav(sidebar, "Members", "♙");
        addNav(sidebar, "Giving", "＄");
        addNav(sidebar, "Expenses", "↗");
        addNav(sidebar, "Assets", "▣");
        addNav(sidebar, "Ministries", "♧");
        addNav(sidebar, "Events", "▤");
        sidebar.add(Box.createVerticalStrut(18));
        addSectionLabel(sidebar, "INSIGHTS & ADMIN");
        addNav(sidebar, "Reports", "▥");
        addNav(sidebar, "Documents", "▤");
        addNav(sidebar, "Settings", "⚙");
        sidebar.add(Box.createVerticalGlue());

        JPanel status = new JPanel();
        status.setBackground(new java.awt.Color(29, 57, 49));
        status.setBorder(new EmptyBorder(13, 12, 13, 12));
        status.setLayout(new BoxLayout(status, BoxLayout.Y_AXIS));
        JLabel statusTitle = new JLabel("SYSTEM STATUS");
        statusTitle.setForeground(UiTheme.NAV_MUTED);
        statusTitle.setFont(UiTheme.font(10, Font.BOLD));
        JLabel statusText = new JLabel("●  UI preview mode");
        statusText.setForeground(new java.awt.Color(224, 238, 229));
        statusText.setFont(UiTheme.font(12, Font.PLAIN));
        status.add(statusTitle);
        status.add(Box.createVerticalStrut(8));
        status.add(statusText);
        sidebar.add(status);

        JLabel version = new JLabel("TUMSDA MIS  •  UI CONCEPT");
        version.setForeground(new java.awt.Color(129, 154, 142));
        version.setFont(UiTheme.font(10, Font.PLAIN));
        version.setBorder(new EmptyBorder(13, 2, 0, 2));
        sidebar.add(version);
        return sidebar;
    }

    private void addSectionLabel(JPanel sidebar, String text) {
        JLabel label = new JLabel(text);
        label.setForeground(new java.awt.Color(129, 154, 142));
        label.setFont(UiTheme.font(10, Font.BOLD));
        label.setBorder(new EmptyBorder(0, 10, 9, 0));
        label.setAlignmentX(LEFT_ALIGNMENT);
        sidebar.add(label);
    }

    private void addNav(JPanel sidebar, String text, String icon) {
        JButton button = new JButton("  " + icon + "     " + text);
        button.setHorizontalAlignment(SwingConstants.LEFT);
        button.setFont(UiTheme.font(13, Font.PLAIN));
        button.setForeground(UiTheme.NAV_MUTED);
        button.setBackground(UiTheme.NAV_BACKGROUND);
        button.setBorder(new EmptyBorder(11, 10, 11, 10));
        button.setFocusPainted(false);
        button.setAlignmentX(LEFT_ALIGNMENT);
        button.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        button.addActionListener(event -> showPage(text));
        navigationButtons.put(text, button);
        sidebar.add(button);
    }

    private JPanel createWorkspace() {
        JPanel workspace = new JPanel(new BorderLayout());
        workspace.setBackground(UiTheme.BACKGROUND);
        workspace.add(createTopBar(), BorderLayout.NORTH);
        pageContainer.setBackground(UiTheme.BACKGROUND);
        workspace.add(pageContainer, BorderLayout.CENTER);
        return workspace;
    }

    private JPanel createTopBar() {
        JPanel topBar = new JPanel(new BorderLayout());
        topBar.setBackground(java.awt.Color.WHITE);
        topBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UiTheme.BORDER),
                new EmptyBorder(16, 28, 16, 26)));
        JPanel titleArea = new JPanel();
        titleArea.setOpaque(false);
        titleArea.setLayout(new BoxLayout(titleArea, BoxLayout.Y_AXIS));
        pageTitle.setFont(UiTheme.font(18, Font.BOLD));
        pageTitle.setForeground(UiTheme.TEXT);
        JLabel breadcrumb = new JLabel("TUMSDA  /  MANAGEMENT INFORMATION SYSTEM");
        breadcrumb.setFont(UiTheme.font(10, Font.PLAIN));
        breadcrumb.setForeground(UiTheme.MUTED);
        titleArea.add(pageTitle);
        titleArea.add(Box.createVerticalStrut(4));
        titleArea.add(breadcrumb);
        topBar.add(titleArea, BorderLayout.WEST);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 2));
        actions.setOpaque(false);
        JTextField search = new JTextField("Search anything...");
        search.setPreferredSize(new Dimension(210, 36));
        search.setFont(UiTheme.font(12, Font.PLAIN));
        JButton notifications = new JButton("♧");
        notifications.setToolTipText("Notifications");
        notifications.setPreferredSize(new Dimension(38, 36));
        JButton profile = new JButton("<html><b>JM</b> &nbsp; John M.</html>");
        profile.setPreferredSize(new Dimension(130, 36));
        actions.add(search);
        actions.add(notifications);
        actions.add(profile);
        topBar.add(actions, BorderLayout.EAST);
        return topBar;
    }

    private void showPage(String name) {
        pageLayout.show(pageContainer, name);
        pageTitle.setText(name);
        navigationButtons.forEach((key, button) -> {
            boolean selected = key.equals(name);
            button.setBackground(selected ? new java.awt.Color(42, 75, 63) : UiTheme.NAV_BACKGROUND);
            button.setForeground(selected ? java.awt.Color.WHITE : UiTheme.NAV_MUTED);
            button.setFont(UiTheme.font(13, selected ? Font.BOLD : Font.PLAIN));
            button.setOpaque(true);
        });
    }
}
