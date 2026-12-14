package com.happyuky7.openvoxelmoding.loader.item;

import com.happyuky7.openvoxelmoding.loader.Lang;
import com.happyuky7.openvoxelmoding.loader.crafting.ServerCrafting;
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
import net.openvoxel.engine.ui.GLUIRenderer;
import net.openvoxel.engine.ui.UIManager;
import net.openvoxel.engine.ui.widgets.ItemSlot;
import org.lwjgl.glfw.GLFW;

/**
 * Player inventory screen on the native inventory. The game's own screen (key I) renders as a plain grey
 * window in 0.0.8-Debug (also without mods), so ModLoader replaces it with this one. Clicks go to the server
 * exactly like the game's slots ({@code NetClient.sendSlotClick(window, slot, mode)}: 0 left, 1 right, 2 shift,
 * 4 drop one, 5 drop stack), so stacking, splitting and moving work as in the native screen.
 */
public final class InventoryScreen extends GUI {
    static final float SLOT = 40, GAP = 4;
    static final int COLS = 10, STORAGE = 40, HOTBAR = NativeInventory.HOTBAR_BASE;

    final VoxelEngine engine;
    int width, height;
    float px, py, pw, ph;

    public InventoryScreen(VoxelEngine engine) { this.engine = engine; }

    void relayout() {
        pw = COLS * (SLOT + GAP) - GAP + 32;
        ph = 44 + 4 * (SLOT + GAP) + 14 + SLOT + 60;
        px = (width - pw) / 2f; py = (height - ph) / 2f;
    }

    @Override public void onOpen() {
        int[] s = Mc.windowSize(); width = s[0]; height = s[1];
        if (engine.getCamera() != null && engine.getCamera().getInputHandler() != null) engine.getCamera().getInputHandler().paused = true;
        relayout();
    }

    @Override public void onTick(long ticks) {
        int[] s = Mc.windowSize();
        if (s[0] != width || s[1] != height) { width = s[0]; height = s[1]; relayout(); }
    }

    /** Native inventory index of the slot under (mx, my), or -1. */
    int hit(float mx, float my) {
        for (int i = 0; i < STORAGE + NativeInventory.HOTBAR_SIZE; i++) {
            float[] p = pos(i);
            if (GLUIRenderer.isPointInRect(mx, my, p[0], p[1], SLOT, SLOT)) return i;
        }
        return -1;
    }

    float[] pos(int i) {
        float gx = px + 16;
        if (i < STORAGE) return new float[]{gx + (i % COLS) * (SLOT + GAP), py + 44 + (i / COLS) * (SLOT + GAP)};
        int h = i - HOTBAR;
        return new float[]{gx + h * (SLOT + GAP), py + 44 + 4 * (SLOT + GAP) + 14};
    }

    float[] craftButton() { return new float[]{px + 16, py + ph - 42, 200, 30}; }

    static Inventory inventory() {
        PlayerEntity p = NativeInventory.player();
        return p == null ? null : p.inventory();
    }

    static ClientInventory client() {
        NetClient net = ClientMain.getNet();
        return net == null ? null : net.getClientInventory();
    }

    static void drawStack(ItemStack s, float cx, float cy, float size) {
        if (s == null || s.material() == null || s.count() <= 0) return;
        Items.Stack view = NativeInventory.view(s);
        if (view != null) view.drawIcon(cx, cy, size);
        else ItemSlot.drawStackIcon(s, cx - size / 2, cy - size / 2, size);
    }

    static String name(ItemStack s) {
        Items.Stack view = NativeInventory.view(s);
        if (view != null) return view.name();
        String n = s.material().itemName();
        int colon = n.lastIndexOf(':');
        return (colon >= 0 ? n.substring(colon + 1) : n).replace('_', ' ');
    }

    @Override public void render() {
        GLUIRenderer.setup2DRendering(width, height);
        try {
            GLUIRenderer.drawPanel(0, 0, width, height, 0, 0, 0, 0.6f);
            Mc.window(px, py, pw, ph);
            float[] d = Mc.TEXT_DARK;
            GLUIRenderer.drawText(Lang.t("container.inventory"), px + 16, py + 26, d[0], d[1], d[2], 1f);
            Inventory inv = inventory();
            float[] mouse = Mc.mouse();
            int hover = hit(mouse[0], mouse[1]);
            PlayerEntity p = NativeInventory.player();
            int selected = p == null ? -1 : HOTBAR + p.hotbarSelection();
            for (int i = 0; i < STORAGE + NativeInventory.HOTBAR_SIZE; i++) {
                float[] at = pos(i);
                Mc.slot(at[0], at[1], SLOT, i == hover);
                if (i == selected) GLUIRenderer.drawBorder(at[0], at[1], SLOT, SLOT, 2, 1, 1, 1, 1);
                ItemStack s = inv == null || i >= inv.size() ? null : inv.get(i);
                drawStack(s, at[0] + SLOT / 2, at[1] + SLOT / 2, SLOT * 0.62f);
                if (s != null && s.count() > 1 && NativeInventory.view(s) == null) Mc.text(String.valueOf(s.count()), at[0] + SLOT - 4 - GLUIRenderer.getTextWidth(String.valueOf(s.count())), at[1] + SLOT - 4, Mc.TEXT);
            }
            float[] b = craftButton();
            boolean overButton = GLUIRenderer.isPointInRect(mouse[0], mouse[1], b[0], b[1], b[2], b[3]);
            Mc.button(b[0], b[1], b[2], b[3], Lang.t("craft.open"), overButton, true);
            ClientInventory ci = client();
            ItemStack cursor = ci == null ? null : ci.cursorStack();
            if (cursor != null && cursor.material() != null && cursor.count() > 0) {
                drawStack(cursor, mouse[0], mouse[1], SLOT * 0.62f);
                if (cursor.count() > 1 && NativeInventory.view(cursor) == null) Mc.text(String.valueOf(cursor.count()), mouse[0] + 8, mouse[1] + 16, Mc.TEXT);
            } else if (hover >= 0 && inv != null && hover < inv.size() && inv.get(hover) != null && inv.get(hover).material() != null) {
                String n = name(inv.get(hover));
                float tw = GLUIRenderer.getTextWidth(n) + 10, x = Math.min(mouse[0] + 12, width - tw - 4), y = mouse[1] - 28;
                GLUIRenderer.drawPanel(x, y, tw, 24, 0.06f, 0.0f, 0.06f, 0.92f);
                GLUIRenderer.drawBorder(x, y, tw, 24, 1, 0.3f, 0.1f, 0.5f, 1);
                Mc.text(n, x + 5, y + 17, Mc.TEXT);
            }
        } finally { GLUIRenderer.restore3DRendering(); }
    }

    static boolean down(int key) { return GLFW.glfwGetKey(UIManager.get().getWindow(), key) == GLFW.GLFW_PRESS; }
    static boolean shift() { return down(GLFW.GLFW_KEY_LEFT_SHIFT) || down(GLFW.GLFW_KEY_RIGHT_SHIFT); }
    static boolean ctrl() { return down(GLFW.GLFW_KEY_LEFT_CONTROL) || down(GLFW.GLFW_KEY_RIGHT_CONTROL); }

    static void click(int slot, int mode) {
        NetClient net = ClientMain.getNet();
        ClientInventory ci = client();
        if (net == null || !net.isRunning() || ci == null) return;
        net.sendSlotClick(ci.openWindowId(), slot, mode);
    }

    @Override public void onMouseClick(int mx, int my, int button) {
        float[] b = craftButton();
        if (GLUIRenderer.isPointInRect(mx, my, b[0], b[1], b[2], b[3])) {
            BuiltinUI.sound().play("click");
            UIManager.get().closeTopGUI();
            ServerCrafting.openScreen(engine, 2);
            return;
        }
        int slot = hit(mx, my);
        if (slot < 0 || button > 1) return;
        click(slot, shift() ? 2 : button);
    }

    @Override public void onKeyPress(int key) {
        if (key == Keybinds.key("inventory") || key == GLFW.GLFW_KEY_I || key == GLFW.GLFW_KEY_ESCAPE) { UIManager.get().closeTopGUI(); return; }
        if (key == Keybinds.key("craft")) { UIManager.get().closeTopGUI(); ServerCrafting.openScreen(engine, 2); return; }
        if (key == Keybinds.key("drop")) {
            float[] m = Mc.mouse();
            int slot = hit(m[0], m[1]);
            if (slot >= 0) click(slot, ctrl() ? 5 : 4);
            return;
        }
        if (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_9 || key == GLFW.GLFW_KEY_0) {
            // number keys over a slot: swap with that hotbar slot, like the game's hotbar (shift-move as fallback)
            float[] m = Mc.mouse();
            int slot = hit(m[0], m[1]);
            if (slot < 0) return;
            int target = HOTBAR + (key == GLFW.GLFW_KEY_0 ? 9 : key - GLFW.GLFW_KEY_1);
            if (target == slot) return;
            click(slot, 0);       // pick up
            click(target, 0);     // put down / swap
            click(slot, 0);       // put the swapped stack back
        }
    }

    @Override public void onClose() {
        // anything still on the cursor goes back: click the first empty storage slot
        ClientInventory ci = client();
        Inventory inv = inventory();
        ItemStack cursor = ci == null ? null : ci.cursorStack();
        if (cursor != null && cursor.count() > 0 && inv != null) {
            for (int i = 0; i < Math.min(inv.size(), STORAGE + NativeInventory.HOTBAR_SIZE); i++) if (inv.get(i) == null) { click(i, 0); break; }
        }
        if (engine.getCamera() != null && engine.getCamera().getInputHandler() != null && !UIManager.get().hasActiveGUIs()) engine.getCamera().getInputHandler().paused = false;
    }
}
