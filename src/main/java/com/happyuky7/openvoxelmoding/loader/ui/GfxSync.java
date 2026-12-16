package com.happyuky7.openvoxelmoding.loader.ui;

import net.openvoxel.engine.gfx.Gfx;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.lang.reflect.Field;
import java.util.Arrays;

/**
 * The game's OpenGL backend ({@code OpenGLGfx}) caches the bound program, VAO, textures and the
 * blend/depth/cull switches and skips every call that matches its cache. ModLoader draws mobs, tiles,
 * the hand and capes with raw OpenGL, so after that the cache can describe a state OpenGL no longer has:
 * the next {@code Texture.bind()} is skipped and the game draws with whatever texture ModLoader left bound
 * (native item drops vanished under the alpha test, the arm showed another texture).
 *
 * <p>{@link #resync()} reads the real state back into the cache and forgets every texture binding, so
 * the next bind of each texture really happens. Cheap (a dozen glGet calls), called around ModLoader's
 * raw drawing and before the game renders the world.
 */
public final class GfxSync {
    private GfxSync() {}

    private static Field blend, depth, cull, scissor, polyOff, depthMask, lequal, program, vao, unit, boundTex, boundArray, lastUniProg;
    private static boolean ready, failed;

    private static Field f(Class<?> c, String name) throws NoSuchFieldException {
        Field field = c.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static boolean init(Object gfx) {
        if (ready) return true;
        if (failed) return false;
        try {
            Class<?> c = gfx.getClass();
            blend = f(c, "stBlend"); depth = f(c, "stDepthTest"); cull = f(c, "stCull"); scissor = f(c, "stScissor");
            polyOff = f(c, "stPolyOff"); depthMask = f(c, "stDepthMask"); lequal = f(c, "stLequal");
            program = f(c, "stProgram"); vao = f(c, "stVao"); unit = f(c, "stActiveUnit");
            boundTex = f(c, "stBoundTex"); boundArray = f(c, "stBoundArrayTex"); lastUniProg = f(c, "lastUniProg");
            ready = true;
        } catch (Throwable error) {
            failed = true;
            System.err.println("[ModLoader] GL state sync unavailable: " + error);
        }
        return ready;
    }

    /** Copies the real OpenGL state into the game's state cache (OpenGL backend only). */
    public static void resync() {
        Gfx gfx;
        try { gfx = Gfx.get(); } catch (Throwable error) { return; }
        if (gfx == null || !"OpenGLGfx".equals(gfx.getClass().getSimpleName()) || !init(gfx)) return;
        try {
            blend.setBoolean(gfx, GL11.glIsEnabled(GL11.GL_BLEND));
            depth.setBoolean(gfx, GL11.glIsEnabled(GL11.GL_DEPTH_TEST));
            cull.setBoolean(gfx, GL11.glIsEnabled(GL11.GL_CULL_FACE));
            scissor.setBoolean(gfx, GL11.glIsEnabled(GL11.GL_SCISSOR_TEST));
            polyOff.setBoolean(gfx, GL11.glIsEnabled(GL11.GL_POLYGON_OFFSET_FILL));
            depthMask.setBoolean(gfx, GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK));
            lequal.setBoolean(gfx, GL11.glGetInteger(GL11.GL_DEPTH_FUNC) == GL11.GL_LEQUAL);
            int prog = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            if (program.getInt(gfx) != prog) { program.setInt(gfx, prog); lastUniProg.set(gfx, null); }
            vao.setInt(gfx, GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING));
            unit.setInt(gfx, GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE) - GL13.GL_TEXTURE0);
            Arrays.fill((long[]) boundTex.get(gfx), -1L);
            boundArray.setLong(gfx, -1L);
        } catch (Throwable error) {
            failed = true; ready = false;
            System.err.println("[ModLoader] GL state sync failed: " + error);
        }
    }

    /** Binds a 2D texture on unit 0 for raw OpenGL drawing, whatever the game's cache believes. */
    public static void bind(net.openvoxel.engine.rendering.Texture texture) {
        texture.bind();                                   // uploads pending pixels, updates the cache
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, (int) texture.handle());
    }
}
