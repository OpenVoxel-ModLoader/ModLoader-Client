/**
 * The ModLoader protocol: how a ModLoader client and the ModLoader server core talk on top of the game's
 * connection.
 *
 * <h2>Transport</h2>
 * The game (0.0.9-Debug) has no custom-payload packet, so the protocol rides on chat, which both sides already
 * handle and which keeps its order with the native packets (slot clicks, inventory sync) on the same connection:
 * <ul>
 *   <li>client to server: hidden commands {@code /ml<name> <args>} (never listed, never echoed);</li>
 *   <li>server to client: chat lines starting with {@code \u0001ML:} followed by {@code <message> <args>}; the client
 *       consumes them before they reach the chat. Inside one message {@code \u0002} separates entries.</li>
 * </ul>
 * Unknown messages are ignored on both sides.
 *
 * <h2>Handshake and versioning</h2>
 * At join the client sends {@code /mlhello <clientVersion> proto=<n> feat=<f1>,<f2>,...}. The server answers
 * {@code hello <serverVersion>} and then {@code proto <n> <features>}: the negotiated version (the lower of both)
 * and the features both sides implement. Both sides log the result
 * ({@code [ModLoader] protocol v2 ..., features ...}). A feature is only used after it was negotiated; without it
 * the client falls back to the game's own slot clicks ({@code NetClient.sendSlotClick}) and hides what the
 * server cannot do, so the two never disagree. The protocol version is bumped whenever a message is added or
 * changed (client {@code Net.PROTOCOL}, server {@code Protocol.VERSION}):
 * <ul>
 *   <li><b>0</b>: no ModLoader on the server (vanilla: native protocol only).</li>
 *   <li><b>1</b>: ModLoader 1.2 servers ({@code hello} without {@code proto}): cmds, gm, tab, comp, title, actionbar,
 *       sidebar, recipes, openui; {@code /mlcomplete}, {@code /mluse}, {@code /mlinteract}, {@code /mlplace}, {@code /mlcraft}.</li>
 *   <li><b>2</b>: ModLoader 1.3: the handshake and the features below.</li>
 * </ul>
 *
 * <h2>Features and messages of protocol 2</h2>
 * <ul>
 *   <li>{@code inv.drag}: {@code /mlinv drag <0|1> <slot>,<slot>,...} spreads the cursor stack over player
 *       inventory slots (0 evenly, the remainder stays on the cursor; 1 one per slot).</li>
 *   <li>{@code inv.collect}: {@code /mlinv collect} fills the cursor stack with matching items.</li>
 *   <li>{@code inv.pick}: {@code /mlpick <material> <count> [cursor|auto|<slot>]} creative pick,
 *       {@code /mlpick clear} deletes the cursor stack (creative only).</li>
 *   <li>{@code armor}: {@code /mlarmor equip <slot>}, {@code /mlarmor take <armorSlot> [slot]},
 *       {@code /mlarmor set <armorSlot> <material|->} (creative); server to client {@code armor <head>,<chest>,<legs>,<feet>}
 *       ({@code -} = empty).</li>
 *   <li>{@code craft.v2}: {@code /mlknown} asks for discovered recipes, answered by {@code known clear} and
 *       {@code known <id>,<id>...}; crafting itself stays {@code /mlcraft <id> [times]} (the client's queue sends one per item).</li>
 * </ul>
 * The server validates every message (game mode, ownership of the items, slot ranges, crafting station) and
 * applies it to the native inventory, which the game syncs to the client itself; the client never changes an
 * inventory on its own.
 *
 * <p>Client side: {@link com.happyuky7.openvoxelmoding.loader.net.Net} (channel, handshake, {@code Net.has(feature)}),
 * also the tab list and server-driven game modes.
 */
package com.happyuky7.openvoxelmoding.loader.net;
