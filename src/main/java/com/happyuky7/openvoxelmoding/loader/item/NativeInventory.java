package com.happyuky7.openvoxelmoding.loader.item;

import com.happyuky7.openvoxelmoding.loader.ui.BuiltinUI;

import net.openvoxel.client.ClientMain;
import net.openvoxel.client.net.NetClient;
import net.openvoxel.engine.VoxelEngine;
import net.openvoxel.engine.entity.PlayerEntity;
import net.openvoxel.engine.item.Inventory;
import net.openvoxel.engine.item.ItemStack;
import net.openvoxel.engine.item.Material;

/**
 * The player's inventory is the game's own since 0.0.8-Debug: the server owns it and syncs it
 * (hotbar = native slots 40..49, main storage = 0..39), and ModLoader items are native items the
 * ModLoader server mod registers (synced to clients with their textures). ModLoader only reads it,
 * through the legacy {@link Items.Stack} view so mining speed, eating, the hand renderer and mods
 * keep working; every change (eat, craft, give) is asked to the server.
 */
public final class NativeInventory {
    private NativeInventory() {}

    public static final int HOTBAR_BASE = 40, HOTBAR_SIZE = 10;

    public static PlayerEntity player() {
        VoxelEngine e = VoxelEngine.getEngine();
        return e == null ? null : e.getLocalPlayer();
    }

    /** ModLoader item id of a native material: {@code stone_pickaxe} (namespaces stripped), or null for blocks. */
    public static String itemId(Material m) {
        if (m == null || m.isBlockItem()) return null;
        String n = m.itemName();
        int colon = n.lastIndexOf(':');
        return colon >= 0 ? n.substring(colon + 1) : n;
    }

    /** Legacy view of a native stack; null for empty slots and for items ModLoader does not know. */
    public static Items.Stack view(ItemStack s) {
        if (s == null || s.material() == null || s.count() <= 0) return null;
        Material m = s.material();
        if (m.block() != null) return Items.Stack.of(m.block(), s.count());
        Items.Item item = Items.byId(itemId(m));
        return item == null ? null : Items.Stack.of(item, s.count());
    }

    public static Items.Stack held() {
        PlayerEntity p = player();
        return p == null ? null : view(p.mainHand());
    }

    /** Refreshes the read-only {@link BuiltinUI#HOTBAR}/{@link BuiltinUI#STORAGE} mirrors used by older code and mods. */
    public static void mirror() {
        PlayerEntity p = player();
        if (p == null) return;
        Inventory inv = p.inventory();
        if (inv == null || inv.size() < HOTBAR_BASE + HOTBAR_SIZE) return;
        for (int i = 0; i < BuiltinUI.HOTBAR.length; i++) BuiltinUI.HOTBAR[i] = view(inv.get(HOTBAR_BASE + i));
        for (int i = 0; i < BuiltinUI.STORAGE.length && i < HOTBAR_BASE; i++) BuiltinUI.STORAGE[i] = view(inv.get(i));
        BuiltinUI.selected = Math.min(p.hotbarSelection(), BuiltinUI.HOTBAR.length - 1);
    }

    /** Hidden control command to the server (handled by the ModLoader server mod). */
    public static void command(String line) {
        NetClient net = ClientMain.getNet();
        if (net != null && net.isRunning()) net.sendChat(line);
    }

    /** Uses the held item (eat): the server consumes it and applies the effect. */
    public static void use() { command("/mluse"); }
}
