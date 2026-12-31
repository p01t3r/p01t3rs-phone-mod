package dev.p01t3rearth;

import com.google.gson.Gson;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** A mob's model from Blockbench: boxes on bones, and their animations (made from models/*.bbmodel by data/models.py). */
public final class Model {
    private static final class Box {
        float[] origin, rotation, f, t;
        Map<String, float[]> faces;
    }

    private static final class Bone {
        String name;
        int parent;
        float[] origin, rotation;
        Box[] boxes;
    }

    /** Each channel's keys: time, x, y, z, and how it goes on to the next (0 straight, 1 smooth, 2 jumps). */
    private static final class Track {
        float[][] position, rotation, scale;
    }

    private static final class Anim {
        float length;
        String loop;
        Map<Integer, Track> bones;
    }

    private String[] textures;
    private float height;
    private Bone[] bones;
    private Map<String, Anim> animations;
    public transient Identifier texture, icon, outline, shiny, shinyIcon;   // shiny: null while it has no such texture

    private static final Map<String, Model> LOADED = new HashMap<>();

    /** The model for a species, or null while it hasn't got one. */
    public static Model of(Dex.Species s) {
        if (LOADED.containsKey(s.name)) return LOADED.get(s.name);
        String file = s.name.toLowerCase(Locale.ROOT).replace(' ', '_');
        Model m = null;
        try (InputStream in = Model.class.getResourceAsStream("/assets/" + Earth.ID + "/mobs/" + file + ".json")) {
            if (in != null) {
                m = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), Model.class);
                m.texture = Identifier.fromNamespaceAndPath(Earth.ID, "textures/mob/" + m.textures[0]);
                m.icon = Identifier.fromNamespaceAndPath(Earth.ID, "textures/mob_icon/" + file + ".png");
                m.outline = Identifier.fromNamespaceAndPath(Earth.ID, "textures/mob_icon/" + file + "_outline.png");
                for (String t : m.textures) if (t.contains("shiny")) {
                    m.shiny = Identifier.fromNamespaceAndPath(Earth.ID, "textures/mob/" + t);
                    m.shinyIcon = Identifier.fromNamespaceAndPath(Earth.ID, "textures/mob_icon/" + file + "_shiny.png");
                }
            }
        } catch (Exception e) {
            m = null;
            Earth.LOG.warn("Couldn't read the model of {}: {}", s.name, e.toString());
        }
        LOADED.put(s.name, m);
        return m;
    }

    /** The picture of a species on the phone. */
    private static final Identifier EGG = Identifier.withDefaultNamespace("textures/block/dragon_egg.png");

    public static Identifier icon(Dex.Species s) {
        if (s != null && s.egg()) return EGG;
        Model m = s == null ? null : of(s);
        return m == null ? World.MOB : m.icon;
    }

    public static Identifier icon(Dex.Species s, boolean shiny) {
        return shiny && hasShiny(s) ? of(s).shinyIcon : icon(s);
    }

    private static final Identifier UNKNOWN = Identifier.fromNamespaceAndPath(Earth.ID, "textures/mob_icon/unknown.png");

    /** Its outline in grey, for one you don't know yet. */
    public static Identifier outline(Dex.Species s) {
        Model m = of(s);
        return m == null ? UNKNOWN : m.outline;
    }

    public static Identifier icon(Mon m) {
        return icon(m.dex(), m.shiny);
    }

    /** Only mobs with a texture for it can be shiny. */
    static boolean hasShiny(Dex.Species s) {
        Model m = of(s);
        return m != null && m.shiny != null;
    }

    Identifier skin(boolean want) {
        return want && shiny != null ? shiny : texture;
    }

    /** How tall it stands (with its idle), in blocks. */
    public float height() {
        return height;
    }

    public boolean has(String anim) {
        return animations.containsKey(anim);
    }

    public float length(String anim) {
        Anim a = animations.get(anim);
        return a == null ? 0 : a.length;
    }

    /** What it's doing: one animation at a time (in seconds), going over into another by {@code mix}; {@code down}: how far it has sunk to sit. */
    public record Pose(String anim, float time, String to, float toTime, float mix, float down) {
        public static Pose of(String anim, float time) {
            return new Pose(anim, time, null, 0, 0, 0);
        }
    }

    private static float at(float[][] keys, int axis, float t, float none) {
        if (keys == null || keys.length == 0) return none;
        int n = 0;
        while (n < keys.length && keys[n][0] <= t) n++;
        if (n == 0) return keys[0][axis];
        if (n == keys.length) return keys[n - 1][axis];
        float[] a = keys[n - 1], b = keys[n];
        float k = (t - a[0]) / Math.max(1e-4F, b[0] - a[0]);
        if (a[4] == 2) return a[axis];
        if (a[4] == 0 && b[4] == 0) return a[axis] + (b[axis] - a[axis]) * k;
        float p1 = a[axis], p2 = b[axis], p0 = n > 1 ? keys[n - 2][axis] : p1, p3 = n + 1 < keys.length ? keys[n + 1][axis] : p2;
        float v0 = (p2 - p0) / 2, v1 = (p3 - p1) / 2;
        return (2 * p1 - 2 * p2 + v0 + v1) * k * k * k + (-3 * p1 + 3 * p2 - 2 * v0 - v1) * k * k + v0 * k + p1;
    }

    /** The nine numbers of a bone in an animation: position, rotation, scale. */
    private void read(String name, float time, int bone, float[] out) {
        Anim a = name == null ? null : animations.get(name);
        Track t = a == null ? null : a.bones.get(bone);
        float at = a == null ? 0 : "loop".equals(a.loop) ? time - (float) Math.floor(time / a.length) * a.length : Math.min(time, a.length);
        for (int i = 0; i < 3; i++) {
            out[i] = t == null ? 0 : at(t.position, i + 1, at, 0);
            out[3 + i] = t == null ? 0 : at(t.rotation, i + 1, at, 0);
            out[6 + i] = t == null ? 1 : at(t.scale, i + 1, at, 1);
        }
    }

    private static Quaternionf turn(float x, float y, float z) {
        return new Quaternionf().rotationZYX((float) Math.toRadians(z), (float) Math.toRadians(y), (float) Math.toRadians(x));
    }

    /** Where each bone is, in blocks from the feet, the model facing south like a mob with yaw 0. */
    Matrix4f[] place(Pose pose) {
        Matrix4f[] out = new Matrix4f[bones.length];
        float[] a = new float[9], b = new float[9];
        for (int i = 0; i < bones.length; i++) {
            Bone n = bones[i];
            read(pose.anim, pose.time, i, a);
            if (pose.mix > 0) {
                read(pose.to, pose.toTime, i, b);
                for (int k = 0; k < 9; k++) a[k] += (b[k] - a[k]) * pose.mix;
            }
            if (n.parent < 0) a[1] *= 1 - pose.down;   // sitting: down from where it hovers
            Matrix4f m = n.parent < 0 ? new Matrix4f().rotateY((float) Math.PI).scale(1 / 16F) : new Matrix4f(out[n.parent]);
            out[i] = m.translate(n.origin[0] + a[0], n.origin[1] + a[1], n.origin[2] + a[2])
                    .rotate(turn(n.rotation[0] + a[3], n.rotation[1] + a[4], n.rotation[2] + a[5]))
                    .scale(a[6], a[7], a[8]).translate(-n.origin[0], -n.origin[1], -n.origin[2]);
        }
        return out;
    }

    void draw(PoseStack.Pose p, VertexConsumer buf, Matrix4f[] placed, int light, int overlay) {
        for (int i = 0; i < bones.length; i++) for (Box x : bones[i].boxes) {
            Matrix4f m = new Matrix4f(placed[i]).translate(x.origin[0], x.origin[1], x.origin[2]).rotate(turn(x.rotation[0], x.rotation[1], x.rotation[2]))
                    .translate(-x.origin[0], -x.origin[1], -x.origin[2]);
            float x0 = x.f[0], y0 = x.f[1], z0 = x.f[2], x1 = x.t[0], y1 = x.t[1], z1 = x.t[2];
            side(p, buf, m, x.faces.get("north"), light, overlay, 0, 0, -1, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0);
            side(p, buf, m, x.faces.get("south"), light, overlay, 0, 0, 1, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
            side(p, buf, m, x.faces.get("east"), light, overlay, 1, 0, 0, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1);
            side(p, buf, m, x.faces.get("west"), light, overlay, -1, 0, 0, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
            side(p, buf, m, x.faces.get("up"), light, overlay, 0, 1, 0, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0);
            side(p, buf, m, x.faces.get("down"), light, overlay, 0, -1, 0, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
        }
    }

    /** One side: bottom left, bottom right, top right, top left as seen from outside. */
    private static void side(PoseStack.Pose p, VertexConsumer buf, Matrix4f m, float[] uv, int light, int overlay, float nx, float ny, float nz, float... c) {
        if (uv == null) return;
        org.joml.Vector3f v = new org.joml.Vector3f(), n = m.transformDirection(new org.joml.Vector3f(nx, ny, nz)).normalize();
        for (int i = 0; i < 4; i++) {
            m.transformPosition(v.set(c[i * 3], c[i * 3 + 1], c[i * 3 + 2]));
            buf.addVertex(p, v.x, v.y, v.z).setColor(-1).setUv(i == 0 || i == 3 ? uv[0] : uv[2], i < 2 ? uv[3] : uv[1]).setOverlay(overlay).setLight(light).setNormal(p, n.x, n.y, n.z);
        }
    }
}
