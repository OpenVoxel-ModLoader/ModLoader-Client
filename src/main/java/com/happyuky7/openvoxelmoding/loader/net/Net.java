package com.happyuky7.openvoxelmoding.loader.net;

import com.happyuky7.openvoxelmoding.loader.Lang;

import com.happyuky7.openvoxelmoding.loader.core.Agent;
import com.happyuky7.openvoxelmoding.loader.core.Hooks;
import com.happyuky7.openvoxelmoding.loader.core.Settings;
import com.happyuky7.openvoxelmoding.loader.gameplay.GameMode;
import com.happyuky7.openvoxelmoding.loader.ui.Chat;
import com.happyuky7.openvoxelmoding.loader.ui.Keybinds;
import com.happyuky7.openvoxelmoding.loader.ui.Mc;
import com.happyuky7.openvoxelmoding.loader.ui.ServerHud;

import net.openvoxel.client.ClientMain;
import net.openvoxel.client.SessionInfo;
import net.openvoxel.engine.VoxelEngine;
import net.openvoxel.engine.ui.ChatHud;
import net.openvoxel.engine.ui.GLUIRenderer;
import net.openvoxel.engine.ui.UIManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Side channel to a ModLoader server: control lines are ordinary chat messages that start with
 * {@link #PREFIX} and are consumed before they reach the chat. The client announces itself with
 * {@code /mlhello}; a ModLoader server answers with {@code hello}, its command list, the player's
 * game mode and the tab list. Vanilla servers just print "Unknown command", which is hidden.
 */
public final class Net {
    private Net() {}

    static final String PREFIX = "\u0001ML:";
    /** True once a ModLoader server answered: game mode changes then go through the server. */
    public static volatile boolean managed;
    static volatile String serverVersion = "";

    /**
     * ModLoader protocol version this client speaks (see the package documentation). Bump it, and the server's
     * {@code Protocol.VERSION}, whenever a message changes.
     */
    public static final int PROTOCOL = 2;
    /** Features this client can use when the server offers them. */
    public static final String FEATURES = "inv.drag,inv.collect,inv.pick,armor,craft.v2";
    /** Negotiated protocol: 0 no ModLoader server, 1 a 1.2 server (no handshake), 2+ from {@code ML:proto}. */
    public static volatile int protocol;
    private static volatile java.util.Set<String> features = java.util.Collections.emptySet();

    /** True when the server negotiated {@code feature}; otherwise the client falls back to native slot clicks. */
    public static boolean has(String feature) { return managed && protocol >= 2 && features.contains(feature); }
    static final List<String> SERVER_COMMANDS = new ArrayList<>();
    private static final List<String> TAB = new ArrayList<>(), TAB_NAMES = new ArrayList<>();
    private static String tabHeader = "", tabFooter = "";
    private static boolean helloSent;
    private static long helloNs;

    private static java.lang.reflect.Field integrated;

    /** Connected to a real server (singleplayer runs an integrated server, which does not count). */
    public static boolean multiplayer() {
        try {
            if (ClientMain.getNet() == null) return false;
            if (integrated == null) { integrated = ClientMain.class.getDeclaredField("integratedServer"); integrated.setAccessible(true); }
            return integrated.get(null) == null;
        } catch (Throwable t) { return false; }
    }

    public static void onWorldEnter(VoxelEngine e) {
        managed = false; serverVersion = ""; helloSent = false; protocol = 0; features = java.util.Collections.emptySet();
        SERVER_COMMANDS.clear(); TAB.clear(); TAB_NAMES.clear(); tabHeader = ""; tabFooter = "";
        helloNs = System.nanoTime();
    }

    public static void onWorldExit() {
        managed = false; helloSent = false; helloNs = 0; protocol = 0; features = java.util.Collections.emptySet(); TAB.clear(); TAB_NAMES.clear(); SERVER_COMMANDS.clear();
        com.happyuky7.openvoxelmoding.loader.crafting.ServerCrafting.clear();
        synchronized (COMPLETIONS) { COMPLETIONS.clear(); }
        REQUESTED.clear();
        ServerHud.reset();
    }

    private static boolean autorunDone;

    /**
     * Called every frame: sends the hello once the connection is up. Singleplayer too: its integrated
     * server runs the server mods (see IntegratedPlugins), ModLoader server included.
     */
    public static void tick(VoxelEngine e) {
        // helloNs is set when the world is entered (renderer up), so nothing is sent mid-join.
        if (helloNs == 0 || !e.isWorldActive() || ClientMain.getNet() == null) return;
        long since = System.nanoTime() - helloNs;
        if (!helloSent && since >= 1_500_000_000L) {          // let the join finish first
            helloSent = true;
            sendRaw(e, "/mlhello " + Agent.VERSION + " proto=" + PROTOCOL + " feat=" + FEATURES);
        }
        // Mod development: -Dml.autorun="/give apple 5;/gamemode creative" runs once after the first join.
        if (helloSent && !autorunDone && since >= 3_000_000_000L) {
            autorunDone = true;
            long delay = 0;
            for (String c : System.getProperty("ml.autorun", "").split(";")) if (!c.trim().isEmpty()) {
                String line = c.trim();
                System.out.println("[ModLoader] autorun: " + line);
                if (!com.happyuky7.openvoxelmoding.loader.command.ClientCommands.isClientCommand(line)) { sendRaw(e, line); continue; }
                // client commands run a bit later, after the server answered the ones before
                long at = delay += 1500;
                Thread t = new Thread(() -> {
                    try { Thread.sleep(at); } catch (InterruptedException ignored) { }
                    net.openvoxel.client.ClientMain.runOnMainThread(() -> com.happyuky7.openvoxelmoding.loader.command.ClientCommands.handle(line));
                }, "ml-autorun");
                t.setDaemon(true);
                t.start();
            }
        }
    }

    /** Sends chat straight to the server, bypassing client-side command handling. */
    public static void sendRaw(VoxelEngine e, String message) {
        try { Hooks.sendChatOrig(e, message); } catch (Throwable error) { System.err.println("[ModLoader] net send: " + error); }
    }

    /** Hook for every chat line; returns true when the line was a control message (not shown). */
    public static boolean handleLine(String text) {
        if (text == null) return false;
        if (text.startsWith("Unknown command: /mlhello")) return true;
        if (!text.startsWith(PREFIX)) return false;
        String body = text.substring(PREFIX.length());
        int sp = body.indexOf(' ');
        String cmd = sp < 0 ? body : body.substring(0, sp), arg = sp < 0 ? "" : body.substring(sp + 1);
        try {
            switch (cmd) {
                case "hello": managed = true; serverVersion = arg.trim(); if (protocol == 0) protocol = 1; System.out.println("[ModLoader] server has ModLoader " + serverVersion); break;
                case "proto": {
                    String[] f = arg.trim().split(" ", 2);
                    try { protocol = Math.min(PROTOCOL, Integer.parseInt(f[0])); } catch (NumberFormatException ex) { protocol = 1; }
                    java.util.Set<String> set = new java.util.LinkedHashSet<>();
                    if (f.length > 1) for (String s : f[1].split(",")) if (!s.trim().isEmpty() && FEATURES.contains(s.trim())) set.add(s.trim());
                    features = java.util.Collections.unmodifiableSet(set);
                    System.out.println("[ModLoader] protocol v" + protocol + " (client v" + PROTOCOL + "), features " + (set.isEmpty() ? "none" : String.join(",", set)));
                    break;
                }
                case "known": com.happyuky7.openvoxelmoding.loader.crafting.ServerCrafting.onKnown(arg); break;
                case "cmds": SERVER_COMMANDS.clear(); for (String c : arg.split(",")) if (!c.trim().isEmpty()) SERVER_COMMANDS.add(c.trim()); break;
                case "gm": applyGameMode(arg.trim()); break;
                case "armor": com.happyuky7.openvoxelmoding.loader.gameplay.Survival.onArmor(arg); break;
                // "give" is gone since 1.2.0: items are native and the server puts them in the inventory.
                case "title": {
                    String[] t = arg.split("\t", -1);
                    ServerHud.title(t.length > 0 ? t[0] : "", t.length > 1 ? t[1] : "", ticks(t, 2, 10), ticks(t, 3, 70), ticks(t, 4, 20));
                    break;
                }
                case "actionbar": ServerHud.actionBar(arg); break;
                case "recipes": com.happyuky7.openvoxelmoding.loader.crafting.ServerCrafting.onRecipes(arg); break;
                case "openui": com.happyuky7.openvoxelmoding.loader.crafting.ServerCrafting.onOpenUi(arg.trim()); break;
                case "sidebar": {
                    int tab = arg.indexOf('\t');
                    String head = tab < 0 ? arg : arg.substring(0, tab);
                    List<String> lines = new ArrayList<>();
                    if (tab >= 0) for (String l : arg.substring(tab + 1).split("\u0002", -1)) if (!l.isEmpty()) lines.add(l);
                    ServerHud.sidebar(head, lines);
                    break;
                }
                case "comp": {
                    int tab = arg.indexOf('\t');
                    String echo = tab < 0 ? arg : arg.substring(0, tab);
                    List<String> out = new ArrayList<>();
                    if (tab >= 0) for (String s : arg.substring(tab + 1).split("\u0002", -1)) if (!s.isEmpty()) out.add(s);
                    synchronized (COMPLETIONS) { COMPLETIONS.put(echo.trim(), out); }
                    Chat.serverCompletionsArrived();
                    break;
                }
                case "tab": {
                    String[] parts = arg.split("\t", -1);
                    tabHeader = parts.length > 0 ? lines(parts[0]) : "";
                    tabFooter = parts.length > 1 ? lines(parts[1]) : "";
                    TAB.clear(); TAB_NAMES.clear();
                    if (parts.length > 2) for (String n : parts[2].split(",")) if (!n.isEmpty()) TAB.add(n);
                    if (parts.length > 3) for (String n : parts[3].split(",")) if (!n.isEmpty()) TAB_NAMES.add(n);
                    break;
                }
                default: break;
            }
        } catch (Throwable error) { System.err.println("[ModLoader] control message: " + error); }
        return true;
    }

    private static int ticks(String[] parts, int i, int def) {
        try { return parts.length > i ? Integer.parseInt(parts[i].trim()) : def; } catch (NumberFormatException e) { return def; }
    }

    /** Server answers to {@code /mlcomplete}, keyed by the echoed "argIndex tokens...". */
    private static final java.util.Map<String, List<String>> COMPLETIONS = new java.util.HashMap<>();
    private static final java.util.Set<String> REQUESTED = new java.util.HashSet<>();

    /**
     * Suggestions for argument {@code argIndex} of a server command: cached answer, else null after
     * asking the server once (the popup refreshes when the answer arrives).
     */
    public static List<String> serverCompletions(String[] tokens) {
        if (!managed || tokens.length == 0) return null;
        int argIndex = tokens.length - 1;
        String key = (argIndex + " " + String.join(" ", tokens)).trim();
        synchronized (COMPLETIONS) {
            List<String> cached = COMPLETIONS.get(key);
            if (cached != null) return cached;
        }
        if (REQUESTED.add(key)) {
            VoxelEngine e = VoxelEngine.getEngine();
            if (e != null) sendRaw(e, "/mlcomplete " + key);
        }
        return null;
    }

    private static String lines(String s) { return s.replace('\u0002', '\n').replace("\\n", "\n"); }

    private static void applyGameMode(String mode) {
        String m = mode.equals("creative") ? "creative" : "survival";
        if (Settings.gameMode.equals(m)) return;
        GameMode.setLocal(m);
        ChatHud.addLine("&7" + Lang.t("gamemode.set", GameMode.label()));
    }

    /** Game mode request: a ModLoader server decides (op check); otherwise it is applied locally. */
    public static void requestGameMode(VoxelEngine e, String mode) {
        if (managed && e != null) sendRaw(e, "/gamemode " + mode);
        else { GameMode.setLocal(mode); ChatHud.addLine("&7" + Lang.t("gamemode.set", GameMode.label())); }
    }

    // ---- Tab list ----------------------------------------------------------------------

    /** Plain player names (for completion). */
    public static List<String> players() {
        if (managed && !TAB_NAMES.isEmpty()) return TAB_NAMES;
        if (managed && !TAB.isEmpty()) return TAB;
        if (multiplayer()) return Chat.playerNames();
        List<String> me = new ArrayList<>();
        SessionInfo s = ClientMain.getSession();
        me.add(s != null && s.username != null ? s.username : "Player");
        return me;
    }

    /** Minecraft-style player list while the key is held. 2D rendering must be set up. */
    public static void renderPlayerList(int w, int h) {
        List<String> names = managed && !TAB.isEmpty() ? TAB : players();
        if (names.isEmpty()) return;
        String header = managed ? tabHeader : (multiplayer() ? Lang.t("tablist.server") : Lang.t("tablist.singleplayer"));
        String footer = managed ? tabFooter : Lang.t("tablist.count", names.size());
        int cols = names.size() <= 10 ? 1 : names.size() <= 20 ? 2 : names.size() <= 40 ? 3 : 4;
        int rows = (names.size() + cols - 1) / cols;
        float colW = 0;
        for (String n : names) colW = Math.max(colW, GLUIRenderer.getTextWidth(n));
        colW += 28;
        float rowH = 22, pad = 10;
        String[] headerLines = header.isEmpty() ? new String[0] : header.split("\n", -1);
        String[] footerLines = footer.isEmpty() ? new String[0] : footer.split("\n", -1);
        float textW = 0;
        for (String l : headerLines) textW = Math.max(textW, GLUIRenderer.getTextWidth(l));
        for (String l : footerLines) textW = Math.max(textW, GLUIRenderer.getTextWidth(l));
        float lineH = 22;
        float width = Math.max(cols * colW + (cols - 1) * 4 + pad * 2, textW + pad * 2);
        width = Math.max(width, 220);
        float height = pad + headerLines.length * lineH + (headerLines.length > 0 ? 4 : 0) + rows * rowH + (footerLines.length > 0 ? 4 : 0) + footerLines.length * lineH + pad;
        float x = (w - width) / 2f, y = 10;
        GLUIRenderer.drawPanel(x, y, width, height, 0, 0, 0, 0.55f);
        float cy = y + pad;
        for (String l : headerLines) { Mc.centered(l, w / 2f, cy + 16, Mc.TEXT); cy += lineH; }
        if (headerLines.length > 0) cy += 4;
        float gx = x + (width - (cols * colW + (cols - 1) * 4)) / 2f;
        for (int i = 0; i < names.size(); i++) {
            int c = i / rows, r = i % rows;
            float nx = gx + c * (colW + 4), ny = cy + r * rowH;
            GLUIRenderer.drawPanel(nx, ny, colW, rowH - 2, 1, 1, 1, 0.12f);
            GLUIRenderer.drawPanel(nx + 4, ny + 4, 12, 12, 0.55f, 0.75f, 0.95f, 1f);   // head placeholder
            Mc.text(names.get(i), nx + 22, ny + 15, Mc.TEXT);
        }
        cy += rows * rowH;
        if (footerLines.length > 0) cy += 4;
        for (String l : footerLines) { Mc.centered(l, w / 2f, cy + 16, Mc.TEXT_DIM); cy += lineH; }
    }

    public static boolean listKeyDown() {
        return Keybinds.down(UIManager.get().getWindow(), "playerlist");
    }

    public static List<String> serverCommandNames() {
        return SERVER_COMMANDS.isEmpty() ? Arrays.asList(Chat.SERVER_COMMANDS) : SERVER_COMMANDS;
    }
}
