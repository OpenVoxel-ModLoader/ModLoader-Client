package com.happyuky7.openvoxelmoding.loader.command;

import com.happyuky7.openvoxelmoding.loader.Lang;
import com.happyuky7.openvoxelmoding.loader.ModContext;
import com.happyuky7.openvoxelmoding.loader.gameplay.Mobs;
import com.happyuky7.openvoxelmoding.loader.ui.BuiltinUI;
import com.happyuky7.openvoxelmoding.loader.audio.Music;

import com.happyuky7.openvoxelmoding.loader.core.Settings;
import com.happyuky7.openvoxelmoding.loader.cosmetics.Skins;
import com.happyuky7.openvoxelmoding.loader.gameplay.Cheats;
import com.happyuky7.openvoxelmoding.loader.gameplay.GameMode;

import net.openvoxel.engine.ui.ChatHud;

import java.util.*;

/** Client-side chat commands handled before the message reaches the server. Mods can register their own. */
public final class ClientCommands {
    private ClientCommands() {}

    static final class Command {
        final String name, description; final ModContext.CommandHandler handler;
        Command(String name, String description, ModContext.CommandHandler handler) { this.name = name; this.description = description; this.handler = handler; }
    }

    private static final Map<String, Command> COMMANDS = new LinkedHashMap<>();

    public static void register(String name, String description, ModContext.CommandHandler handler) {
        COMMANDS.put(name.toLowerCase(), new Command(name.toLowerCase(), description, handler));
    }

    public static Set<String> names() { return COMMANDS.keySet(); }

    static {
        register("gamemode", "<creative|survival> - switch game mode (double-tap space to fly)", args -> {
            if (args.length < 1) { ChatHud.addLine("&cUsage: /gamemode <creative|survival>"); return; }
            if (!Cheats.allowed()) { ChatHud.addLine("&c" + Lang.t("cheats.off")); return; }
            String m = args[0].toLowerCase();
            if (m.equals("c") || m.equals("creative") || m.equals("1")) GameMode.set("creative");
            else if (m.equals("s") || m.equals("survival") || m.equals("0")) GameMode.set("survival");
            else ChatHud.addLine("&cUnknown game mode: " + args[0]);
        });
        register("gm", "alias of /gamemode", args -> COMMANDS.get("gamemode").handler.run(args));
        register("fly", "toggle flight in creative", args -> {
            if (!Settings.isCreative()) ChatHud.addLine("&cFlight is only available in creative mode");
            else { GameMode.flying = !GameMode.flying; ChatHud.addLine("&7Flight " + (GameMode.flying ? "&aenabled" : "&cdisabled")); }
        });
        register("skin", "<reload|upload|model> - local skin.png / publish to open-voxel.net", args -> {
            String sub = args.length > 0 ? args[0].toLowerCase() : "reload";
            if (sub.equals("reload")) ChatHud.addLine("&7" + Skins.reloadLocal());
            else if (sub.equals("upload")) async(() -> ChatHud.addLine("&7" + Skins.uploadSkin()));
            else if (sub.equals("model")) async(() -> ChatHud.addLine("&7" + Skins.uploadModel()));
            else ChatHud.addLine("&cUsage: /skin <reload|upload|model>");
        });
        // /give and /clear are server commands now: the inventory is the server's (native items).
        register("lang", "<code> - switch language (en_us, es_es, ...)", args -> {
            if (args.length < 1) { ChatHud.addLine("&7Languages: &e" + String.join(", ", Lang.available().keySet())); return; }
            Settings.language = args[0];
            Lang.load(args[0]);
            Settings.save();
            ChatHud.addLine("&7Language: &e" + Lang.available().getOrDefault(args[0], args[0]));
        });
        register("music", "<play|next|stop|list|reload> - background music from client/instance/music/*.wav", args -> {
            String sub = args.length > 0 ? args[0].toLowerCase() : "list";
            switch (sub) {
                case "play": Music.start(); ChatHud.addLine(Music.list().isEmpty() ? "&cNo .wav files in " + Music.dir() : "&7Playing: &e" + Music.current()); break;
                case "next": Music.next(); ChatHud.addLine("&7Next track"); break;
                case "stop": Music.stop(); ChatHud.addLine("&7Music stopped"); break;
                case "reload": Music.reload(); BuiltinUI.sound().rescan(); ChatHud.addLine("&7Reloaded " + Music.list().size() + " track(s) and the sound pack"); break;
                default: ChatHud.addLine("&7Tracks (" + Music.list().size() + "): &e" + String.join(", ", Music.list()) + (Music.isPlaying() ? " &7now: &a" + Music.current() : ""));
            }
        });
        register("mobs", "<on|off|clear|count|spawn [pig|zombie]> - client-side mobs", args -> {
            String sub = args.length > 0 ? args[0].toLowerCase() : "count";
            switch (sub) {
                case "spawn": {
                    net.openvoxel.engine.VoxelEngine e = net.openvoxel.engine.VoxelEngine.getEngine();
                    String kind = args.length > 1 ? args[1].toLowerCase() : "pig";
                    if (e == null || e.getCamera() == null) return;
                    Mobs.Kind k = kind.startsWith("z") ? Mobs.Kind.ZOMBIE : Mobs.Kind.PIG;
                    Mobs.spawnInFront(e, k);
                    ChatHud.addLine("&7Spawned &e" + k.label());
                    break;
                }
                case "on": Mobs.enabled = true; ChatHud.addLine("&7Mobs &aenabled"); break;
                case "off": Mobs.enabled = false; Mobs.clear(); ChatHud.addLine("&7Mobs &cdisabled"); break;
                case "clear": Mobs.clear(); ChatHud.addLine("&7Mobs removed"); break;
                default: ChatHud.addLine("&7Mobs nearby: &e" + Mobs.count() + (Mobs.enabled ? "" : " &c(disabled)"));
            }
        });
        register("mlinv", "debug: print the native inventory (slot, item, count, id) to the log", args -> {
            net.openvoxel.engine.entity.PlayerEntity p = com.happyuky7.openvoxelmoding.loader.item.NativeInventory.player();
            if (p == null || p.inventory() == null) return;
            net.openvoxel.engine.item.Inventory inv = p.inventory();
            int n = 0;
            for (int i = 0; i < inv.size(); i++) {
                net.openvoxel.engine.item.ItemStack s = inv.get(i);
                if (s == null || s.material() == null) continue;
                System.out.println("[ModLoader] inv " + i + ": " + s.material().itemName() + " x" + s.count() + " id=" + s.material().id() + " tex=" + s.material().texturePath());
                n++;
            }
            System.out.println("[ModLoader] inv: " + n + " stack(s), hand slot " + p.hotbarSelection());
            ChatHud.addLine("&7Inventory written to the log (" + n + " stacks)");
        });
        register("chelp", "list client commands", args -> help());
    }

    private static void help() {
        ChatHud.addLine("&e--- ModLoader client commands ---");
        for (Command c : COMMANDS.values()) ChatHud.addLine("&a/" + c.name + " &7" + c.description);
        ChatHud.addLine("&7Colors: &0&&0 &1&&1 &2&&2 &3&&3 &4&&4 &5&&5 &6&&6 &7&&7 &8&&8 &9&&9 &a&&a &b&&b &c&&c &d&&d &e&&e &f&&f &#ff8800&&#rrggbb");
        ChatHud.addLine("&7Chat: Tab completes, Up/Down history, wheel or PageUp/PageDown scrolls");
    }

    /** True if {@code line} is a command this client handles itself (e.g. {@code /mlinv}). */
    public static boolean isClientCommand(String line) {
        if (line == null || !line.startsWith("/")) return false;
        String[] a = line.substring(1).trim().split("\\s+");
        return a.length > 0 && COMMANDS.containsKey(a[0].toLowerCase());
    }

    /** Returns true when the message was fully handled client-side. */
    public static boolean handle(String message) {
        String[] a = message.substring(1).trim().split("\\s+");
        if (a.length == 0 || a[0].isEmpty()) return false;
        String name = a[0].toLowerCase();
        String[] args = Arrays.copyOfRange(a, 1, a.length);
        if (name.equals("help")) { help(); return false; } // the server adds its own list
        Command c = COMMANDS.get(name);
        if (c == null) return false;
        try { c.handler.run(args); } catch (Throwable error) { ChatHud.addLine("&cCommand failed: " + error.getMessage()); }
        return true;
    }

    private static void async(Runnable task) {
        Thread t = new Thread(task, "ModLoader-command");
        t.setDaemon(true);
        t.start();
    }
}
