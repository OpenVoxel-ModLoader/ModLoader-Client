package com.happyuky7.openvoxelmoding.loader.item;

import com.happyuky7.openvoxelmoding.loader.Lang;
import com.happyuky7.openvoxelmoding.loader.core.Settings;
import com.happyuky7.openvoxelmoding.loader.crafting.ServerCrafting;
import com.happyuky7.openvoxelmoding.loader.net.Net;
import com.happyuky7.openvoxelmoding.loader.ui.BuiltinUI;
import com.happyuky7.openvoxelmoding.loader.ui.Keybinds;
import com.happyuky7.openvoxelmoding.loader.ui.Mc;

import net.openvoxel.client.ClientMain;
import net.openvoxel.client.net.ClientInventory;
import net.openvoxel.client.net.NetClient;
import net.openvoxel.engine.VoxelEngine;
import net.openvoxel.engine.entity.PlayerEntity;
import net.openvoxel.engine.gui.GUI;
import net.openvoxel.engine.item.Inventory;
import net.openvoxel.engine.item.ItemStack;
import net.openvoxel.engine.item.Material;
import net.openvoxel.engine.ui.GLUIRenderer;
import net.openvoxel.engine.ui.Theme;
import net.openvoxel.engine.ui.UIManager;
import net.openvoxel.engine.ui.widgets.ItemSlot;
import net.openvoxel.engine.world.block.BlockType;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Player inventory on the game's native, server-owned inventory, drawn in the game's own style.
 *
 * <p><b>Survival:</b> the 40 storage slots, the hotbar (10), the player and the 2x2 crafting recipes the
 * server knows (click crafts). <b>Creative:</b> tabs and a search box over every registered material (game,
 * ModLoader and mod items) above the hotbar; a "survival inventory" tab shows the storage.
 *
 * <p>Every change goes to the server: slot clicks use the game's protocol
 * ({@code NetClient.sendSlotClick(window, slot, mode)}: 0 left, 1 right, 2 shift, 4 drop one, 5 drop stack;
 * slot 65532 drops the cursor stack), creative items come from the ModLoader server mod
 * ({@code /mlpick}), crafting from {@code /mlcraft}. On top of that it adds the usual inventory handling:
 * shift-click quick move, right-click split / place one, drag to spread (left: evenly, right: one each),
 * double-click to collect, number keys to swap with the hotbar, Q / Ctrl+Q to drop the hovered stack, and
 * clicking outside the window drops the cursor stack. Armor (head, chest, legs, feet) lives on the
 * ModLoader server ({@code /mlarmor}, the game's inventory has no armor slots); the client only shows it.
 */
public final class InventoryScreen extends GUI implements com.happyuky7.openvoxelmoding.loader.ui.DebugInput.Targets {
    static final float SLOT = 38, GAP = 4, STEP = SLOT + GAP, PAD = 16;
    static final int COLS = 10, STORAGE = 40, HOTBAR = NativeInventory.HOTBAR_BASE, HOTBAR_SIZE = NativeInventory.HOTBAR_SIZE;
    static final int CURSOR_DROP_SLOT = 65532;
    static final String[] ARMOR_KEYS = {"head", "chest", "legs", "feet"};

    /** Creative tabs; the last one is the survival inventory (storage slots). */
    static final String[] TABS = {"all", "blocks", "tools", "combat", "food", "materials", "mods", "inventory"};
    static final int TAB_INVENTORY = TABS.length - 1;
    static final int PALETTE_ROWS = 5;

    final VoxelEngine engine;
    int width, height;
    float px, py, pw, ph;
    private static int tab;                       // remembered while the game runs
    private int scroll, craftScroll;
    private final StringBuilder search = new StringBuilder();
    private boolean searchFocused;
    private List<Material> palette = new ArrayList<>();
    private String paletteKey = "";
    private List<ServerCrafting.Recipe> recipes = new ArrayList<>();
    private long lastRecipeRefresh;

    // drag to spread
    private int dragButton = -1;
    private final Set<Integer> dragSlots = new LinkedHashSet<>();
    private int dragStartCount;
    // double click to collect
    private int lastClickSlot = -1;
    private long lastClickNs;
    private Material lastPicked;
    private int lastPickedCount;

    private net.openvoxel.engine.ui.widgets.PlayerPreview preview;
    private boolean previewFailed;

    public InventoryScreen(VoxelEngine engine) { this.engine = engine; }

    static boolean creative() { return Settings.isCreative(); }

    // ---- Layout ------------------------------------------------------------------------

    void relayout() {
        pw = PAD * 2 + COLS * STEP - GAP + (creative() ? 14 + 10 + STEP : 0);
        ph = creative()
                ? 86 + PALETTE_ROWS * STEP + 14 + SLOT + 32
                : 40 + 4 * STEP + 30 + 4 * STEP + 10 + SLOT + 32;
        hint = hintLines(pw - PAD * 2);
        ph += 14 * (hint.size() - 1);
        px = (width - pw) / 2f;
        py = Math.max(6, (height - ph) / 2f);
    }

    private List<String> hint = new ArrayList<>();
    private static final float HINT_SCALE = 0.8f;

    /** Key hints wrapped at the separators to the panel width (the font has no middle dot: " | " instead). */
    private List<String> hintLines(float maxWidth) {
        String[] parts = Lang.t(creative() ? "inventory.hint.creative" : "inventory.hint.survival").split("\\s*\u00b7\\s*");
        List<String> lines = new ArrayList<>();
        String line = "";
        for (String part : parts) {
            String next = line.isEmpty() ? part : line + "  |  " + part;
            if (!line.isEmpty() && textWidth(next) * HINT_SCALE > maxWidth) { lines.add(line); line = part; }
            else line = next;
        }
        if (!line.isEmpty()) lines.add(line);
        if (creative() && !Net.has("inv.pick")) lines.add("\u0001" + Lang.t("inventory.creative.noserver"));
        if (lines.isEmpty()) lines.add("");
        return lines;
    }

    private static float textWidth(String s) {
        try { return GLUIRenderer.getTextWidth(s); } catch (Throwable t) { return s.length() * 8f; }
    }

    float gridX() { return px + PAD; }
    /** Top of the storage grid (survival) or the palette (creative). */
    float gridY() { return creative() ? py + 86 : py + 40 + 4 * STEP + 30; }
    float hotbarY() { return creative() ? gridY() + PALETTE_ROWS * STEP + 14 : gridY() + 4 * STEP + 10; }

    /** Screen position of native inventory slot {@code i}, or null when it is not shown. */
    float[] pos(int i) {
        if (i >= HOTBAR && i < HOTBAR + HOTBAR_SIZE) return new float[]{gridX() + (i - HOTBAR) * STEP, hotbarY()};
        if (i < STORAGE && (!creative() || tab == TAB_INVENTORY)) {
            int row = i / COLS;
            if (creative() && row >= PALETTE_ROWS) return null;
            return new float[]{gridX() + (i % COLS) * STEP, gridY() + row * STEP};
        }
        return null;
    }

    /** Native inventory index of the slot under (mx, my), or -1. */
    int hit(float mx, float my) {
        for (int i = 0; i < STORAGE + HOTBAR_SIZE; i++) {
            float[] p = pos(i);
            if (p != null && GLUIRenderer.isPointInRect(mx, my, p[0], p[1], SLOT, SLOT)) return i;
        }
        return -1;
    }

    boolean paletteShown() { return creative() && tab != TAB_INVENTORY; }

    int paletteHit(float mx, float my) {
        if (!paletteShown()) return -1;
        for (int r = 0; r < PALETTE_ROWS; r++) for (int c = 0; c < COLS; c++) {
            int idx = (scroll + r) * COLS + c;
            if (idx >= palette.size()) return -1;
            if (GLUIRenderer.isPointInRect(mx, my, gridX() + c * STEP, gridY() + r * STEP, SLOT, SLOT)) return idx;
        }
        return -1;
    }

    float[] tabRect(int i) { float w = (pw - PAD * 2 - (TABS.length - 1) * 4) / TABS.length; return new float[]{px + PAD + i * (w + 4), py + 44, w, 32}; }
    float[] searchRect() { return new float[]{px + pw - PAD - 200, py + 9, 200, 28}; }

    // survival: player preview + crafting
    float[] previewRect() { return new float[]{px + PAD + STEP, py + 40, 3 * STEP - GAP, 4 * STEP - GAP}; }
    static final int CRAFT_COLS = 5, CRAFT_ROWS = 3;
    float craftX() { return px + PAD + 4 * STEP + 12; }

    /** Armor slot k (0 head .. 3 feet): left of the player in survival, right of the item list in creative. */
    float[] armorPos(int k) {
        if (!Net.has("armor")) return null;                 // armor lives on the ModLoader server
        if (creative()) return new float[]{px + pw - PAD - SLOT, gridY() + k * STEP};
        return new float[]{px + PAD, py + 40 + k * STEP};
    }

    /** Centre of a slot for {@link com.happyuky7.openvoxelmoding.loader.ui.DebugInput} (kind: slot, pal, armor, craft, tab). */
    public float[] debugTarget(String kind, int n) {
        float[] at;
        switch (kind) {
            case "slot": at = pos(n); break;
            case "armor": at = armorPos(n); break;
            case "pal": { int r = n / COLS - scroll, c = n % COLS; at = new float[]{gridX() + c * STEP, gridY() + r * STEP}; break; }
            case "craft": { int r = n / CRAFT_COLS - craftScroll, c = n % CRAFT_COLS; at = new float[]{craftX() + c * STEP, craftY() + r * STEP}; break; }
            case "tab": { float[] t = tabRect(n); return new float[]{t[0] + t[2] / 2, t[1] + t[3] / 2}; }
            case "search": { float[] t = searchRect(); return new float[]{t[0] + t[2] / 2, t[1] + t[3] / 2}; }
            default: return null;
        }
        return at == null ? null : new float[]{at[0] + SLOT / 2, at[1] + SLOT / 2};
    }

    int armorHit(float mx, float my) {
        for (int k = 0; k < 4; k++) {
            float[] a = armorPos(k);
            if (a != null && GLUIRenderer.isPointInRect(mx, my, a[0], a[1], SLOT, SLOT)) return k;
        }
        return -1;
    }
    float craftY() { return py + 62; }
    float[] craftButton() { return new float[]{craftX(), craftY() + CRAFT_ROWS * STEP + 2, CRAFT_COLS * STEP - GAP, 26}; }

    int craftHit(float mx, float my) {
        if (creative()) return -1;
        for (int r = 0; r < CRAFT_ROWS; r++) for (int c = 0; c < CRAFT_COLS; c++) {
            int idx = (craftScroll + r) * CRAFT_COLS + c;
            if (idx >= recipes.size()) return -1;
            if (GLUIRenderer.isPointInRect(mx, my, craftX() + c * STEP, craftY() + r * STEP, SLOT, SLOT)) return idx;
        }
        return -1;
    }

    // ---- Data --------------------------------------------------------------------------

    static Inventory inventory() {
        PlayerEntity p = NativeInventory.player();
        return p == null ? null : p.inventory();
    }

    static ClientInventory client() {
        NetClient net = ClientMain.getNet();
        return net == null ? null : net.getClientInventory();
    }

    static ItemStack cursor() {
        ClientInventory ci = client();
        ItemStack c = ci == null ? null : ci.cursorStack();
        return c == null || c.material() == null || c.count() <= 0 ? null : c;
    }

    /** Debug summary for {@link com.happyuky7.openvoxelmoding.loader.ui.DebugInput}: cursor and hotbar contents. */
    public static String debugState() {
        StringBuilder sb = new StringBuilder("cursor=");
        ItemStack c = cursor();
        sb.append(c == null ? "-" : c.material().itemName() + "x" + c.count()).append(" hotbar=");
        for (int i = HOTBAR; i < HOTBAR + HOTBAR_SIZE; i++) {
            ItemStack s = slotStack(i);
            sb.append(s == null ? "-" : s.material().itemName() + "x" + s.count()).append(i + 1 < HOTBAR + HOTBAR_SIZE ? "," : "");
        }
        ClientInventory ci = client();
        sb.append(" window=").append(ci == null ? "?" : String.valueOf(ci.openWindowId()));
        return sb.toString();
    }

    static ItemStack slotStack(int i) {
        Inventory inv = inventory();
        ItemStack s = inv == null || i < 0 || i >= inv.size() ? null : inv.get(i);
        return s == null || s.material() == null || s.count() <= 0 ? null : s;
    }

    /** Creative / crafting category of a material: blocks, tools, combat, food or materials. */
    public static String categoryOf(Material m) { return category(m); }

    /** True for content added by ModLoader or a mod (not the base game). */
    public static boolean isModContent(Material m) { return fromMod(m); }

    static String category(Material m) {
        if (m.block() != null || m.isBlockItem()) return "blocks";
        String n = m.itemName().toLowerCase(Locale.ROOT), base = n.substring(n.lastIndexOf(':') + 1);
        Set<String> tags = m.tags();
        if (tags.contains("food") || hasTagPrefix(tags, "food")) return "food";
        if (base.endsWith("_sword") || base.endsWith("_bow") || tags.contains("armor") || hasTagPrefix(tags, "armor") || hasTagPrefix(tags, "damage")) return "combat";
        if (base.endsWith("_pickaxe") || base.endsWith("_axe") || base.endsWith("_shovel") || base.endsWith("_hoe") || tags.contains("tool") || hasTagPrefix(tags, "speed")) return "tools";
        return "materials";
    }

    static boolean hasTagPrefix(Set<String> tags, String key) {
        for (String t : tags) if (t.equals(key) || t.startsWith(key + ":")) return true;
        return false;
    }

    /** Items from mods: namespaced names ({@code mymod:thing}) and mod blocks. */
    static boolean fromMod(Material m) {
        if (m.block() != null) return com.happyuky7.openvoxelmoding.loader.NativeBlocks.label(m.block()) != null;
        // ModLoader's own items are registered without a namespace (iron_sword): they count as mod content too
        return m.itemName().indexOf(':') > 0 || Items.byId(NativeInventory.itemId(m)) != null;
    }

    static boolean listable(Material m) {
        if (m == null || m.itemName() == null) return false;
        BlockType b = m.block();
        if (b != null) return b != BlockType.AIR && !b.hiddenFromInventory();
        return true;
    }

    /** Listable and drawable: 0.0.9 registers items without a texture file (potion), those stay hidden. */
    static boolean shownInCreative(Material m) { return listable(m) && ItemIcons.hasIcon(m); }

    static String name(Material m) {
        Items.Stack view = NativeInventory.view(new ItemStack(m, 1));
        if (view != null) return view.name();
        String n = m.itemName();
        int colon = n.lastIndexOf(':');
        String s = (colon >= 0 ? n.substring(colon + 1) : n).replace('_', ' ');
        return s.isEmpty() ? n : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    static String name(ItemStack s) { return name(s.material()); }

    void refreshPalette() {
        String key = tab + "|" + search + "|" + Material.all().size();
        if (key.equals(paletteKey)) return;
        paletteKey = key;
        String q = search.toString().trim().toLowerCase(Locale.ROOT);
        List<Material> out = new ArrayList<>();
        for (Material m : Material.all()) {
            if (!shownInCreative(m)) continue;
            String t = TABS[tab];
            if (t.equals("mods")) { if (!fromMod(m)) continue; }
            else if (!t.equals("all") && !t.equals(category(m))) continue;
            if (!q.isEmpty() && !name(m).toLowerCase(Locale.ROOT).contains(q) && !m.itemName().toLowerCase(Locale.ROOT).contains(q)) continue;
            out.add(m);
        }
        out.sort(Comparator.comparing((Material m) -> m.block() == null).thenComparingInt(Material::id));
        palette = out;
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
    }

    int maxScroll() { return Math.max(0, (palette.size() + COLS - 1) / COLS - PALETTE_ROWS); }

    void refreshRecipes() {
        long now = System.nanoTime();
        if (now - lastRecipeRefresh < 250_000_000L) return;
        lastRecipeRefresh = now;
        List<ServerCrafting.Recipe> ok = new ArrayList<>(), missing = new ArrayList<>();
        for (ServerCrafting.Recipe r : ServerCrafting.recipes()) {
            if (r.grid > 2) continue;
            (ServerCrafting.timesCraftable(r) > 0 ? ok : missing).add(r);
        }
        ok.addAll(missing);
        recipes = ok;
        int max = Math.max(0, (recipes.size() + CRAFT_COLS - 1) / CRAFT_COLS - CRAFT_ROWS);
        craftScroll = Math.max(0, Math.min(craftScroll, max));
    }

    // ---- GUI ---------------------------------------------------------------------------

    @Override public void onOpen() {
        int[] s = Mc.windowSize(); width = s[0]; height = s[1];
        if (engine.getCamera() != null && engine.getCamera().getInputHandler() != null) engine.getCamera().getInputHandler().paused = true;
        relayout();
    }

    @Override public void onTick(long ticks) {
        int[] s = Mc.windowSize();
        if (s[0] != width || s[1] != height) { width = s[0]; height = s[1]; }
        relayout();       // also follows game mode changes while open
    }

    /** Icon + count of a native stack (ModLoader items through their own sprites, the rest like the game's slots). */
    static void drawStack(ItemStack s, float x, float y, float size) {
        if (s == null || s.material() == null || s.count() <= 0) return;
        float icon = size * 0.62f, cx = x + size / 2, cy = y + size / 2;
        ItemIcons.draw(s, cx - icon / 2, cy - icon / 2, icon);
        if (s.count() > 1) {
            String n = String.valueOf(s.count());
            Mc.text(n, x + size - 4 - GLUIRenderer.getTextWidth(n) * 0.8f, y + size - 5, 0.8f, Mc.TEXT);
        }
    }

    @Override public void render() {
        relayout();
        if (creative()) refreshPalette(); else refreshRecipes();
        GLUIRenderer.setup2DRendering(width, height);
        ItemIcons.selfTestOnce();
        try {
            float[] o = Theme.OVERLAY;
            GLUIRenderer.drawPanel(0, 0, width, height, o[0], o[1], o[2], o[3]);
            Mc.window(px, py, pw, ph);
            float[] mouse = Mc.mouse();
            pollDrag(mouse);
            String title = Lang.t(creative() ? "inventory.creative" : "inventory.title");
            Mc.text(title, px + PAD, py + 26, Mc.TEXT);
            if (!creative()) {
                String mode = Lang.t("inventory.mode", com.happyuky7.openvoxelmoding.loader.gameplay.GameMode.label());
                Mc.text(mode, px + pw - PAD - GLUIRenderer.getTextWidth(mode), py + 26, Mc.TEXT_DIM);
            }
            List<String> tip = null;
            int hover = hit(mouse[0], mouse[1]);
            PlayerEntity p = NativeInventory.player();
            int selected = p == null ? -1 : HOTBAR + p.hotbarSelection();
            if (creative()) tip = renderCreative(mouse);
            else tip = renderSurvival(mouse);
            // inventory slots (hotbar always, storage when shown)
            for (int i = 0; i < STORAGE + HOTBAR_SIZE; i++) {
                float[] at = pos(i);
                if (at == null) continue;
                boolean dragged = dragSlots.contains(i);
                Mc.slot(at[0], at[1], SLOT, i == hover || dragged);
                if (i == selected) GLUIRenderer.drawBorder(at[0] - 1, at[1] - 1, SLOT + 2, SLOT + 2, 2, Theme.GREEN[0], Theme.GREEN[1], Theme.GREEN[2], 1f);
                drawStack(slotStack(i), at[0], at[1], SLOT);
            }
            int armorOver = armorHit(mouse[0], mouse[1]);
            for (int k = 0; k < 4; k++) {
                float[] a = armorPos(k);
                if (a == null) continue;
                Mc.slot(a[0], a[1], SLOT, k == armorOver);
                Material worn = com.happyuky7.openvoxelmoding.loader.gameplay.Survival.ARMOR_WORN[k];
                if (worn != null) drawStack(new ItemStack(worn, 1), a[0], a[1], SLOT);
                else Mc.centered(Lang.t("inventory.armor." + ARMOR_KEYS[k]).substring(0, 1), a[0] + SLOT / 2, a[1] + SLOT / 2 + 5, Theme.BORDER);
            }
            if (armorOver >= 0 && cursor() == null) {
                Material worn = com.happyuky7.openvoxelmoding.loader.gameplay.Survival.ARMOR_WORN[armorOver];
                tip = worn != null ? tooltip(worn) : java.util.Collections.singletonList(Lang.t("inventory.armor." + ARMOR_KEYS[armorOver]));
            }
            float sep = hotbarY() - 7;
            GLUIRenderer.drawRect(px + PAD, sep, pw - PAD * 2, 1, Theme.BORDER[0], Theme.BORDER[1], Theme.BORDER[2], 1f);
            for (int l = 0; l < hint.size(); l++) {
                String line = hint.get(l);
                boolean warn = line.startsWith("\u0001");
                Mc.text(warn ? line.substring(1) : line, px + PAD, py + ph - 14 * (hint.size() - l), HINT_SCALE, warn ? Theme.RED : Mc.TEXT_DIM);
            }
            ItemStack cursor = cursor();
            if (cursor != null) drawStack(cursor, mouse[0] - SLOT / 2, mouse[1] - SLOT / 2, SLOT);
            else if (hover >= 0 && slotStack(hover) != null) {
                ItemStack hs = slotStack(hover);
                tip = new ArrayList<>(tooltip(hs.material()));
                if (hs.count() > 1) tip.add(1, "&7x" + hs.count());
            }
            if (cursor == null && tip != null) Mc.tooltip(tip, mouse[0], mouse[1], width);
        } finally { GLUIRenderer.restore3DRendering(); }
    }

    static List<String> tooltip(Material m) {
        List<String> lines = new ArrayList<>();
        lines.add(name(m));
        Items.Stack view = NativeInventory.view(new ItemStack(m, 1));
        if (view != null && view.tooltip() != null) lines.add(view.tooltip());
        String n = m.itemName();
        int colon = n.indexOf(':');
        lines.add("&8" + (colon > 0 ? n : (m.block() != null ? "openvoxel:" + n.replace("block:", "") : n)));
        return lines;
    }

    private List<String> renderCreative(float[] mouse) {
        List<String> tip = null;
        for (int i = 0; i < TABS.length; i++) {
            float[] r = tabRect(i);
            boolean over = GLUIRenderer.isPointInRect(mouse[0], mouse[1], r[0], r[1], r[2], r[3]);
            Mc.tab(r[0], r[1], r[2], r[3], "", over, i == tab);
            Items.Stack icon = tabIcon(i);
            if (icon != null) icon.drawIcon(r[0] + r[2] / 2, r[1] + r[3] / 2, 18);
            else Mc.centered(TABS[i].substring(0, 1).toUpperCase(Locale.ROOT), r[0] + r[2] / 2, r[1] + 20, Mc.TEXT);
            if (over) tip = java.util.Collections.singletonList(Lang.t("inventory.tab." + TABS[i]));
        }
        float[] s = searchRect();
        float[] bg = searchFocused ? Theme.SUNKEN : Theme.BG;
        GLUIRenderer.drawPanel(s[0], s[1], s[2], s[3], bg[0], bg[1], bg[2], 1f);
        float[] border = searchFocused ? Theme.BLUE : Theme.BORDER;
        GLUIRenderer.drawBorder(s[0], s[1], s[2], s[3], 1f, border[0], border[1], border[2], 1f);
        boolean blink = searchFocused && (System.nanoTime() / 500_000_000L) % 2 == 0;
        if (search.length() == 0 && !searchFocused) Mc.text(Lang.t("inventory.search"), s[0] + 8, s[1] + 19, Mc.TEXT_DIM);
        else Mc.text(search + (blink ? "_" : ""), s[0] + 8, s[1] + 19, Mc.TEXT);
        if (tab == TAB_INVENTORY) return tip;
        int over = paletteHit(mouse[0], mouse[1]);
        for (int r = 0; r < PALETTE_ROWS; r++) for (int c = 0; c < COLS; c++) {
            int idx = (scroll + r) * COLS + c;
            float x = gridX() + c * STEP, y = gridY() + r * STEP;
            Mc.slot(x, y, SLOT, idx == over);
            if (idx < palette.size()) drawStack(new ItemStack(palette.get(idx), 1), x, y, SLOT);
        }
        // scrollbar
        float sx = gridX() + COLS * STEP + 2, sy = gridY(), sh = PALETTE_ROWS * STEP - GAP;
        GLUIRenderer.drawRect(sx, sy, 6, sh, Theme.SUNKEN[0], Theme.SUNKEN[1], Theme.SUNKEN[2], 1f);
        int max = maxScroll();
        float knob = max == 0 ? sh : Math.max(24, sh * PALETTE_ROWS / (float) (PALETTE_ROWS + max));
        float ky = sy + (max == 0 ? 0 : (sh - knob) * scroll / (float) max);
        GLUIRenderer.drawRect(sx, ky, 6, knob, Theme.BLUE[0], Theme.BLUE[1], Theme.BLUE[2], max == 0 ? 0.35f : 0.9f);
        if (palette.isEmpty()) Mc.text(Lang.t("inventory.nothing"), gridX() + 8, gridY() + 24, Mc.TEXT_DIM);
        if (over >= 0 && cursor() == null) tip = tooltip(palette.get(over));
        return tip;
    }

    private static Items.Stack[] tabIcons;

    static Items.Stack tabIcon(int i) {
        if (tabIcons == null) {
            tabIcons = new Items.Stack[]{
                Items.Stack.of(BlockType.GRASS), Items.Stack.of(BlockType.STONE), Items.Stack.of(Items.byId("iron_pickaxe")),
                Items.Stack.of(Items.byId("iron_sword")), Items.Stack.of(Items.byId("apple")), Items.Stack.of(Items.byId("iron_ingot")),
                Items.Stack.of(Items.byId("diamond")), Items.Stack.of(Items.byId("chest"))};
        }
        return i < tabIcons.length ? tabIcons[i] : null;
    }

    private List<String> renderSurvival(float[] mouse) {
        List<String> tip = null;
        float[] pr = previewRect();
        GLUIRenderer.drawRect(pr[0], pr[1], pr[2], pr[3], Theme.BG[0], Theme.BG[1], Theme.BG[2], 1f);
        GLUIRenderer.drawBorder(pr[0], pr[1], pr[2], pr[3], 1f, Theme.BORDER[0], Theme.BORDER[1], Theme.BORDER[2], 1f);
        renderPreview(pr, mouse);
        float cx = craftX(), cy = craftY();
        Mc.section(Lang.t("craft.title"), cx, cy - 10, CRAFT_COLS * STEP - GAP);
        int over = craftHit(mouse[0], mouse[1]);
        for (int r = 0; r < CRAFT_ROWS; r++) for (int c = 0; c < CRAFT_COLS; c++) {
            int idx = (craftScroll + r) * CRAFT_COLS + c;
            float x = cx + c * STEP, y = cy + r * STEP;
            Mc.slot(x, y, SLOT, idx == over);
            if (idx >= recipes.size()) continue;
            ServerCrafting.Recipe rec = recipes.get(idx);
            Material m = ServerCrafting.resultMaterial(rec);
            if (m != null) drawStack(new ItemStack(m, Math.max(1, rec.count)), x, y, SLOT);
            if (ServerCrafting.timesCraftable(rec) <= 0) GLUIRenderer.drawRect(x + 1, y + 1, SLOT - 2, SLOT - 2, Theme.BG[0], Theme.BG[1], Theme.BG[2], 0.65f);
        }
        if (recipes.isEmpty()) Mc.text(Lang.t(Net.managed ? "craft.empty" : "craft.no_server"), cx + 4, cy + 24, 0.8f, Mc.TEXT_DIM);
        float[] b = craftButton();
        Mc.button(b[0], b[1], b[2], b[3], Lang.t("craft.open"), GLUIRenderer.isPointInRect(mouse[0], mouse[1], b[0], b[1], b[2], b[3]), true);
        if (over >= 0 && cursor() == null) tip = ServerCrafting.describe(recipes.get(over), 2);
        Mc.section(Lang.t("container.inventory"), gridX(), gridY() - 4, COLS * STEP - GAP);
        return tip;
    }

    private void renderPreview(float[] r, float[] mouse) {
        if (previewFailed) return;
        try {
            if (preview == null) preview = new net.openvoxel.engine.ui.widgets.PlayerPreview(r[0] + 4, r[1] + 4, r[2] - 8, r[3] - 8).spin(false);
            float yaw = (mouse[0] - (r[0] + r[2] / 2)) * 0.25f;
            preview.yaw(Math.max(-60, Math.min(60, yaw)));
            preview.render();
        } catch (Throwable error) {
            previewFailed = true;
            System.err.println("[ModLoader] inventory player preview: " + error);
        } finally { com.happyuky7.openvoxelmoding.loader.ui.GfxSync.resync(); }
    }

    // ---- Input -------------------------------------------------------------------------

    static boolean down(int key) { return GLFW.glfwGetKey(UIManager.get().getWindow(), key) == GLFW.GLFW_PRESS; }
    static boolean shift() { return com.happyuky7.openvoxelmoding.loader.ui.DebugInput.shift || down(GLFW.GLFW_KEY_LEFT_SHIFT) || down(GLFW.GLFW_KEY_RIGHT_SHIFT); }
    static boolean ctrl() { return down(GLFW.GLFW_KEY_LEFT_CONTROL) || down(GLFW.GLFW_KEY_RIGHT_CONTROL); }
    static boolean mouseDown(int button) { return com.happyuky7.openvoxelmoding.loader.ui.DebugInput.held(button) || GLFW.glfwGetMouseButton(UIManager.get().getWindow(), button) == GLFW.GLFW_PRESS; }

    static void click(int slot, int mode) {
        NetClient net = ClientMain.getNet();
        ClientInventory ci = client();
        if (net == null || !net.isRunning() || ci == null) return;
        net.sendSlotClick(ci.openWindowId(), slot, mode);
    }

    /** Creative pick through the ModLoader server: {@code where} = cursor, auto or a slot index. */
    static void pick(Material m, int count, String where) {
        if (m == null) return;
        if (!Net.has("inv.pick")) {
            // vanilla server: the game's own creative pick only knows blocks (it sets the held slot)
            NetClient net = ClientMain.getNet();
            if (m.block() != null && net != null && net.isRunning()) net.sendCreativeSetHeld(m.block().getId());
            return;
        }
        NativeInventory.command("/mlpick " + m.itemName() + " " + count + (where == null ? "" : " " + where));
    }

    static boolean accepts(int slot, ItemStack cursor) {
        ItemStack s = slotStack(slot);
        return s == null || (s.isStackableWith(cursor) && s.count() < s.maxStack());
    }

    /** Drag to spread: follows the held button while the cursor moves over slots. */
    private void pollDrag(float[] mouse) {
        if (dragButton < 0) return;
        ItemStack cursor = cursor();
        if (mouseDown(dragButton)) {
            int slot = hit(mouse[0], mouse[1]);
            if (slot >= 0 && !dragSlots.contains(slot) && cursor != null && accepts(slot, cursor)) {
                if (dragButton == 1) {
                    if (dragSlots.size() < dragStartCount) { dragSlots.add(slot); click(slot, 1); }
                } else if (dragSlots.size() < dragStartCount) dragSlots.add(slot);
            }
            return;
        }
        // released
        if (dragButton == 0) {
            List<Integer> slots = new ArrayList<>(dragSlots);
            if (slots.size() == 1) click(slots.get(0), 0);
            else if (slots.size() > 1 && Net.has("inv.drag")) {
                // protocol 2: one message, the server splits evenly (remainder stays on the cursor)
                StringBuilder list = new StringBuilder();
                for (int s : slots) { if (list.length() > 0) list.append(','); list.append(s); }
                NativeInventory.command("/mlinv drag 0 " + list);
            } else if (slots.size() > 1) {
                int per = Math.max(1, dragStartCount / slots.size());
                for (int s : slots) for (int k = 0; k < per; k++) click(s, 1);
            }
        }
        dragButton = -1;
        dragSlots.clear();
    }

    @Override public void onMouseClick(int mx, int my, int button) {
        if (dragButton >= 0) return;
        ItemStack cursor = cursor();
        if (creative()) {
            for (int i = 0; i < TABS.length; i++) {
                float[] r = tabRect(i);
                if (GLUIRenderer.isPointInRect(mx, my, r[0], r[1], r[2], r[3])) { tab = i; scroll = 0; BuiltinUI.sound().play("click"); return; }
            }
            float[] s = searchRect();
            boolean onSearch = GLUIRenderer.isPointInRect(mx, my, s[0], s[1], s[2], s[3]);
            if (onSearch) {
                searchFocused = true;
                if (button == 1) search.setLength(0);
                if (tab == TAB_INVENTORY) tab = 0;
                return;
            }
            searchFocused = false;
            int pi = paletteHit(mx, my);
            if (pi >= 0 || (paletteShown() && GLUIRenderer.isPointInRect(mx, my, gridX(), gridY(), COLS * STEP, PALETTE_ROWS * STEP))) {
                if (cursor != null) { if (Net.has("inv.pick")) NativeInventory.command("/mlpick clear"); return; }   // drop the stack into the palette: delete it
                if (pi < 0) return;
                Material m = palette.get(pi);
                int max = Math.max(1, m.maxStack());
                if (shift()) pick(m, max, "auto");
                else pick(m, button == 1 ? 1 : max, "cursor");
                return;
            }
        } else {
            int ci = craftHit(mx, my);
            if (ci >= 0) {
                ServerCrafting.Recipe r = recipes.get(ci);
                int can = ServerCrafting.timesCraftable(r);
                BuiltinUI.sound().play("click");
                if (can > 0) ServerCrafting.enqueue(r, shift() ? can : button == 1 ? Math.min(can, 5) : 1);
                lastRecipeRefresh = 0;
                return;
            }
            float[] b = craftButton();
            if (GLUIRenderer.isPointInRect(mx, my, b[0], b[1], b[2], b[3])) {
                BuiltinUI.sound().play("click");
                UIManager.get().closeTopGUI();
                ServerCrafting.openScreen(engine, 2);
                return;
            }
        }
        int armor = armorHit(mx, my);
        if (armor >= 0) { clickArmor(armor, button, cursor); return; }
        int slot = hit(mx, my);
        if (slot < 0) {
            // outside the window: throw the cursor stack (right click: one item)
            if (cursor != null && !GLUIRenderer.isPointInRect(mx, my, px, py, pw, ph)) click(CURSOR_DROP_SLOT, button == 1 ? 4 : 5);
            return;
        }
        if (button == 2) {
            ItemStack s = slotStack(slot);
            if (creative() && s != null && cursor == null) pick(s.material(), Math.max(1, s.material().maxStack()), "cursor");
            return;
        }
        if (button > 1) return;
        if (shift()) {
            ItemStack s = slotStack(slot);
            if (s != null && Net.has("armor") && com.happyuky7.openvoxelmoding.loader.gameplay.Survival.armorSlot(s.material()) >= 0
                    && com.happyuky7.openvoxelmoding.loader.gameplay.Survival.ARMOR_WORN[com.happyuky7.openvoxelmoding.loader.gameplay.Survival.armorSlot(s.material())] == null) {
                NativeInventory.command("/mlarmor equip " + slot);              // shift on armor: wear it
                return;
            }
            if (s != null) click(slot, 2);
            return;
        }
        long now = System.nanoTime();
        boolean doubleClick = button == 0 && slot == lastClickSlot && now - lastClickNs < 300_000_000L && lastPicked != null;
        lastClickSlot = slot; lastClickNs = now;
        if (doubleClick) { collect(slot); lastPicked = null; return; }
        if (cursor != null) {
            // start a drag; a plain click is a drag over one slot
            dragButton = button;
            dragStartCount = cursor.count();
            dragSlots.clear();
            dragSlots.add(slot);
            if (button == 1) click(slot, 1);
            lastPicked = null;
            return;
        }
        ItemStack s = slotStack(slot);
        lastPicked = button == 0 && s != null ? s.material() : null;
        lastPickedCount = s == null ? 0 : button == 0 ? s.count() : (s.count() + 1) / 2;
        click(slot, button);
    }

    /**
     * Armor slot click. The server keeps armor; moves go through a free inventory slot so the native cursor
     * protocol stays in charge: cursor armor is put down in a free slot and then worn ({@code /mlarmor equip}),
     * a click with an empty cursor takes the piece off into a free slot; in creative a right click deletes it.
     */
    private void clickArmor(int k, int button, ItemStack cursor) {
        if (!Net.has("armor")) return;
        BuiltinUI.sound().play("click");
        Material worn = com.happyuky7.openvoxelmoding.loader.gameplay.Survival.ARMOR_WORN[k];
        if (cursor != null) {
            if (com.happyuky7.openvoxelmoding.loader.gameplay.Survival.armorSlot(cursor.material()) != k) return;
            int free = firstFree();
            if (free < 0) return;
            click(free, 0);
            NativeInventory.command("/mlarmor equip " + free);
            return;
        }
        if (worn == null) return;
        if (creative() && button == 1) { NativeInventory.command("/mlarmor set " + k + " -"); return; }
        NativeInventory.command("/mlarmor take " + k);
    }

    static int firstFree() {
        Inventory inv = inventory();
        if (inv == null) return -1;
        for (int i = HOTBAR; i < HOTBAR + HOTBAR_SIZE && i < inv.size(); i++) if (inv.get(i) == null) return i;
        for (int i = 0; i < Math.min(STORAGE, inv.size()); i++) if (inv.get(i) == null) return i;
        return -1;
    }

    /**
     * Double click: gathers stacks of the picked-up material into the cursor. Each stack is clicked twice
     * (the cursor merges into it, then the merged stack is picked up), so it stays the game's own click logic.
     */
    private void collect(int origin) {
        if (Net.has("inv.collect")) { NativeInventory.command("/mlinv collect"); return; }
        Material m = lastPicked;
        int have = lastPickedCount, max = Math.max(1, m.maxStack());
        for (int i = 0; i < STORAGE + HOTBAR_SIZE && have < max; i++) {
            if (i == origin || pos(i) == null) continue;
            ItemStack s = slotStack(i);
            if (s == null || s.material() != m || have + s.count() > max) continue;
            click(i, 0);
            click(i, 0);
            have += s.count();
        }
    }

    @Override public void onScroll(int mx, int my, double dy) {
        if (paletteShown()) scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.signum(dy)));
        else if (!creative()) {
            int max = Math.max(0, (recipes.size() + CRAFT_COLS - 1) / CRAFT_COLS - CRAFT_ROWS);
            craftScroll = Math.max(0, Math.min(max, craftScroll - (int) Math.signum(dy)));
        }
    }

    @Override public void onCharTyped(int codepoint) {
        if (!searchFocused || codepoint < 32 || search.length() >= 40) return;
        search.appendCodePoint(codepoint);
        scroll = 0;
    }

    @Override public void onKeyPress(int key) {
        if (searchFocused) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER) { searchFocused = false; return; }
            if (key == GLFW.GLFW_KEY_BACKSPACE && search.length() > 0) { search.setLength(search.length() - 1); scroll = 0; }
            return;                                // typed text, not shortcuts
        }
        if (key == Keybinds.key("inventory") || key == GLFW.GLFW_KEY_I || key == GLFW.GLFW_KEY_ESCAPE) { UIManager.get().closeTopGUI(); return; }
        if (key == Keybinds.key("craft") && !creative()) { UIManager.get().closeTopGUI(); ServerCrafting.openScreen(engine, 2); return; }
        float[] m = Mc.mouse();
        int slot = hit(m[0], m[1]);
        if (key == Keybinds.key("drop")) {
            if (slot >= 0 && slotStack(slot) != null) click(slot, ctrl() ? 5 : 4);
            return;
        }
        if (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_9 || key == GLFW.GLFW_KEY_0) {
            int target = HOTBAR + (key == GLFW.GLFW_KEY_0 ? 9 : key - GLFW.GLFW_KEY_1);
            int pi = paletteHit(m[0], m[1]);
            if (pi >= 0) { Material mat = palette.get(pi); pick(mat, Math.max(1, mat.maxStack()), Integer.toString(target)); return; }
            // number keys over a slot: swap with that hotbar slot (pick up, put down / swap, put back)
            if (slot < 0 || target == slot || cursor() != null) return;
            click(slot, 0);
            click(target, 0);
            click(slot, 0);
        }
    }

    @Override public void onClose() {
        // anything still on the cursor goes back into the first free slot (or is thrown when the inventory is full)
        ItemStack cursor = cursor();
        Inventory inv = inventory();
        if (cursor != null && inv != null) {
            boolean placed = false;
            for (int i = 0; i < Math.min(inv.size(), STORAGE + HOTBAR_SIZE); i++) {
                ItemStack s = inv.get(i);
                if (s == null || s.material() == null) { click(i, 0); placed = true; break; }
            }
            if (!placed) click(CURSOR_DROP_SLOT, 5);
        }
        if (engine.getCamera() != null && engine.getCamera().getInputHandler() != null && !UIManager.get().hasActiveGUIs()) engine.getCamera().getInputHandler().paused = false;
    }
}
