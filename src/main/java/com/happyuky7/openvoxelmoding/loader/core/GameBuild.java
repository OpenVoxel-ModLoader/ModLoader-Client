package com.happyuky7.openvoxelmoding.loader.core;

import com.happyuky7.openvoxelmoding.loader.Lang;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which game build is running, read at runtime so it is right for whatever jar the launcher started.
 *
 * <p>Since 0.0.8-Debug the game has no numeric network protocol any more: client and server compare
 * the game version ({@code build.properties} game.version, see {@code net.openvoxel.engine.EngineVersion})
 * and the server kicks a different build with a clear message of its own.
 */
public final class GameBuild {
    private GameBuild() {}

    /** The build ModLoader targets. */
    public static final String TARGET = "0.0.8-Debug";
    private static String id;

    /** Game version, e.g. {@code 0.0.8-Debug}: the jar's own version, else {@code versions/<id>/} in the class path. */
    public static String id() {
        if (id == null) {
            try {
                String v = (String) Class.forName("net.openvoxel.engine.EngineVersion").getMethod("get").invoke(null);
                if (v != null && !v.isEmpty() && !v.equals("unknown")) return id = v;
            } catch (Throwable ignored) { }
            String cp = System.getProperty("java.class.path", "") + ";" + System.getProperty("sun.java.command", "");
            Matcher m = Pattern.compile("versions[\\\\/]([^\\\\/;:]+)[\\\\/]").matcher(cp);
            if (m.find()) id = m.group(1);
            else {
                Matcher j = Pattern.compile("openvoxel-([0-9][^\\\\/;:]*?)\\.jar").matcher(cp);
                id = j.find() ? j.group(1) : "unknown";
            }
        }
        return id;
    }

    /** True when the running jar is the build ModLoader was made for. */
    public static boolean isTarget() { return TARGET.equals(id()); }

    /** Human readable explanation for a connection error, or null to keep the game's text. */
    static String[] explain(String title, String message) {
        String m = message == null ? "" : message;
        String low = m.toLowerCase(Locale.ROOT);
        String original = "\n\n(" + m.replaceFirst("^kicked: ", "") + ")";
        // 0.0.8-Debug servers explain a version mismatch themselves ("This server runs ... game version"):
        // keep their text. Older builds only said "protocol mismatch".
        if (low.contains("game version") || low.contains("different build")) return null;
        if (low.contains("protocol"))
            return new String[]{Lang.t("kick.protocol.title"), (isTarget()
                    ? Lang.t("kick.protocol.server", id())
                    : Lang.t("kick.protocol", id(), TARGET)) + original};
        if (low.contains("invalid session") || low.contains("not authenticated") || low.contains("session"))
            return new String[]{title, Lang.t("kick.session") + original};
        if (low.contains("server full") || low.contains("server is full"))
            return new String[]{title, Lang.t("kick.full") + original};
        if (low.contains("connection refused"))
            return new String[]{title, Lang.t("kick.refused") + original};
        if (low.contains("timed out"))
            return new String[]{title, Lang.t("kick.timeout") + original};
        if (low.contains("unknownhost") || low.contains("unknown host") || low.contains("nodename nor servname"))
            return new String[]{title, Lang.t("kick.unknownHost") + original};
        return null;
    }
}
