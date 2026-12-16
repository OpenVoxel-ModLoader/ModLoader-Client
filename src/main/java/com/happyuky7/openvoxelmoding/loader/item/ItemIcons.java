package com.happyuky7.openvoxelmoding.loader.item;

import com.happyuky7.openvoxelmoding.loader.core.Agent;
import com.happyuky7.openvoxelmoding.loader.core.Settings;
import net.openvoxel.engine.item.ItemStack;
import net.openvoxel.engine.item.Material;
import net.openvoxel.engine.rendering.Texture;
import net.openvoxel.engine.ui.GLUIRenderer;
import net.openvoxel.engine.ui.widgets.ItemSlot;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Item icons that never take the game down. 0.0.9-Debug registers native materials whose texture file is
 * missing from the jar (e.g. {@code potion} -> {@code textures/items/potion.png}); the game's own
 * {@code ItemSlot.drawStackIcon} then throws from its texture cache. Missing textures are detected up front
 * (same lookup as {@code Texture.decode}: working dir, class path, {@code ./src/main}), such items are hidden
 * from the creative list, and any texture that still fails to decode gets a placeholder (logged once).
 */
public final class ItemIcons {
    private ItemIcons() {}

    private static final Map<String, Boolean> EXISTS = new ConcurrentHashMap<>();
    private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();
    private static volatile byte[] placeholder;

    /** @return true when the game can load the texture at {@code path} */
    public static boolean exists(String path) {
        if (path == null || path.isEmpty()) return false;
        if (path.startsWith("<")) return true;                    // generated in memory (ModLoader sprites)
        return EXISTS.computeIfAbsent(path, ItemIcons::lookup);
    }

    private static boolean lookup(String path) {
        String p = path.replaceFirst("^\\./", "").replaceFirst("^/", "");
        try {
            if (Files.isRegularFile(Path.of("./", p)) || Files.isRegularFile(Path.of("./src/main", p))) return true;
            if (Texture.class.getResource("/" + p) != null || ClassLoader.getSystemResource(p) != null) return true;
            if (!Settings.resourcePack.isEmpty()
                    && Files.isRegularFile(Agent.instanceDir().resolve("resourcepacks").resolve(Settings.resourcePack).resolve(p))) return true;
        } catch (Throwable ignored) { /* invalid path */ }
        return false;
    }

    /** @return true when {@code m} has something to draw: a block, a ModLoader sprite or an existing texture file */
    public static boolean hasIcon(Material m) {
        if (m == null) return false;
        if (m.block() != null) return true;
        try { if (NativeInventory.view(new ItemStack(m, 1)) != null) return true; } catch (Throwable ignored) { }
        boolean ok = exists(m.texturePath());
        if (!ok) missing(m.texturePath(), "item '" + m.itemName() + "' has no texture, hidden from the creative list");
        return ok;
    }

    /**
     * Draws the icon of a native stack, or a placeholder when it cannot be drawn. Never throws.
     * @return true when the real icon was drawn
     */
    public static boolean draw(ItemStack s, float x, float y, float size) {
        try {
            Items.Stack view = NativeInventory.view(s);
            if (view != null) { view.count = 1; view.drawIcon(x + size / 2, y + size / 2, size); return true; }
            if (s.material().block() != null || exists(s.material().texturePath())) { ItemSlot.drawStackIcon(s, x, y, size); return true; }
            missing(s.material().texturePath(), "item '" + s.material().itemName() + "' has no texture");
        } catch (Throwable error) {
            missing(s.material() == null ? "?" : s.material().itemName(), "icon failed: " + error);
        }
        drawPlaceholder(x, y, size);
        return false;
    }

    /** Magenta/black checker, like a missing texture. */
    public static void drawPlaceholder(float x, float y, float size) {
        float h = size / 2;
        GLUIRenderer.drawRect(x, y, h, h, 0.85f, 0.1f, 0.85f, 1f);
        GLUIRenderer.drawRect(x + h, y + h, h, h, 0.85f, 0.1f, 0.85f, 1f);
        GLUIRenderer.drawRect(x + h, y, h, h, 0.05f, 0.05f, 0.05f, 1f);
        GLUIRenderer.drawRect(x, y + h, h, h, 0.05f, 0.05f, 0.05f, 1f);
    }

    /** Logs once per key. */
    public static void missing(String key, String message) {
        if (LOGGED.add(String.valueOf(key))) System.err.println("[ModLoader] " + message + " (" + key + ")");
    }

    /** 16x16 PNG used by {@code Hooks.textureDecode} when a texture file cannot be loaded. */
    public static byte[] placeholderPng() {
        byte[] png = placeholder;
        if (png != null) return png;
        try {
            BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++)
                img.setRGB(x, y, ((x < 8) == (y < 8)) ? 0xFFD91AD9 : 0xFF0D0D0D);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return placeholder = out.toByteArray();
        } catch (Exception e) { return null; }
    }

    private static boolean tested;

    /**
     * Self-test ({@code -Dml.icontest=true}, run once from the inventory's render pass, GL context current):
     * every registered material is checked and every one the creative list shows is drawn off-screen through
     * the same path as the slots, catching anything it throws. Result on stderr: "[ModLoader] icon test: ...".
     */
    static void selfTestOnce() {
        if (tested || !Boolean.getBoolean("ml.icontest")) return;
        tested = true;
        int listable = 0, drawn = 0, hidden = 0, failed = 0;
        for (Material m : Material.all()) {
            if (!InventoryScreen.listable(m)) continue;
            listable++;
            try {
                if (!InventoryScreen.shownInCreative(m)) { hidden++; continue; }
                Items.Stack view = NativeInventory.view(new ItemStack(m, 1));
                if (view != null) view.drawIcon(-64, -64, 16);
                else ItemSlot.drawStackIcon(new ItemStack(m, 1), -64, -64, 16);   // unguarded on purpose
                drawn++;
            } catch (Throwable error) {
                failed++;
                System.err.println("[ModLoader] icon test FAILED for " + m.itemName() + ": " + error);
            }
        }
        System.err.println("[ModLoader] icon test: " + listable + " listable, " + drawn + " drawn, " + hidden
                + " hidden (no texture), " + failed + " failed -> " + (failed == 0 ? "PASS" : "FAIL"));
    }
}
