package com.happyuky7.openvoxelmoding.loader.ui;

import net.openvoxel.engine.VoxelEngine;
import net.openvoxel.engine.rendering.Camera;
import net.openvoxel.engine.rendering.Texture;
import net.openvoxel.engine.ui.GLUIRenderer;
import net.openvoxel.engine.ui.Theme;
import net.openvoxel.engine.ui.UIManager;
import net.openvoxel.engine.ui.widgets.*;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Field;
import java.util.List;
import java.util.function.Consumer;

/**
 * Drawing helpers and widgets built on the game's immediate-mode UI renderer, in the game's own look
 * ({@link Theme}: dark navy panels, 1px borders, blue accent on hover, plain light text) so ModLoader
 * screens match the game's menus, settings and inventory.
 */
public final class Mc {
    private Mc() {}

    public static final float[] TEXT = Theme.TEXT;
    /** Text on windows (the game's windows are dark, so it is the normal text colour). */
    public static final float[] TEXT_DARK = Theme.TEXT;
    public static final float[] TEXT_DIM = Theme.TEXT_DIM;
    /** Accent for highlighted text (status lines, active entries). */
    static final float[] YELLOW = Theme.GREEN;
    public static final float[] ACCENT = Theme.BLUE;

    private static Texture dirt, stone, logo;
    private static boolean texturesTried;

    private static void loadTextures() {
        if (texturesTried) return;
        texturesTried = true;
        try { dirt = new Texture("textures/blocks/dirt.png"); } catch (Exception e) { dirt = null; }
        try { stone = new Texture("textures/blocks/stone.png"); } catch (Exception e) { stone = null; }
        try { logo = new Texture("textures/logo.png"); } catch (Exception e) { logo = null; }
    }

    static Texture logo() { loadTextures(); return logo; }

    /** Tiled, darkened dirt like the classic options background. */
    static void dirt(float x, float y, float w, float h, float shade) {
        loadTextures();
        if (dirt == null) { GLUIRenderer.drawPanel(x, y, w, h, 0.16f, 0.11f, 0.07f, 1f); return; }
        float tile = 32f;
        for (float ty = y; ty < y + h; ty += tile)
            for (float tx = x; tx < x + w; tx += tile) {
                float tw = Math.min(tile, x + w - tx), th = Math.min(tile, y + h - ty);
                float u1 = tw / tile, v1 = th / tile;
                GLUIRenderer.drawTexturedQuad(dirt, tx, ty, tx + tw, ty, tx + tw, ty + th, tx, ty + th,
                        0, 1, u1, 1, u1, 1 - v1, 0, 1 - v1, shade);
            }
    }

    public static void text(String s, float x, float y, float[] c) { text(s, x, y, c[0], c[1], c[2], 1f); }

    /** Plain text like the game's labels. {@code y} is the baseline like {@link Label}. */
    public static void text(String s, float x, float y, float r, float g, float b, float a) {
        GLUIRenderer.drawText(s, x, y, r, g, b, a);
    }

    /** Scaled text (scale 1 = the UI font). */
    public static void text(String s, float x, float y, float scale, float[] c) {
        GLUIRenderer.drawText(s, x, y, scale, c[0], c[1], c[2], 1f);
    }

    public static void centered(String s, float cx, float y, float[] c) {
        text(s, cx - GLUIRenderer.getTextWidth(s) / 2f, y, c);
    }

    static float baseline(float y, float h) {
        float fh = GLUIRenderer.getFontHeight();
        return y + (h - fh) / 2f + fh * 0.75f;
    }

    /** The game's button: panel colour, hover colour and blue border on hover, centred text. */
    public static void button(float x, float y, float w, float h, String label, boolean hovered, boolean enabled) {
        float[] bg = !enabled ? Theme.SUNKEN : hovered ? Theme.HOVER : Theme.PANEL;
        float[] border = enabled && hovered ? Theme.BLUE : Theme.BORDER;
        GLUIRenderer.drawPanel(x, y, w, h, bg[0], bg[1], bg[2], 1f);
        GLUIRenderer.drawBorder(x, y, w, h, 1f, border[0], border[1], border[2], 1f);
        centered(label, x + w / 2f, baseline(y, h), enabled ? TEXT : TEXT_DIM);
    }

    /** Selectable button (tabs, categories): the selected one gets the selection colour and a blue edge. */
    public static void tab(float x, float y, float w, float h, String label, boolean hovered, boolean selected) {
        float[] bg = selected ? Theme.SELECTED : hovered ? Theme.HOVER : Theme.PANEL;
        GLUIRenderer.drawPanel(x, y, w, h, bg[0], bg[1], bg[2], 1f);
        float[] border = selected || hovered ? Theme.BLUE : Theme.BORDER;
        GLUIRenderer.drawBorder(x, y, w, h, 1f, border[0], border[1], border[2], 1f);
        if (selected) GLUIRenderer.drawRect(x + 1, y + h - 3, w - 2, 2, Theme.BLUE[0], Theme.BLUE[1], Theme.BLUE[2], 1f);
        if (label != null && !label.isEmpty()) centered(label, x + w / 2f, baseline(y, h), selected ? TEXT : hovered ? TEXT : TEXT_DIM);
    }

    /** Window panel like the game's dialogs and inventory. */
    public static void window(float x, float y, float w, float h) {
        GLUIRenderer.drawPanel(x, y, w, h, Theme.PANEL[0], Theme.PANEL[1], Theme.PANEL[2], 0.97f);
        GLUIRenderer.drawBorder(x, y, w, h, 1f, Theme.BORDER[0], Theme.BORDER[1], Theme.BORDER[2], 1f);
    }

    /** Section header inside a window: dim caption with a thin rule to the right. */
    public static void section(String caption, float x, float y, float w) {
        text(caption, x, y, Theme.TEXT_DIM);
        float tw = GLUIRenderer.getTextWidth(caption) + 8;
        if (w > tw) GLUIRenderer.drawRect(x + tw, y - 5, w - tw, 1, Theme.BORDER[0], Theme.BORDER[1], Theme.BORDER[2], 1f);
    }

    /** Inventory slot like the game's {@code ItemSlot}: sunken, blue border and lighter fill on hover. */
    public static void slot(float x, float y, float s, boolean highlight) {
        float[] bg = highlight ? Theme.SELECTED : Theme.SUNKEN;
        GLUIRenderer.drawRect(x, y, s, s, bg[0], bg[1], bg[2], 1f);
        float[] border = highlight ? Theme.BLUE : Theme.BORDER;
        GLUIRenderer.drawBorder(x, y, s, s, 1f, border[0], border[1], border[2], 1f);
    }

    /** Tooltip box (first line bright, the rest dim; {@code &} colour codes allowed). */
    public static void tooltip(List<String> lines, float mx, float my, int screenW) {
        if (lines == null || lines.isEmpty()) return;
        float tw = 0;
        for (String l : lines) tw = Math.max(tw, GLUIRenderer.getTextWidth(l));
        tw += 14;
        float th = 10 + lines.size() * 20;
        float x = Math.min(mx + 14, screenW - tw - 4), y = Math.max(4, my - th - 6);
        GLUIRenderer.drawPanel(x, y, tw, th, Theme.BG[0], Theme.BG[1], Theme.BG[2], 0.96f);
        GLUIRenderer.drawBorder(x, y, tw, th, 1f, Theme.BLUE[0], Theme.BLUE[1], Theme.BLUE[2], 1f);
        for (int i = 0; i < lines.size(); i++) text(lines.get(i), x + 7, y + 22 + i * 20, i == 0 ? TEXT : TEXT_DIM);
    }

    /** Translucent hotbar slot used on the in-game HUD. */
    static void hudSlot(float x, float y, float s, boolean selected) {
        GLUIRenderer.drawPanel(x, y, s, s, 0f, 0f, 0f, 0.45f);
        GLUIRenderer.drawBorder(x, y, s, s, 1.5f, 0.55f, 0.55f, 0.55f, 0.85f);
        if (selected) GLUIRenderer.drawBorder(x - 2, y - 2, s + 4, s + 4, 3f, 1f, 1f, 1f, 1f);
    }

    public static float[] mouse() {
        float[] fake = DebugInput.mouse;
        if (fake != null) return fake.clone();
        double[] mx = new double[1], my = new double[1];
        GLFW.glfwGetCursorPos(UIManager.get().getWindow(), mx, my);
        return new float[]{(float) mx[0], (float) my[0]};
    }

    public static int[] windowSize() {
        int[] w = new int[1], h = new int[1];
        GLFW.glfwGetWindowSize(UIManager.get().getWindow(), w, h);
        return new int[]{w[0], h[0]};
    }

    static Camera cameraIfInWorld() {
        VoxelEngine engine = VoxelEngine.getEngine();
        return engine != null && engine.isWorldActive() ? engine.getCamera() : null;
    }

    private static Field widgetsField;

    @SuppressWarnings("unchecked")
    static List<Widget> widgetsOf(Screen screen) throws Exception {
        if (widgetsField == null) { widgetsField = Screen.class.getDeclaredField("widgets"); widgetsField.setAccessible(true); }
        return (List<Widget>) widgetsField.get(screen);
    }

    // ---- Widgets ---------------------------------------------------------------------

    public static final class McButton extends Button {
        private String label;
        McButton(float x, float y, float w, float h, String text, Consumer<Button> onClick) { super(x, y, w, h, text, onClick); label = text; }
        @Override public void setText(String text) { super.setText(text); label = text; }
        @Override protected void renderWidget() { button(x, y, width, height, label, hovered, enabled); }
    }

    public static final class McLabel extends Label {
        private String label; private float[] color = TEXT; private boolean centered; private float cw;
        McLabel(float x, float y, String text) { super(x, y, text); label = text; }
        McLabel color(float[] c) { color = c; return this; }
        McLabel centerIn(float w) { centered = true; cw = w; return this; }
        @Override public void setText(String text) { super.setText(text); label = text; }
        @Override protected void renderWidget() {
            if (label == null) return;
            if (centered) centered(label, x + cw / 2f, y, color); else text(label, x, y, color);
        }
    }

    /** Horizontal slider in the options style; value in [0,1]. */
    public static final class McSlider extends Widget {
        interface Format { String label(float v); }
        private float value; private final Format format; private final Consumer<Float> onChange; private boolean dragging;
        McSlider(float x, float y, float w, float h, float value, Format format, Consumer<Float> onChange) { super(x, y, w, h); this.value = value; this.format = format; this.onChange = onChange; }
        @Override protected void renderWidget() {
            if (dragging) {
                if (GLFW.glfwGetMouseButton(UIManager.get().getWindow(), 0) != GLFW.GLFW_PRESS) dragging = false;
                else set(mouse()[0]);
            }
            boolean hot = hovered || dragging;
            float[] bg = hot ? Theme.HOVER : Theme.PANEL;
            GLUIRenderer.drawPanel(x, y, width, height, bg[0], bg[1], bg[2], 1f);
            float kw = 10, kx = x + 2 + (width - 4 - kw) * value;
            GLUIRenderer.drawRect(x + 2, y + 2, Math.max(0, kx - x - 2 + kw / 2), height - 4, Theme.SELECTED[0], Theme.SELECTED[1], Theme.SELECTED[2], 1f);
            GLUIRenderer.drawRect(kx, y + 3, kw, height - 6, Theme.BLUE[0], Theme.BLUE[1], Theme.BLUE[2], hot ? 1f : 0.85f);
            float[] border = hot ? Theme.BLUE : Theme.BORDER;
            GLUIRenderer.drawBorder(x, y, width, height, 1f, border[0], border[1], border[2], 1f);
            centered(format.label(value), x + width / 2f, baseline(y, height), TEXT);
        }
        private void set(float mx) {
            float v = Math.max(0f, Math.min(1f, (mx - x - 2 - 8) / (width - 4 - 16)));
            if (v != value) { value = v; onChange.accept(v); }
        }
        @Override public boolean onClick(float mx, float my, int button) { if (button == 0) { dragging = true; set(mx); return true; } return false; }
    }

    /** Text field that shows asterisks. Used by the account screen for the password. */
    public static final class PasswordField extends TextField {
        PasswordField(float x, float y, float w, float h, String placeholder) { super(x, y, w, h, placeholder); }
        @Override protected void renderWidget() {
            String real = getText();
            StringBuilder mask = new StringBuilder();
            for (int i = 0; i < real.length(); i++) mask.append('*');
            super.setText(mask.toString());
            super.renderWidget();
            super.setText(real);
        }
    }
}
