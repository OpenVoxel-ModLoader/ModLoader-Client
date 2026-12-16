package com.happyuky7.openvoxelmoding.loader.ui;

import com.happyuky7.openvoxelmoding.loader.item.InventoryScreen;
import net.openvoxel.engine.gui.GUI;

/**
 * Debug-only simulated mouse for testing screens without touching the real mouse
 * ({@code -Dml.debuginv="step;step;..."}). Steps run one after another on the render thread:
 * <ul>
 * <li>{@code slot:<n>} / {@code pal:<n>} / {@code armor:<k>} / {@code craft:<n>} / {@code out} / {@code at:<x>,<y>}: move the
 *     simulated cursor (inventory slot, item-list entry, armor slot, recipe card, outside the panel, pixels)</li>
 * <li>{@code click:<b>}: press and release button b (0 left, 1 right, 2 middle); {@code down:<b>} / {@code up:<b>}: hold / release
 *     (drags poll the held state)</li>
 * <li>{@code shift:1} / {@code shift:0}: hold shift; {@code key:<glfw code>}: key press; {@code tab:<n>}: creative tab</li>
 * <li>{@code search}: move to the search box; {@code type:<text>}: type characters</li>
 * <li>{@code craftkey:<2|3>}: open the crafting screen (3 = as at a crafting table); {@code close}: close the top screen</li>
 * <li>{@code wait:<ms>}: pause; {@code open}: open the inventory; {@code log:<text>}: print a marker</li>
 * </ul>
 * Every step is logged as {@code [ModLoader] debuginv: <step>}. Off (and free) unless the property is set.
 */
public final class DebugInput {
    private DebugInput() {}

    /** Screens that can tell where a named target is ({@code slot}, {@code pal}, {@code armor}, {@code card}, {@code btn}, ...). */
    public interface Targets { float[] debugTarget(String kind, int n); }

    private static final String SCRIPT = System.getProperty("ml.debuginv");
    private static String[] steps;
    private static int next;
    private static long nextAt;
    private static boolean[] held = new boolean[3];
    public static volatile boolean shift;
    /** Simulated cursor position in window pixels, or null (real mouse). */
    public static volatile float[] mouse;

    public static boolean active() { return SCRIPT != null; }
    public static boolean held(int button) { return button >= 0 && button < 3 && held[button]; }

    /** Called every frame once a world is active. */
    public static void tick(GUI top) {
        if (SCRIPT == null) return;
        if (steps == null) { steps = SCRIPT.split(";"); nextAt = System.currentTimeMillis() + 3000; }
        long now = System.currentTimeMillis();
        while (next < steps.length && now >= nextAt) {
            String step = steps[next++].trim();
            if (step.isEmpty()) continue;
            System.out.println("[ModLoader] debuginv " + java.time.LocalTime.now().withNano(0) + ": " + step
                    + (step.startsWith("wait") ? "   [" + InventoryScreen.debugState() + "]" : ""));
            try { if (run(step, top)) break; }
            catch (Throwable error) { System.out.println("[ModLoader] debuginv step failed: " + step + ": " + error); }
            top = BuiltinUI.topGui();
        }
    }

    /** @return true to end this frame (the next step runs on a later frame) */
    private static boolean run(String step, GUI top) {
        int c = step.indexOf(':');
        String op = c < 0 ? step : step.substring(0, c), arg = c < 0 ? "" : step.substring(c + 1);
        Targets inv = top instanceof Targets ? (Targets) top : null;
        switch (op) {
            case "wait": nextAt = System.currentTimeMillis() + Long.parseLong(arg); return true;
            case "log": return false;
            case "open": BuiltinUI.openInventory(); nextAt = System.currentTimeMillis() + 300; return true;
            case "shift": shift = arg.equals("1"); return false;
            case "at": { String[] xy = arg.split(","); mouse = new float[]{Float.parseFloat(xy[0]), Float.parseFloat(xy[1])}; return true; }
            case "out": mouse = new float[]{8, 8}; return true;
            case "craftkey": com.happyuky7.openvoxelmoding.loader.crafting.ServerCrafting.openScreen(net.openvoxel.engine.VoxelEngine.getEngine(), Integer.parseInt(arg.isEmpty() ? "2" : arg)); nextAt = System.currentTimeMillis() + 300; return true;
            case "close": net.openvoxel.engine.ui.UIManager.get().closeTopGUI(); return true;
            case "type": if (top != null) for (char ch : arg.toCharArray()) top.onCharTyped(ch); return true;
            case "search": if (inv == null) return false; { float[] at = inv.debugTarget("search", 0); if (at != null) mouse = at; } return true;
            case "slot": case "pal": case "armor": case "craft": case "tab": case "card": case "btn": case "cat":
                if (inv == null) return false;
                float[] at = inv.debugTarget(op, Integer.parseInt(arg));
                if (at != null) mouse = at;
                return true;
            case "down": { int b = Integer.parseInt(arg); held[b] = true; click(top, b); return true; }
            case "up": held[Integer.parseInt(arg)] = false; return true;
            case "click": { int b = Integer.parseInt(arg); held[b] = true; click(top, b); held[b] = false; nextAt = System.currentTimeMillis() + 120; return true; }
            case "key": if (top != null) top.onKeyPress(Integer.parseInt(arg)); return true;
            default: System.out.println("[ModLoader] debuginv: unknown step " + step); return false;
        }
    }

    private static void click(GUI top, int button) {
        if (top == null || mouse == null) return;
        top.onMouseClick((int) mouse[0], (int) mouse[1], button);
    }
}
