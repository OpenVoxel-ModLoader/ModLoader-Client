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

    public static synchronized void clear() { RECIPES.clear(); pendingOpen = 0; QUEUE.clear(); KNOWN.clear(); }

    private static boolean craftKeyWasDown;

    /** Every frame on the main thread: opens requested screens and handles the craft key. */
    public static void tick(VoxelEngine engine) {
        int open = pendingOpen;
        if (open != 0) { pendingOpen = 0; openScreen(engine, open); }
        tickQueue();
        long window = UIManager.get().getWindow();
        boolean down = window != 0 && Keybinds.down(window, "craft");
        boolean edge = down && !craftKeyWasDown;
        craftKeyWasDown = down;
        if (edge && engine.isWorldActive() && !UIManager.get().hasActiveGUIs() && !ChatHud.isInputOpen()) openScreen(engine, 2);
    }

    public static void openScreen(VoxelEngine engine, int grid) {
        if (engine == null || !engine.isWorldActive()) return;
        if (!com.happyuky7.openvoxelmoding.loader.net.Net.managed) { ChatHud.addLine(Lang.t("craft.no_server")); return; }
        UIManager.get().openGUI(new CraftingScreen(engine, grid));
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

    // ---- Shared with the inventory screen ----------------------------------------------

    /** How many times {@code r} can be crafted from the player's native inventory right now. */
    public static int timesCraftable(Recipe r) { return craftable(r); }

    /** Icon of the recipe result (count = recipe output), or null for unknown materials. */
    public static Items.Stack resultIcon(Recipe r) { return icon(r.result, r.count); }

    /** Native material of the recipe result, or null. */
    public static Material resultMaterial(Recipe r) { return Material.byName(r.result); }

    /** Tooltip lines: result, then every ingredient with the amount the player has (colour codes). */
    public static List<String> describe(Recipe r, int grid) {
        List<String> lines = new ArrayList<>();
        lines.add(label(r.result) + (r.count > 1 ? " x" + r.count : ""));
        PlayerEntity p = NativeInventory.player();
        Inventory inv = p == null ? null : p.inventory();
        for (Map.Entry<String, Integer> e : r.ingredients.entrySet()) {
            int have = inv == null ? 0 : count(inv, e.getKey());
            lines.add((have >= e.getValue() ? "&a" : "&c") + e.getValue() + "x " + label(e.getKey()) + " &7(" + have + ")");
        }
        if (r.grid == 3 && grid < 3) lines.add(Lang.t("craft.needs_table"));
        return lines;
    }

    /** Asks the server to craft {@code r} {@code times} times (it checks and moves the items). */
    public static void craft(Recipe r, int times) {
        if (r == null || times <= 0) return;
        NativeInventory.command("/mlcraft " + r.id + " " + times);
    }

    // ---- Discovery (protocol feature craft.v2) -------------------------------------------

    private static final java.util.Set<String> KNOWN = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** {@code ML:known clear} / {@code ML:known <id>,<id>...} (append). */
    public static void onKnown(String arg) {
        String a = arg.trim();
        if (a.equals("clear")) { KNOWN.clear(); return; }
        for (String id : a.split(",")) if (!id.isEmpty()) KNOWN.add(id);
    }

    public static boolean isKnown(String id) { return KNOWN.contains(id); }

    // ---- Queue -------------------------------------------------------------------------

    /** One queued craft: {@code left} more times. */
    public static final class QueueEntry {
        public final Recipe recipe; public int left;
        QueueEntry(Recipe recipe, int left) { this.recipe = recipe; this.left = left; }
    }

    /** Time per crafted item, and the most entries waiting at once. */
    static final long CRAFT_NS = 180_000_000L;
    static final int MAX_QUEUE = 6;
    private static final List<QueueEntry> QUEUE = new ArrayList<>();
    private static long stepStart;

    public static synchronized List<QueueEntry> queue() { return new ArrayList<>(QUEUE); }

    /** Adds {@code times} crafts of {@code r} (merged with the last entry when it is the same recipe). */
    public static synchronized void enqueue(Recipe r, int times) {
        if (r == null || times <= 0) return;
        QueueEntry last = QUEUE.isEmpty() ? null : QUEUE.get(QUEUE.size() - 1);
        if (last != null && last.recipe.id.equals(r.id)) { last.left += times; return; }
        if (QUEUE.size() >= MAX_QUEUE) return;
        if (QUEUE.isEmpty()) stepStart = System.nanoTime();
        QUEUE.add(new QueueEntry(r, times));
    }

    /** 0..1 progress of the item being crafted. */
    public static synchronized float progress() {
        if (QUEUE.isEmpty()) return 0f;
        return Math.min(1f, (System.nanoTime() - stepStart) / (float) CRAFT_NS);
    }

    /** Main thread: one {@code /mlcraft <id> 1} per step; an entry whose ingredients ran out is dropped. */
    static synchronized void tickQueue() {
        if (QUEUE.isEmpty()) return;
        long now = System.nanoTime();
        if (now - stepStart < CRAFT_NS) return;
        stepStart = now;
        QueueEntry head = QUEUE.get(0);
        if (craftable(head.recipe) <= 0) { QUEUE.remove(0); return; }
        craft(head.recipe, 1);
        if (--head.left <= 0) QUEUE.remove(0);
    }
}
