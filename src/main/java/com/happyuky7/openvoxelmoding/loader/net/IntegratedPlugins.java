package com.happyuky7.openvoxelmoding.loader.net;

import com.happyuky7.openvoxelmoding.loader.core.Agent;

import net.openvoxel.server.GameServer;
import net.openvoxel.server.api.PluginManager;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Server mods in singleplayer.
 *
 * <p>The 0.0.8-Debug integrated server (the one singleplayer and "open to LAN" run) never loads
 * plugins; only a dedicated server does. ModLoader enables them right before the integrated
 * server starts listening, from {@code <instance>/plugins/}, so server mods (HungerGames...) behave
 * the same in singleplayer and online. The registry of native items they add is then sent to the
 * local player like on any server. The game's own {@code stop()} disables them again.
 *
 * <p>The ModLoader server core jar goes in {@code <instance>/server/} (not in plugins/), exactly
 * like on a dedicated server where it runs from the class path: it is appended to the system
 * class path and its own {@code CorePlugin.install} writes the {@code plugins/ModLoader-core.jar}
 * descriptor, so plugins can {@code depend: [ModLoader]} and use its API.
 */
public final class IntegratedPlugins {
    private IntegratedPlugins() {}

    public static Path dir() { return Agent.instanceDir().resolve("plugins"); }

    /** Where the ModLoader server core jar lives for singleplayer. */
    public static Path coreDir() { return Agent.instanceDir().resolve("server"); }

    private static boolean coreInstalled;

    /** Puts the server core (a jar with META-INF/modloader/plugin.yml) on the class path once, then lets it write its descriptor stub. */
    private static void installCore(Path plugins) throws Exception {
        if (coreInstalled) return;
        Path dir = coreDir();
        Files.createDirectories(dir);
        java.io.File core = null;
        try (java.util.stream.Stream<Path> jars = Files.list(dir)) {
            for (Path p : (Iterable<Path>) jars.filter(f -> f.toString().endsWith(".jar")).sorted()::iterator) {
                try (java.util.jar.JarFile jar = new java.util.jar.JarFile(p.toFile())) {
                    if (jar.getEntry("META-INF/modloader/plugin.yml") != null) core = p.toFile();
                }
            }
        }
        if (core == null) { System.out.println("[ModLoader] no ModLoader server core in " + dir + " (server mods that depend on ModLoader will not load)"); return; }
        if (Agent.instrumentation == null) throw new IllegalStateException("agent instrumentation unavailable");
        Agent.instrumentation.appendToSystemClassLoaderSearch(new java.util.jar.JarFile(core));
        // Integrated.prepare(pluginsDir): descriptor stub + block entity types; older cores only have CorePlugin.install.
        ClassLoader system = ClassLoader.getSystemClassLoader();
        java.lang.reflect.Method prepare;
        try { prepare = Class.forName("com.happyuky7.openvoxelmoding.server.boot.Integrated", true, system).getDeclaredMethod("prepare", java.io.File.class); }
        catch (ClassNotFoundException old) { prepare = Class.forName("com.happyuky7.openvoxelmoding.server.boot.CorePlugin", true, system).getDeclaredMethod("install", java.io.File.class); }
        prepare.setAccessible(true);
        prepare.invoke(null, plugins.toFile());
        coreInstalled = true;
        System.out.println("[ModLoader] server core " + core.getName() + " on the class path for singleplayer");
    }

    public static void enable(GameServer server) {
        try {
            Path dir = dir();
            Files.createDirectories(dir);
            try { installCore(dir); } catch (Throwable error) { System.err.println("[ModLoader] server core: " + error); }
            net.openvoxel.server.PluginManagerImpl plugins = new net.openvoxel.server.PluginManagerImpl();
            server.enablePlugins(plugins);
            plugins.loadAll(dir.toFile(), server.pluginApi());
            int n = plugins.getPlugins().size();
            System.out.println("[ModLoader] singleplayer server mods: " + n + " loaded from " + dir
                    + (n == 0 ? " (drop server mod jars, e.g. the ModLoader server jar, in that folder)" : ""));
        } catch (Throwable error) {
            System.err.println("[ModLoader] could not enable server mods in singleplayer: " + error);
            error.printStackTrace();
        }
    }

    /** Folder shown to the user. */
    public static File folder() { return dir().toFile(); }
}
