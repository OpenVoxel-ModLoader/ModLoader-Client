package com.happyuky7.openvoxelmoding.loader.ui;

import net.openvoxel.engine.ui.GLUIRenderer;

import java.util.ArrayList;
import java.util.List;

/**
 * Titles, action bar and sidebar sent by a ModLoader server ({@code ML:title}, {@code ML:actionbar},
 * {@code ML:sidebar}). Text uses {@code &} colour codes. Times are in ticks (20 per second).
 */
public final class ServerHud {
    private ServerHud() {}

    private static String title = "", subtitle = "", actionBar = "", sidebarTitle = "";
    private static final List<String> SIDEBAR = new ArrayList<>();
    private static long titleStartNs, actionBarNs;
    private static float fadeIn, stay, fadeOut;

    public static synchronized void title(String t, String sub, int inTicks, int stayTicks, int outTicks) {
        title = t; subtitle = sub;
        fadeIn = Math.max(0, inTicks) / 20f; stay = Math.max(0, stayTicks) / 20f; fadeOut = Math.max(0, outTicks) / 20f;
        titleStartNs = System.nanoTime();
    }

    public static synchronized void actionBar(String text) { actionBar = text; actionBarNs = System.nanoTime(); }

    /** Empty title and no lines hides it. */
    public static synchronized void sidebar(String t, List<String> lines) {
        sidebarTitle = t == null ? "" : t;
        SIDEBAR.clear();
        if (lines != null) SIDEBAR.addAll(lines);
    }

    public static synchronized void reset() { title = subtitle = actionBar = sidebarTitle = ""; SIDEBAR.clear(); }

    private static float width(String s) { return GLUIRenderer.getTextWidth(ChatColors.strip(s)); }

    /** 2D rendering must already be set up. */
    public static synchronized void render(int w, int h) {
        long now = System.nanoTime();
        // title + subtitle, centred, faded
        float t = (now - titleStartNs) / 1e9f, total = fadeIn + stay + fadeOut;
        if (!title.isEmpty() || !subtitle.isEmpty()) {
            if (t <= total) {
                float a = t < fadeIn ? t / Math.max(0.001f, fadeIn) : t > fadeIn + stay ? 1f - (t - fadeIn - stay) / Math.max(0.001f, fadeOut) : 1f;
                a = Math.max(0f, Math.min(1f, a));
                if (!title.isEmpty()) {
                    // the game font has one size: draw the title twice offset for a bolder look
                    float x = (w - width(title)) / 2f, y = h * 0.32f;
                    ChatColors.drawText(title, x + 1, y + 1, 0f, 0f, 0f, a * 0.6f);
                    ChatColors.drawText(title, x, y, 1f, 1f, 1f, a);
                }
                if (!subtitle.isEmpty()) ChatColors.drawText(subtitle, (w - width(subtitle)) / 2f, h * 0.32f + 26, 0.85f, 0.85f, 0.85f, a);
            } else { title = ""; subtitle = ""; }
        }
        // action bar: above the hotbar and hunger, 3 s with a short fade
        float ab = (now - actionBarNs) / 1e9f;
        if (!actionBar.isEmpty() && ab < 3f) {
            float a = ab < 2.4f ? 1f : Math.max(0f, 1f - (ab - 2.4f) / 0.6f);
            ChatColors.drawText(actionBar, (w - width(actionBar)) / 2f, h - 104, 1f, 1f, 1f, a);
        }
        // sidebar: right edge, vertically centred
        if (!sidebarTitle.isEmpty() || !SIDEBAR.isEmpty()) {
            float lineH = 16, pad = 6, boxW = width(sidebarTitle);
            for (String l : SIDEBAR) boxW = Math.max(boxW, width(l));
            boxW += pad * 2;
            float boxH = (SIDEBAR.size() + 1) * lineH + pad * 2, x = w - boxW - 6, y = (h - boxH) / 2f;
            GLUIRenderer.drawPanel(x, y, boxW, boxH, 0f, 0f, 0f, 0.4f);
            GLUIRenderer.drawPanel(x, y, boxW, lineH + pad, 0f, 0f, 0f, 0.25f);
            ChatColors.drawText(sidebarTitle, x + (boxW - width(sidebarTitle)) / 2f, y + pad, 1f, 1f, 1f, 1f);
            for (int i = 0; i < SIDEBAR.size(); i++) ChatColors.drawText(SIDEBAR.get(i), x + pad, y + pad + (i + 1) * lineH, 1f, 1f, 1f, 1f);
        }
    }
}
