package com.happyuky7.openvoxelmoding.loader.crafting;

import com.happyuky7.openvoxelmoding.loader.Lang;
import com.happyuky7.openvoxelmoding.loader.core.Settings;
import com.happyuky7.openvoxelmoding.loader.item.InventoryScreen;
import com.happyuky7.openvoxelmoding.loader.item.ItemIcons;
import com.happyuky7.openvoxelmoding.loader.item.NativeInventory;
import com.happyuky7.openvoxelmoding.loader.net.Net;
import com.happyuky7.openvoxelmoding.loader.ui.BuiltinUI;
import com.happyuky7.openvoxelmoding.loader.ui.DebugInput;
import com.happyuky7.openvoxelmoding.loader.ui.Keybinds;
import com.happyuky7.openvoxelmoding.loader.ui.Mc;
import net.openvoxel.engine.VoxelEngine;
import net.openvoxel.engine.entity.PlayerEntity;
import net.openvoxel.engine.gui.GUI;
import net.openvoxel.engine.item.Inventory;
import net.openvoxel.engine.item.ItemStack;
import net.openvoxel.engine.item.Material;
import net.openvoxel.engine.ui.GLUIRenderer;
import net.openvoxel.engine.ui.Theme;
import net.openvoxel.engine.ui.UIManager;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The crafting screen: recipe cards instead of a grid. A category column on the left, a search box, and cards
 * that show the result, every ingredient with have/need counts and three buttons (1, x5, all). Recipes the player
 * can make come first; the others are dimmed and say what is missing; recipes that need a crafting table say so
 * when the screen was not opened at one. Crafts go to a short queue ({@link ServerCrafting#enqueue}) that sends
 * one {@code /mlcraft} per item with a progress bar, so the server checks every single craft.
 *
 * <p>With protocol feature {@code craft.v2} only discovered recipes are listed (the server reports them with
 * {@code ML:known}); creative players and older servers see every recipe.
 */
public final class CraftingScreen extends GUI implements DebugInput.Targets {
    static final String[] CATEGORIES = {"all", "blocks", "tools", "combat", "food", "materials", "mods"};
    static final float PAD = 16, SIDE = 150, CARD_H = 86, CARD_GAP = 8, HEADER = 52, FOOTER = 58;

    final VoxelEngine engine;
    final int grid;
    int width, height, scroll;
    float px, py, pw, ph;
    private static int category;
    private final StringBuilder search = new StringBuilder();
    private boolean searchFocused;
    private List<ServerCrafting.Recipe> shown = new ArrayList<>();
    private int hiddenUnknown;
    private long lastRefresh, lastKnownAsk;

    public CraftingScreen(VoxelEngine engine, int grid) { this.engine = engine; this.grid = grid; }

    // ---- data ---------------------------------------------------------------------------

    static String categoryOf(ServerCrafting.Recipe r) {
        Material m = ServerCrafting.resultMaterial(r);
        return m == null ? "materials" : InventoryScreen.categoryOf(m);
    }

    static boolean fromMod(ServerCrafting.Recipe r) {
        Material m = ServerCrafting.resultMaterial(r);
        return m != null && InventoryScreen.isModContent(m);
    }

    boolean listed(ServerCrafting.Recipe r) {
        return Settings.isCreative() || !Net.has("craft.v2") || ServerCrafting.isKnown(r.id);
    }

    boolean needsTable(ServerCrafting.Recipe r) { return r.grid > grid; }

    void refresh() {
        String q = search.toString().trim().toLowerCase(Locale.ROOT);
        List<ServerCrafting.Recipe> ok = new ArrayList<>(), table = new ArrayList<>(), missing = new ArrayList<>();
        int unknown = 0;
        for (ServerCrafting.Recipe r : ServerCrafting.recipes()) {
            if (!listed(r)) { unknown++; continue; }
            String c = CATEGORIES[category];
            if (c.equals("mods")) { if (!fromMod(r)) continue; }
            else if (!c.equals("all") && !c.equals(categoryOf(r))) continue;
            if (!q.isEmpty() && !ServerCrafting.label(r.result).toLowerCase(Locale.ROOT).contains(q) && !r.id.toLowerCase(Locale.ROOT).contains(q)) continue;
            if (needsTable(r)) table.add(r);
            else (ServerCrafting.craftable(r) > 0 ? ok : missing).add(r);
        }
        ok.addAll(missing);
        ok.addAll(table);
        shown = ok;
        hiddenUnknown = unknown;
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
    }

    // ---- layout -------------------------------------------------------------------------

    void relayout() {
        pw = Math.min(width - 40, 940);
        ph = Math.min(height - 40, 600);
        px = (width - pw) / 2f;
        py = (height - ph) / 2f;
    }

    float cardsX() { return px + PAD + SIDE + 14; }
    float cardsY() { return py + HEADER + 10; }
    float cardsW() { return px + pw - PAD - cardsX(); }
    float cardsH() { return py + ph - FOOTER - cardsY(); }
    int cols() { return cardsW() > 560 ? 2 : 1; }
    float cardW() { return (cardsW() - 10 - (cols() - 1) * CARD_GAP) / cols(); }
    int rowsVisible() { return Math.max(1, (int) ((cardsH() + CARD_GAP) / (CARD_H + CARD_GAP))); }
    int maxScroll() { return Math.max(0, (shown.size() + cols() - 1) / cols() - rowsVisible()); }

    float[] cardRect(int i) {
        int row = i / cols() - scroll, col = i % cols();
        if (row < 0 || row >= rowsVisible()) return null;
        return new float[]{cardsX() + col * (cardW() + CARD_GAP), cardsY() + row * (CARD_H + CARD_GAP), cardW(), CARD_H};
    }

    /** Button k (0: 1, 1: x5, 2: all) of a card. */
    float[] buttonRect(float[] c, int k) {
        float bw = 44, bh = 24;
        return new float[]{c[0] + c[2] - 10 - (3 - k) * (bw + 4) + 4, c[1] + 10, bw, bh};
    }

    float[] categoryRect(int i) { return new float[]{px + PAD, cardsY() + i * 36, SIDE, 30}; }
    float[] searchRect() { return new float[]{px + pw - PAD - 240, py + 12, 240, 28}; }

    @Override public float[] debugTarget(String kind, int n) {
        if (kind.equals("card") || kind.equals("btn")) {
            int card = kind.equals("card") ? n : n / 3;
            float[] c = card < shown.size() ? cardRect(card) : null;
            if (c == null) return null;
            if (kind.equals("card")) return new float[]{c[0] + 30, c[1] + c[3] / 2};
            float[] b = buttonRect(c, n % 3);
            return new float[]{b[0] + b[2] / 2, b[1] + b[3] / 2};
        }
        if (kind.equals("search")) { float[] r = searchRect(); return new float[]{r[0] + r[2] / 2, r[1] + r[3] / 2}; }
        if (kind.equals("cat")) { float[] r = categoryRect(n); return new float[]{r[0] + r[2] / 2, r[1] + r[3] / 2}; }
        return null;
    }

    // ---- lifecycle ----------------------------------------------------------------------

    @Override public void onOpen() {
        int[] s = Mc.windowSize(); width = s[0]; height = s[1];
        if (engine.getCamera() != null && engine.getCamera().getInputHandler() != null) engine.getCamera().getInputHandler().paused = true;
        relayout();
        askKnown();
        refresh();
    }

    private void askKnown() {
        if (!Net.has("craft.v2")) return;
        lastKnownAsk = System.nanoTime();
        NativeInventory.command("/mlknown");
    }

    @Override public void onTick(long ticks) {
        int[] s = Mc.windowSize();
        if (s[0] != width || s[1] != height) { width = s[0]; height = s[1]; relayout(); }
        long now = System.nanoTime();
        if (now - lastRefresh > 250_000_000L) { lastRefresh = now; refresh(); }
        if (now - lastKnownAsk > 3_000_000_000L) askKnown();   // new ingredients picked up while open
    }

    // ---- drawing ------------------------------------------------------------------------

    @Override public void render() {
        relayout();
        GLUIRenderer.setup2DRendering(width, height);
        try {
            float[] o = Theme.OVERLAY;
            GLUIRenderer.drawPanel(0, 0, width, height, o[0], o[1], o[2], o[3]);
            Mc.window(px, py, pw, ph);
            float[] mouse = Mc.mouse();
            List<String> tip = null;
            // header: title, station, search
            Mc.text(Lang.t("container.crafting"), px + PAD, py + 32, 1.1f, Mc.TEXT);
            float tx = px + PAD + GLUIRenderer.getTextWidth(Lang.t("container.crafting")) * 1.1f + 18;
            boolean table = grid >= 3;
            float[] dot = table ? Theme.GREEN : Theme.TEXT_DIM;
            GLUIRenderer.drawRect(tx, py + 22, 8, 8, dot[0], dot[1], dot[2], 1f);
            Mc.text(Lang.t(table ? "craft.station.table" : "craft.station.hand"), tx + 14, py + 31, 0.85f, table ? Theme.GREEN : Mc.TEXT_DIM);
            float[] s = searchRect();
            float[] bg = searchFocused ? Theme.SUNKEN : Theme.BG;
            GLUIRenderer.drawPanel(s[0], s[1], s[2], s[3], bg[0], bg[1], bg[2], 1f);
            float[] sb = searchFocused ? Theme.BLUE : Theme.BORDER;
            GLUIRenderer.drawBorder(s[0], s[1], s[2], s[3], 1f, sb[0], sb[1], sb[2], 1f);
            boolean blink = searchFocused && (System.nanoTime() / 500_000_000L) % 2 == 0;
            if (search.length() == 0 && !searchFocused) Mc.text(Lang.t("craft.search"), s[0] + 8, s[1] + 19, Mc.TEXT_DIM);
            else Mc.text(search + (blink ? "_" : ""), s[0] + 8, s[1] + 19, Mc.TEXT);
            GLUIRenderer.drawRect(px + PAD, py + HEADER, pw - PAD * 2, 1, Theme.BORDER[0], Theme.BORDER[1], Theme.BORDER[2], 1f);

            // categories
            for (int i = 0; i < CATEGORIES.length; i++) {
                float[] r = categoryRect(i);
                boolean over = GLUIRenderer.isPointInRect(mouse[0], mouse[1], r[0], r[1], r[2], r[3]);
                Mc.tab(r[0], r[1], r[2], r[3], "", over, i == category);
                Mc.text(Lang.t("inventory.tab." + CATEGORIES[i]), r[0] + 10, r[1] + 20, 0.9f, i == category || over ? Mc.TEXT : Mc.TEXT_DIM);
            }

            // cards
            for (int i = 0; i < shown.size(); i++) {
                float[] c = cardRect(i);
                if (c == null) continue;
                List<String> t = drawCard(shown.get(i), c, mouse);
                if (t != null) tip = t;
            }
            if (shown.isEmpty())
                Mc.text(Lang.t(ServerCrafting.recipes().isEmpty() ? "craft.empty" : "inventory.nothing"), cardsX() + 8, cardsY() + 24, Mc.TEXT_DIM);
            // scrollbar
            int max = maxScroll();
            if (max > 0) {
                float sx = cardsX() + cardsW() - 6, sy = cardsY(), sh = cardsH();
                GLUIRenderer.drawRect(sx, sy, 6, sh, Theme.SUNKEN[0], Theme.SUNKEN[1], Theme.SUNKEN[2], 1f);
                float knob = Math.max(24, sh * rowsVisible() / (float) (rowsVisible() + max));
                GLUIRenderer.drawRect(sx, sy + (sh - knob) * scroll / (float) max, 6, knob, Theme.BLUE[0], Theme.BLUE[1], Theme.BLUE[2], 0.9f);
            }

            drawFooter();
            if (tip != null) Mc.tooltip(tip, mouse[0], mouse[1], width);
        } finally { GLUIRenderer.restore3DRendering(); }
    }

    private List<String> drawCard(ServerCrafting.Recipe r, float[] c, float[] mouse) {
        boolean over = GLUIRenderer.isPointInRect(mouse[0], mouse[1], c[0], c[1], c[2], c[3]);
        boolean table = needsTable(r);
        int can = table ? 0 : ServerCrafting.craftable(r);
        float[] bg = over ? Theme.HOVER : Theme.SUNKEN;
        GLUIRenderer.drawPanel(c[0], c[1], c[2], c[3], bg[0], bg[1], bg[2], 1f);
        float[] edge = can > 0 ? (over ? Theme.BLUE : Theme.BORDER) : Theme.BORDER;
        GLUIRenderer.drawBorder(c[0], c[1], c[2], c[3], 1f, edge[0], edge[1], edge[2], 1f);
        if (can > 0) GLUIRenderer.drawRect(c[0], c[1], 3, c[3], Theme.GREEN[0], Theme.GREEN[1], Theme.GREEN[2], 1f);
        // result
        float rs = 50, rx = c[0] + 12, ry = c[1] + (c[3] - rs) / 2;
        Mc.slot(rx, ry, rs, false);
        Material result = ServerCrafting.resultMaterial(r);
        if (result != null) {
            float icon = rs * 0.66f;
            ItemIcons.draw(new ItemStack(result, 1), rx + (rs - icon) / 2, ry + (rs - icon) / 2, icon);
            if (r.count > 1) { String n = "x" + r.count; Mc.text(n, rx + rs - 4 - GLUIRenderer.getTextWidth(n) * 0.8f, ry + rs - 5, 0.8f, Mc.TEXT); }
        }
        float tx = rx + rs + 12;
        Mc.text(ServerCrafting.label(r.result), tx, c[1] + 26, can > 0 ? Mc.TEXT : Mc.TEXT_DIM);
        // ingredients: icon + have/need
        PlayerEntity p = NativeInventory.player();
        Inventory inv = p == null ? null : p.inventory();
        float ix = tx, iy = c[1] + 44;
        List<String> missing = new ArrayList<>();
        List<String> tip = null;
        for (Map.Entry<String, Integer> e : r.ingredients.entrySet()) {
            int have = inv == null ? 0 : ServerCrafting.count(inv, e.getKey());
            int need = e.getValue();
            if (have < need) missing.add((need - have) + " " + ServerCrafting.label(e.getKey()));
            Material m = Material.byName(e.getKey());
            String txt = have + "/" + need;
            float w = 30 + GLUIRenderer.getTextWidth(txt) * 0.8f + 12;
            if (ix + w > c[0] + c[2] - 8) break;
            if (m != null) ItemIcons.draw(new ItemStack(m, 1), ix + 2, iy + 2, 18);
            Mc.text(txt, ix + 30, iy + 16, 0.8f, have >= need ? Theme.GREEN : Theme.RED);
            if (GLUIRenderer.isPointInRect(mouse[0], mouse[1], ix, iy, 22, 22)) tip = java.util.Collections.singletonList(ServerCrafting.label(e.getKey()));
            ix += w;
        }
        float ly = c[1] + c[3] - 10;
        if (table) Mc.text(Lang.t("craft.needs_table"), tx, ly, 0.8f, Mc.TEXT_DIM);
        else if (can <= 0 && !missing.isEmpty()) Mc.text(Lang.t("craft.missing", String.join(", ", missing)), tx, ly, 0.8f, Theme.RED);
        else if (can > 0) Mc.text(Lang.t("craft.can", can), tx, ly, 0.8f, Mc.TEXT_DIM);
        // buttons
        String[] labels = {"1", "x5", Lang.t("craft.all")};
        for (int k = 0; k < 3; k++) {
            float[] b = buttonRect(c, k);
            boolean enabled = can > 0 && (k != 1 || can >= 2);
            Mc.button(b[0], b[1], b[2], b[3], labels[k], enabled && GLUIRenderer.isPointInRect(mouse[0], mouse[1], b[0], b[1], b[2], b[3]), enabled);
        }
        if (can <= 0) GLUIRenderer.drawRect(c[0] + 1, c[1] + 1, c[2] - 2, c[3] - 2, Theme.BG[0], Theme.BG[1], Theme.BG[2], 0.35f);
        return tip;
    }

    private void drawFooter() {
        float fy = py + ph - FOOTER + 8;
        GLUIRenderer.drawRect(px + PAD, fy - 8, pw - PAD * 2, 1, Theme.BORDER[0], Theme.BORDER[1], Theme.BORDER[2], 1f);
        Mc.text(Lang.t("craft.queue"), px + PAD, fy + 18, 0.9f, Mc.TEXT_DIM);
        float qx = px + PAD + 70;
        List<ServerCrafting.QueueEntry> queue = ServerCrafting.queue();
        if (queue.isEmpty()) Mc.text(Lang.t("craft.queue.empty"), qx, fy + 18, 0.8f, Mc.TEXT_DIM);
        for (int i = 0; i < queue.size(); i++) {
            ServerCrafting.QueueEntry q = queue.get(i);
            Mc.slot(qx, fy, 30, i == 0);
            Material m = ServerCrafting.resultMaterial(q.recipe);
            if (m != null) ItemIcons.draw(new ItemStack(m, 1), qx + 5, fy + 5, 20);
            Mc.text("x" + q.left, qx + 34, fy + 20, 0.8f, Mc.TEXT);
            if (i == 0) {
                float prog = ServerCrafting.progress();
                GLUIRenderer.drawRect(qx, fy + 33, 60, 4, Theme.SUNKEN[0], Theme.SUNKEN[1], Theme.SUNKEN[2], 1f);
                GLUIRenderer.drawRect(qx, fy + 33, 60 * prog, 4, Theme.GREEN[0], Theme.GREEN[1], Theme.GREEN[2], 1f);
            }
            qx += 76;
        }
        String right = hiddenUnknown > 0 ? Lang.t("craft.undiscovered", hiddenUnknown) : Lang.t("craft.hint");
        Mc.text(right, px + pw - PAD - GLUIRenderer.getTextWidth(right) * 0.8f, fy + 42, 0.8f, Mc.TEXT_DIM);
    }

    // ---- input --------------------------------------------------------------------------

    static boolean shift() {
        long w = UIManager.get().getWindow();
        return DebugInput.shift || GLFW.glfwGetKey(w, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS || GLFW.glfwGetKey(w, GLFW.GLFW_KEY_RIGHT_SHIFT) == GLFW.GLFW_PRESS;
    }

    @Override public void onMouseClick(int mx, int my, int button) {
        float[] s = searchRect();
        if (GLUIRenderer.isPointInRect(mx, my, s[0], s[1], s[2], s[3])) { searchFocused = true; if (button == 1) search.setLength(0); refresh(); return; }
        searchFocused = false;
        for (int i = 0; i < CATEGORIES.length; i++) {
            float[] r = categoryRect(i);
            if (GLUIRenderer.isPointInRect(mx, my, r[0], r[1], r[2], r[3])) { category = i; scroll = 0; BuiltinUI.sound().play("click"); refresh(); return; }
        }
        for (int i = 0; i < shown.size(); i++) {
            float[] c = cardRect(i);
            if (c == null || !GLUIRenderer.isPointInRect(mx, my, c[0], c[1], c[2], c[3])) continue;
            ServerCrafting.Recipe r = shown.get(i);
            int can = needsTable(r) ? 0 : ServerCrafting.craftable(r);
            BuiltinUI.sound().play("click");
            if (can <= 0) return;
            int times = shift() ? can : button == 1 ? Math.min(can, 5) : 1;
            for (int k = 0; k < 3; k++) {
                float[] b = buttonRect(c, k);
                if (GLUIRenderer.isPointInRect(mx, my, b[0], b[1], b[2], b[3])) times = k == 0 ? 1 : k == 1 ? Math.min(can, 5) : can;
            }
            ServerCrafting.enqueue(r, times);
            return;
        }
    }

    @Override public void onScroll(int mx, int my, double dy) {
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.signum(dy)));
    }

    @Override public void onCharTyped(int codepoint) {
        if (!searchFocused || codepoint < 32 || search.length() >= 40) return;
        search.appendCodePoint(codepoint);
        scroll = 0;
        refresh();
    }

    @Override public void onKeyPress(int key) {
        if (searchFocused) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER) { searchFocused = false; return; }
            if (key == GLFW.GLFW_KEY_BACKSPACE && search.length() > 0) { search.setLength(search.length() - 1); scroll = 0; refresh(); }
            return;
        }
        if (key == Keybinds.key("inventory") || key == Keybinds.key("craft") || key == GLFW.GLFW_KEY_ESCAPE) UIManager.get().closeTopGUI();
    }

    @Override public void onClose() {
        if (engine.getCamera() != null && engine.getCamera().getInputHandler() != null && !UIManager.get().hasActiveGUIs()) engine.getCamera().getInputHandler().paused = false;
    }
}
