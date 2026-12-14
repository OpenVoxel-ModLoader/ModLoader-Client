package com.happyuky7.openvoxelmoding.loader.net;

import net.openvoxel.client.ClientMain;
import net.openvoxel.client.net.NetClient;
import net.openvoxel.engine.world.block.BlockType;

/**
 * Keeps the server's view of the player's main hand in step with the ModLoader hotbar.
 *
 * <p>Since 0.0.8-Debug the server (also the integrated one in singleplayer) only accepts a block
 * placement when the player's native main-hand item places that block. The ModLoader hotbar is
 * client side, so on every selection, and after every placement (the server may consume the
 * stack), it sends the game's own "creative set held" packet: the server then puts a stack of
 * {@code block:<name>} in the player's hand. Every block, ModLoader native blocks included, has
 * that item because the game registers one per {@link BlockType} value.
 */
public final class NativeHand {
    private NativeHand() {}

    private static int sentId = -1;

    /** Tells the server which block is in hand; {@code force} re-sends the same block (after placing). */
    public static void sync(BlockType type, boolean force) {
        if (type == null || type == BlockType.AIR) return;
        NetClient net = ClientMain.getNet();
        if (net == null || !net.isRunning()) return;
        int id = type.getId();
        if (!force && id == sentId) return;
        sentId = id;
        try { net.sendCreativeSetHeld(id); } catch (Throwable error) { System.err.println("[ModLoader] hand sync: " + error); }
    }

    /** New connection: the server starts with an empty hand. */
    public static void reset() { sentId = -1; }
}
