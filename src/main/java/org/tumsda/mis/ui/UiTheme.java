package org.tumsda.mis.ui;

import java.awt.Color;
import java.awt.Font;

public final class UiTheme {
    public static final Color GREEN = new Color(28, 111, 79);
    public static final Color GREEN_DARK = new Color(21, 86, 62);
    public static final Color GREEN_SOFT = new Color(232, 244, 237);
    public static final Color NAV_BACKGROUND = new Color(20, 42, 37);
    public static final Color NAV_MUTED = new Color(166, 188, 177);
    public static final Color BACKGROUND = new Color(246, 248, 247);
    public static final Color TEXT = new Color(35, 48, 42);
    public static final Color MUTED = new Color(115, 129, 121);
    public static final Color BORDER = new Color(230, 235, 231);
    public static final Color BLUE = new Color(65, 123, 194);
    public static final Color ORANGE = new Color(211, 142, 56);
    public static final Color PURPLE = new Color(132, 102, 181);

    private UiTheme() {
    }

    public static Font font(int size, int style) {
        return new Font("Segoe UI", style, size);
    }
}
