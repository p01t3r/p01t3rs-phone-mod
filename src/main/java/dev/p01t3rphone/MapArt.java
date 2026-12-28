package dev.p01t3rphone;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPOutputStream;

/**
 * Map art: the 16 carpet colours exactly as a map shows them on flat ground, a picture turned into them (dithered),
 * and the finished 128 x 128 written out as a Litematica schematic of carpets on a floor.
 */
final class MapArt {
    static final int SIZE = 128;
    /** Carpet names, in the same order as Paint's dye palette. */
    static final String[] NAMES = {"white", "light_gray", "gray", "black", "brown", "red", "orange", "yellow",
            "lime", "green", "cyan", "light_blue", "blue", "purple", "magenta", "pink"};
    /** Each carpet's map colour (from the game's MapColor), before shading. */
    private static final int[] BASE = {0xFFFFFF, 0x999999, 0x4C4C4C, 0x191919, 0x664C33, 0x993333, 0xD87F33, 0xE5E533,
            0x7FCC19, 0x667F33, 0x4C7F99, 0x6699D8, 0x334CB2, 0x7F3FB2, 0xB24CD8, 0xF27FA5};
    /** As the map shows them: flat ground is the "normal" shade, 220 / 255 of the colour. */
    static final int[] COLORS = new int[16];

    static {
        for (int i = 0; i < 16; i++) {
            int c = BASE[i], r = (c >> 16 & 255) * 220 / 255, g = (c >> 8 & 255) * 220 / 255, b = (c & 255) * 220 / 255;
            COLORS[i] = 0xFF000000 | r << 16 | g << 8 | b;
        }
    }

    private MapArt() {
    }

    /** Which carpet a pixel is (-1 for empty, or a colour that isn't one). */
    static int carpet(int argb) {
        if (argb == 0) return -1;
        for (int i = 0; i < 16; i++) if (COLORS[i] == (argb | 0xFF000000)) return i;
        return -1;
    }

    /** The nearest carpet colour, by how different it looks (red / green / blue weighted for the eye). */
    static int nearest(int r, int g, int b) {
        int best = 0;
        long bestD = Long.MAX_VALUE;
        for (int i = 0; i < 16; i++) {
            int c = COLORS[i];
            int dr = r - (c >> 16 & 255), dg = g - (c >> 8 & 255), db = b - (c & 255);
            long d = 2L * dr * dr + 4L * dg * dg + 3L * db * db;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /**
     * A picture (128 x 128 ARGB, 0 = empty) in carpet colours, error-diffused (Floyd-Steinberg) so in-between
     * shades come out as fine patterns. Colours already exactly a carpet stay as they are.
     */
    static int[] dither(int[] src) {
        int n = SIZE;
        float[] r = new float[n * n], g = new float[n * n], b = new float[n * n];
        for (int i = 0; i < n * n; i++) {
            r[i] = src[i] >> 16 & 255;
            g[i] = src[i] >> 8 & 255;
            b[i] = src[i] & 255;
        }
        int[] out = new int[n * n];
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++) {
                int i = y * n + x;
                if (src[i] == 0) continue;   // see-through stays empty
                int k = nearest(clamp(r[i]), clamp(g[i]), clamp(b[i]));
                int c = COLORS[k];
                out[i] = c;
                float er = r[i] - (c >> 16 & 255), eg = g[i] - (c >> 8 & 255), eb = b[i] - (c & 255);
                spread(r, g, b, src, n, x + 1, y, er, eg, eb, 7 / 16F);
                spread(r, g, b, src, n, x - 1, y + 1, er, eg, eb, 3 / 16F);
                spread(r, g, b, src, n, x, y + 1, er, eg, eb, 5 / 16F);
                spread(r, g, b, src, n, x + 1, y + 1, er, eg, eb, 1 / 16F);
            }
        return out;
    }

    private static void spread(float[] r, float[] g, float[] b, int[] src, int n, int x, int y, float er, float eg, float eb, float k) {
        if (x < 0 || x >= n || y >= n) return;
        int i = y * n + x;
        if (src[i] == 0) return;
        r[i] += er * k;
        g[i] += eg * k;
        b[i] += eb * k;
    }

    private static int clamp(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }

    // ------------------------------------------------------------------ Litematica schematic

    /**
     * Writes the art as a .litematic: carpets on a floor of {@code floor} (a block id), plus one more row of floor
     * along the north edge so the top row of the map shades like the rest. Empty pixels have floor but no carpet.
     * With {@code floor} null: just the carpets (for ground you've already flattened).
     */
    static void writeLitematic(int[] px, Path file, String name, String floor, int dataVersion) throws IOException {
        boolean withFloor = floor != null;
        int X = SIZE, Y = withFloor ? 2 : 1, Z = withFloor ? SIZE + 1 : SIZE;   // with a floor, z = 0 is the extra north row
        int north = withFloor ? 1 : 0, carpetY = withFloor ? 1 : 0;
        List<String> palette = new ArrayList<>(List.of("minecraft:air"));
        if (withFloor) palette.add(floor);
        int[] carpetIndex = new int[16];
        for (int i = 0; i < 16; i++) carpetIndex[i] = -1;
        int[] states = new int[X * Y * Z];
        int blocks = 0;
        for (int z = 0; z < Z; z++)
            for (int x = 0; x < X; x++) {
                if (withFloor) {
                    states[(0 * Z + z) * X + x] = 1;   // the floor
                    blocks++;
                    if (z == 0) continue;
                }
                int k = carpet(px[(z - north) * SIZE + x]);
                if (k < 0) continue;
                if (carpetIndex[k] < 0) {
                    carpetIndex[k] = palette.size();
                    palette.add("minecraft:" + NAMES[k] + "_carpet");
                }
                states[(carpetY * Z + z) * X + x] = carpetIndex[k];
                blocks++;
            }
        int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
        long[] packed = new long[(int) ((long) states.length * bits + 63) / 64];
        for (int i = 0; i < states.length; i++) {   // tightly packed: a value may run across two longs
            long v = states[i];
            int start = i * bits, li = start >> 6, off = start & 63;
            packed[li] |= v << off;
            if (off + bits > 64) packed[li + 1] |= v >>> (64 - off);
        }
        long now = System.currentTimeMillis();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream o = new DataOutputStream(bytes)) {
            Nbt n = new Nbt(o);
            n.begin(10, "");
            n.integer("MinecraftDataVersion", dataVersion);
            n.integer("Version", 6);
            n.integer("SubVersion", 1);
            n.begin(10, "Metadata");
            n.string("Name", name);
            String author = "";
            try {
                author = net.minecraft.client.Minecraft.getInstance().getUser().getName();
            } catch (Throwable ignored) {
            }
            n.string("Author", author);
            n.string("Description", "Map art from p01t3r's Phone");
            n.integer("RegionCount", 1);
            n.integer("TotalVolume", X * Y * Z);
            n.integer("TotalBlocks", blocks);
            n.longValue("TimeCreated", now);
            n.longValue("TimeModified", now);
            n.vec("EnclosingSize", X, Y, Z);
            n.end();
            n.begin(10, "Regions");
            n.begin(10, name);
            n.vec("Position", 0, 0, 0);
            n.vec("Size", X, Y, Z);
            n.list("BlockStatePalette", 10, palette.size());
            for (String b : palette) {
                n.string("Name", b);
                n.end();
            }
            n.longArray("BlockStates", packed);
            n.list("TileEntities", 10, 0);
            n.list("Entities", 10, 0);
            n.list("PendingBlockTicks", 10, 0);
            n.list("PendingFluidTicks", 10, 0);
            n.end();   // the region
            n.end();   // Regions
            n.end();   // root
        }
        Files.createDirectories(file.getParent());
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(file))) {
            bytes.writeTo(out);
        }
    }

    /** Just enough NBT writing for a schematic. */
    private record Nbt(DataOutputStream o) {
        void head(int type, String name) throws IOException {
            o.writeByte(type);
            o.writeUTF(name);
        }

        void begin(int type, String name) throws IOException {
            head(type, name);
        }

        void end() throws IOException {
            o.writeByte(0);
        }

        void integer(String k, int v) throws IOException {
            head(3, k);
            o.writeInt(v);
        }

        void longValue(String k, long v) throws IOException {
            head(4, k);
            o.writeLong(v);
        }

        void string(String k, String v) throws IOException {
            head(8, k);
            o.writeUTF(v);
        }

        void vec(String k, int x, int y, int z) throws IOException {
            begin(10, k);
            integer("x", x);
            integer("y", y);
            integer("z", z);
            end();
        }

        /** A list of {@code count} entries of {@code type}; compounds follow, each closed with end(). */
        void list(String k, int type, int count) throws IOException {
            head(9, k);
            o.writeByte(count == 0 ? 0 : type);
            o.writeInt(count);
        }

        void longArray(String k, long[] v) throws IOException {
            head(12, k);
            o.writeInt(v.length);
            for (long l : v) o.writeLong(l);
        }
    }
}
