package com.happyuky7.openvoxelmoding.loader.crafting;

import com.happyuky7.openvoxelmoding.loader.Lang;
import com.happyuky7.openvoxelmoding.loader.item.Items;
import com.happyuky7.openvoxelmoding.loader.item.NativeInventory;
import com.happyuky7.openvoxelmoding.loader.ui.BuiltinUI;

import com.happyuky7.openvoxelmoding.loader.ui.Keybinds;
import com.happyuky7.openvoxelmoding.loader.ui.Mc;

import net.openvoxel.engine.VoxelEngine;
import net.openvoxel.engine.entity.PlayerEntity;
import net.openvoxel.engine.gui.GUI;
import net.openvoxel.engine.item.Inventory;
import net.openvoxel.engine.ui.ChatHud;
import net.openvoxel.engine.item.ItemStack;
import net.openvoxel.engine.item.Material;
import net.openvoxel.engine.ui.GLUIRenderer;
import net.openvoxel.engine.ui.UIManager;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Crafting against the server (ModLoader server mod). The server sends its recipe list
 * ({@code ML:recipes clear} / {@code ML:recipes <entries>}); this screen shows the recipes, counts the
 * ingredients in the player's native inventory and asks the server to craft with {@code /mlcraft <id> [times]}.
 * The server checks and moves the items, so nothing here writes to the inventory.
 *
 * <p>Opened with the craft key (2x2 recipes, anywhere) or by the server ({@code ML:openui crafting3}) after a
 * right click on a crafting table (all recipes).
 */
public final class ServerCrafting {
    private ServerCrafting() {}

    /** One recipe as the server sent it. */
    public static final class Recipe {
        public final String id, result; public final int count, grid;
        public final Map<String, Integer> ingredients;
        Recipe(String id, String result, int count, int grid, Map<String, Integer> ingredients) {
            this.id = id; this.result = result; this.count = count; this.grid = grid; this.ingredients = ingredients;
        }
    }

    private static final List<Recipe> RECIPES = new ArrayList<>();
    private static volatile int pendingOpen;     // 0 none, 2 or 3: open on the main thread

    public static synchronized List<Recipe> recipes() { return new ArrayList<>(RECIPES); }

    /** {@code ML:recipes clear} or {@code ML:recipes <id>\t<result>\t<count>\t<grid>\t<mat>*<n>,...} joined by \u0002. */
    public static synchronized void onRecipes(String arg) {
        if (arg.trim().equals("clear")) { RECIPES.clear(); return; }
        for (String e : arg.split("\u0002")) {
            String[] f = e.split("\t", -1);
            if (f.length < 5) continue;
            try {
                Map<String, Integer> ing = new LinkedHashMap<>();
                for (String part : f[4].split(",")) {
                    int star = part.lastIndexOf('*');
                    if (star > 0) ing.put(part.substring(0, star), Integer.parseInt(part.substring(star + 1)));
                }
                RECIPES.add(new Recipe(f[0], f[1], Integer.parseInt(f[2]), Integer.parseInt(f[3]), ing));
            } catch (NumberFormatException ignored) { }
        }
    }

    /** {@code ML:openui crafting3 <x> <y> <z>}. */
    public static void onOpenUi(String arg) {
        if (arg.startsWith("crafting3")) pendingOpen = 3;
        else if (arg.startsWith("crafting2")) pendingOpen = 2;
    }

    public static synchronized void clear() { RECIPES.clear(); pendingOpen = 0; }

    private static boolean craftKeyWasDown;

    /** Every frame on the main thread: opens requested screens and handles the craft key. */
    public static void tick(VoxelEngine engine) {
        int open = pendingOpen;
        if (open != 0) { pendingOpen = 0; openScreen(engine, open); }
        long window = UIManager.get().getWindow();
        boolean down = window != 0 && Keybinds.down(window, "craft");
        boolean edge = down && !craftKeyWasDown;
        craftKeyWasDown = down;
        if (edge && engine.isWorldActive() && !UIManager.get().hasActiveGUIs() && !ChatHud.isInputOpen()) openScreen(engine, 2);
    }

    public static void openScreen(VoxelEngine engine, int grid) {
        if (engine == null || !engine.isWorldActive()) return;
        if (!com.happyuky7.openvoxelmoding.loader.net.Net.managed) { ChatHud.addLine(Lang.t("craft.no_server")); return; }
        UIManager.get().openGUI(new Screen(engine, grid));
    }

    // ---- Inventory counts --------------------------------------------------------------

    /** Native material name as the server writes it ({@code block:stone}, {@code oak_planks}). */
    static boolean matches(Material m, String name) {
        if (m == null) return false;
        String n = m.itemName();
        if (n.equals(name)) return true;
        if (m.isBlockItem()) return false;
        int colon = n.lastIndexOf(':');
        return colon >= 0 && n.substring(colon + 1).equals(name);
    }

    static int count(Inventory inv, String name) {
        int total = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.get(i);
            if (s != null && matches(s.material(), name)) total += s.count();
        }
        return total;
    }

    /** How many times the player can craft {@code r} right now (0 = missing ingredients). */
    static int craftable(Recipe r) {
        PlayerEntity p = NativeInventory.player();
        Inventory inv = p == null ? null : p.inventory();
        if (inv == null) return 0;
        int can = 64;
        for (Map.Entry<String, Integer> e : r.ingredients.entrySet()) can = Math.min(can, count(inv, e.getKey()) / Math.max(1, e.getValue()));
        return can;
    }

    static Items.Stack icon(String name, int count) {
        Material m = Material.byName(name);
        return m == null ? null : NativeInventory.view(new ItemStack(m, Math.max(1, count)));
    }

    static String label(String name) {
        Items.Stack s = icon(name, 1);
        if (s != null) return s.name();
        String n = name.startsWith("block:") ? name.substring(6) : name;
        return n.replace('_', ' ');
    }

    // ---- Screen ------------------------------------------------------------------------

    static final class Screen extends GUI {
        static final float SLOT = 40, GAP = 4; static final int COLS = 9;
        final VoxelEngine engine; final int grid;
        int width, height, scroll; float px, py, pw, ph;
        List<Recipe> shown = new ArrayList<>();
        long lastRefresh;

        Screen(VoxelEngine engine, int grid) { this.engine = engine; this.grid = grid; }

        int rowsVisible() { return 6; }

        void refresh() {
            List<Recipe> ok = new ArrayList<>(), missing = new ArrayList<>();
            for (Recipe r : recipes()) {
                if (r.grid > grid) continue;
                (craftable(r) > 0 ? ok : missing).add(r);
            }
            ok.addAll(missing);
            shown = ok;
            int maxScroll = Math.max(0, (shown.size() + COLS - 1) / COLS - rowsVisible());
            scroll = Math.max(0, Math.min(scroll, maxScroll));
        }

        void relayout() {
            pw = COLS * (SLOT + GAP) - GAP + 32;
            ph = 44 + rowsVisible() * (SLOT + GAP) + 40;
            px = (width - pw) / 2f; py = (height - ph) / 2f;
        }

        @Override public void onOpen() {
            int[] s = Mc.windowSize(); width = s[0]; height = s[1];
            if (engine.getCamera() != null && engine.getCamera().getInputHandler() != null) engine.getCamera().getInputHandler().paused = true;
            relayout(); refresh();
        }

        @Override public void onTick(long ticks) {
            int[] s = Mc.windowSize();
            if (s[0] != width || s[1] != height) { width = s[0]; height = s[1]; relayout(); }
            long now = System.nanoTime();
            if (now - lastRefresh > 250_000_000L) { lastRefresh = now; refresh(); }   // inventory changes come from the server
        }

        float cellX(int i) { return px + 16 + (i % COLS) * (SLOT + GAP); }
        float cellY(int i) { return py + 44 + (i / COLS - scroll) * (SLOT + GAP); }
        boolean visible(int i) { int row = i / COLS - scroll; return row >= 0 && row < rowsVisible(); }

        int hit(float mx, float my) {
            for (int i = 0; i < shown.size(); i++)
                if (visible(i) && GLUIRenderer.isPointInRect(mx, my, cellX(i), cellY(i), SLOT, SLOT)) return i;
            return -1;
        }

        @Override public void render() {
            GLUIRenderer.setup2DRendering(width, height);
            try {
                GLUIRenderer.drawPanel(0, 0, width, height, 0, 0, 0, 0.6f);
                Mc.window(px, py, pw, ph);
                float[] d = Mc.TEXT_DARK;
                GLUIRenderer.drawText(Lang.t(grid == 3 ? "container.crafting" : "craft.title"), px + 16, py + 26, d[0], d[1], d[2], 1f);
                float[] mouse = Mc.mouse();
                int hover = hit(mouse[0], mouse[1]);
                for (int i = 0; i < shown.size(); i++) {
                    if (!visible(i)) continue;
                    Recipe r = shown.get(i);
                    float x = cellX(i), y = cellY(i);
                    boolean can = craftable(r) > 0;
                    Mc.slot(x, y, SLOT, i == hover);
                    Items.Stack s = icon(r.result, r.count);
                    if (s != null) s.drawIcon(x + SLOT / 2, y + SLOT / 2, SLOT * 0.62f);
                    if (!can) GLUIRenderer.drawRect(x + 2, y + 2, SLOT - 4, SLOT - 4, 0.15f, 0.05f, 0.05f, 0.55f);
                    if (r.grid == 3) GLUIRenderer.drawRect(x + SLOT - 8, y + 3, 5, 5, 0.95f, 0.8f, 0.3f, 1);
                }
                if (shown.isEmpty()) Mc.text(Lang.t("craft.empty"), px + 16, py + 70, Mc.TEXT_DARK);
                Mc.text(Lang.t("craft.hint"), px + 16, py + ph - 14, Mc.TEXT_DARK);
                if (hover >= 0) tooltip(shown.get(hover), mouse[0], mouse[1]);
            } finally { GLUIRenderer.restore3DRendering(); }
        }

        void tooltip(Recipe r, float mx, float my) {
            List<String> lines = new ArrayList<>();
            lines.add(label(r.result) + (r.count > 1 ? " x" + r.count : ""));
            PlayerEntity p = NativeInventory.player();
            Inventory inv = p == null ? null : p.inventory();
            for (Map.Entry<String, Integer> e : r.ingredients.entrySet()) {
                int have = inv == null ? 0 : count(inv, e.getKey());
                lines.add((have >= e.getValue() ? "&a" : "&c") + e.getValue() + "x " + label(e.getKey()) + " &7(" + have + ")");
            }
            if (r.grid == 3 && grid < 3) lines.add(Lang.t("craft.needs_table"));
            float tw = 0;
            for (String l : lines) tw = Math.max(tw, GLUIRenderer.getTextWidth(l));
            tw += 10;
            float th = 8 + lines.size() * 20;
            float x = Math.min(mx + 12, width - tw - 4), y = Math.max(4, my - th - 4);
            GLUIRenderer.drawPanel(x, y, tw, th, 0.06f, 0.0f, 0.06f, 0.92f);
            GLUIRenderer.drawBorder(x, y, tw, th, 1, 0.3f, 0.1f, 0.5f, 1);
            for (int i = 0; i < lines.size(); i++) Mc.text(lines.get(i), x + 5, y + 21 + i * 20, i == 0 ? Mc.TEXT : Mc.TEXT_DIM);
        }

        boolean shift() {
            long w = UIManager.get().getWindow();
            return GLFW.glfwGetKey(w, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS || GLFW.glfwGetKey(w, GLFW.GLFW_KEY_RIGHT_SHIFT) == GLFW.GLFW_PRESS;
        }

        @Override public void onMouseClick(int mx, int my, int button) {
            int i = hit(mx, my);
            if (i < 0) return;
            Recipe r = shown.get(i);
            int can = craftable(r);
            if (can <= 0) { BuiltinUI.sound().play("click"); return; }
            int times = shift() ? can : button == 1 ? Math.min(can, 8) : 1;
            NativeInventory.command("/mlcraft " + r.id + " " + times);
            BuiltinUI.sound().play("click");
            lastRefresh = 0;
        }

        @Override public void onScroll(int mx, int my, double dy) {
            scroll -= (int) Math.signum(dy);
            refresh();
        }

        @Override public void onKeyPress(int key) {
            if (key == Keybinds.key("inventory") || key == Keybinds.key("craft") || key == GLFW.GLFW_KEY_ESCAPE) UIManager.get().closeTopGUI();
        }

        @Override public void onClose() {
            if (engine.getCamera() != null && engine.getCamera().getInputHandler() != null && !UIManager.get().hasActiveGUIs()) engine.getCamera().getInputHandler().paused = false;
        }
    }
}
