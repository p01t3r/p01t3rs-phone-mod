package dev.p01t3rphone;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.core.Direction;
import net.minecraft.util.Util;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * CraftMine: a small creative Minecraft world on the phone, always sideways. Opening it takes the mouse, like
 * playing: move it to look, click to break, right click to place, middle click to pick a block, the wheel or 1-9 for
 * the hotbar. WASD to walk, space to jump (double tap to fly, then space and shift for up and down), E for all the
 * blocks. Esc gives the mouse back; click the view to take it again. The world saves when you leave.
 */
public final class CraftMineApp {
    static final Block[] BLOCKS = {Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.STONE, Blocks.COBBLESTONE, Blocks.OAK_LOG, Blocks.OAK_PLANKS,
            Blocks.OAK_STAIRS, Blocks.OAK_SLAB, Blocks.OAK_LEAVES, Blocks.STRIPPED_OAK_LOG, Blocks.OAK_WOOD, Blocks.STRIPPED_OAK_WOOD,
            Blocks.OAK_FENCE, Blocks.OAK_FENCE_GATE, Blocks.OAK_TRAPDOOR};
    private static final double WIDTH = 0.6, HEIGHT = 1.8, EYE = 1.62, REACH = 5;
    private static final float LOOK = 1.3F;   // degrees per phone pixel dragged

    private static final MiniWorld world = MiniWorld.WORLD;
    private static double x, y, z, vx, vy, vz;
    private static float yaw = 180, pitch = 10;
    private static boolean flying, onGround, spawned, inventory;
    private static final Block[] hotbar = new Block[9];
    private static int slot;
    private static float lastSpace = -1, time, helpT = 6, saveT, holdT, breakT;
    private static final java.util.Set<Integer> heldKeys = new java.util.HashSet<>();
    private static final GameKit.Clock clock = new GameKit.Clock();
    private static BlockHitResult target;
    private static long newWorldArmed;
    // the mouse: locked into the game, and the buttons held down
    private static boolean locked, leftHeld, rightHeld;
    private static float leftT, rightT;

    static {
        System.arraycopy(BLOCKS, 0, hotbar, 0, 9);
    }

    private CraftMineApp() {
    }

    // ------------------------------------------------------------------ for the view

    static float yaw() {
        return yaw;
    }

    static float pitch() {
        return pitch;
    }

    static Vec3 eye() {
        return new Vec3(x, y + EYE, z);
    }

    /** Where you're looking (Minecraft's own angles: yaw 0 faces +z). */
    static Vec3 forward() {
        double yr = Math.toRadians(yaw), pr = Math.toRadians(pitch);
        return new Vec3(-Math.sin(yr) * Math.cos(pr), -Math.sin(pr), Math.cos(yr) * Math.cos(pr));
    }

    /** Thin dark bars round the edges of the face you're looking at, as quads (4 corners x 3), or null. */
    static float[] outline() {
        if (target == null || inventory) return null;
        BlockPos p = target.getBlockPos();
        BlockState s = world.get(p.getX(), p.getY(), p.getZ());
        if (s.isAir()) return null;
        AABB b = s.getShape(world, p).bounds().move(p.getX(), p.getY(), p.getZ());
        Direction d = target.getDirection();
        float e = 0.004F, t = 0.035F;
        // the face as a rectangle: a point on it, two edge directions and their lengths
        double ox = d == Direction.EAST ? b.maxX + e : d == Direction.WEST ? b.minX - e : b.minX;
        double oy = d == Direction.UP ? b.maxY + e : d == Direction.DOWN ? b.minY - e : b.minY;
        double oz = d == Direction.SOUTH ? b.maxZ + e : d == Direction.NORTH ? b.minZ - e : b.minZ;
        double[] u, v;
        switch (d.getAxis()) {
            case X -> {
                u = new double[]{0, b.maxY - b.minY, 0};
                v = new double[]{0, 0, b.maxZ - b.minZ};
            }
            case Y -> {
                u = new double[]{b.maxX - b.minX, 0, 0};
                v = new double[]{0, 0, b.maxZ - b.minZ};
            }
            default -> {
                u = new double[]{b.maxX - b.minX, 0, 0};
                v = new double[]{0, b.maxY - b.minY, 0};
            }
        }
        double lu = Math.max(u[0], Math.max(u[1], u[2])), lv = Math.max(v[0], Math.max(v[1], v[2]));
        double[][] bars = {{0, 0, 1, t / lv}, {0, 1 - t / lv, 1, 1}, {0, 0, t / lu, 1}, {1 - t / lu, 0, 1, 1}};   // u0 v0 u1 v1
        float[] out = new float[bars.length * 2 * 12];
        int o = 0;
        for (double[] r : bars)
            for (int side = 0; side < 2; side++) {   // both windings, so it shows whichever way it faces
                double[][] c = {{r[0], r[1]}, {r[2], r[1]}, {r[2], r[3]}, {r[0], r[3]}};
                for (int k = 0; k < 4; k++) {
                    double[] q = c[side == 0 ? k : 3 - k];
                    out[o++] = (float) (ox + u[0] * q[0] + v[0] * q[1]);
                    out[o++] = (float) (oy + u[1] * q[0] + v[1] * q[1]);
                    out[o++] = (float) (oz + u[2] * q[0] + v[2] * q[1]);
                }
            }
        return out;
    }

    // ------------------------------------------------------------------ the game

    static void quit() {   // leaving: keep where you are, save the world
        world.save();
        heldKeys.clear();
        unlock();
        inventory = false;
        clock.reset();
    }

    static void lock() {
        locked = true;
    }

    /** Opening CraftMine: straight into playing, with the controls shown for a few seconds. */
    static void opened() {
        locked = true;
        helpT = 6;
    }

    static void unlock() {
        locked = leftHeld = rightHeld = false;
    }

    /** Should the mouse be the game's (captured, moving the view)? */
    public static boolean wantsMouse() {
        return locked && !inventory && Phone.held() && PhoneUI.page == PhoneUI.Page.CRAFTMINE && !LockScreen.locked;
    }

    /** Mouse movement while locked, in degrees. */
    public static void look(double dx, double dy) {
        yaw += (float) dx;
        pitch = Math.max(-89.9F, Math.min(89.9F, pitch + (float) dy));
    }

    /** Mouse buttons while locked: left breaks (held: keeps breaking), right places (held: keeps placing), middle picks. */
    static void mouse(int button, boolean pressed) {
        if (button == InputConstants.MOUSE_BUTTON_LEFT) {
            leftHeld = pressed;
            if (pressed) {
                breakBlock();
                leftT = 0.3F;
            }
        } else if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
            rightHeld = pressed;
            if (pressed) {
                place();
                rightT = 0.25F;
            }
        } else if (button == InputConstants.MOUSE_BUTTON_MIDDLE && pressed && target != null) {
            Block b = world.getBlockState(target.getBlockPos()).getBlock();
            for (int i = 0; i < 9; i++)
                if (hotbar[i] == b) {   // already on the hotbar: select it
                    slot = i;
                    return;
                }
            for (Block known : BLOCKS) if (known == b) hotbar[slot] = b;
        }
    }

    private static void respawn() {
        Vec3 s = world.spawn();
        x = s.x;
        y = s.y;
        z = s.z;
        vx = vy = vz = 0;
        flying = false;
    }

    static void key(KeyEvent e) {
        int k = e.key();
        if (heldKeys.contains(k)) return;   // the keyboard's own repeat
        heldKeys.add(k);
        if (k >= InputConstants.KEY_1 && k <= InputConstants.KEY_9) slot = k - InputConstants.KEY_1;
        else if (k == InputConstants.KEY_E) {
            inventory = !inventory;
            if (!inventory) locked = true;   // closing the blocks goes back to playing
        }
        else if (k == InputConstants.KEY_SPACE) {   // double tap: fly / stop flying
            if (lastSpace >= 0 && time - lastSpace < 0.3F) {
                flying = !flying;
                vy = 0;
                lastSpace = -1;
            } else lastSpace = time;
        }
    }

    static void scroll(double amount) {
        if (inventory) return;
        slot = Math.floorMod(slot - (int) Math.signum(amount), 9);
    }

    private static void breakBlock() {
        if (target == null) return;
        BlockPos p = target.getBlockPos();
        if (p.getY() == 0) return;   // the bottom layer stays (it's the floor)
        world.set(p.getX(), p.getY(), p.getZ(), Blocks.AIR.defaultBlockState());
        updateFences(p);
    }

    private static void place() {
        if (target == null) return;
        BlockPos at = target.getBlockPos();
        BlockState there = world.get(at.getX(), at.getY(), at.getZ());
        Direction face = target.getDirection();
        boolean sneak = GameKit.down(InputConstants.KEY_LSHIFT);
        // gates and trapdoors open and close instead (unless you're sneaking)
        if (!sneak && there.hasProperty(BlockStateProperties.OPEN) && (there.getBlock() instanceof FenceGateBlock || there.getBlock() instanceof TrapDoorBlock)) {
            world.set(at.getX(), at.getY(), at.getZ(), there.cycle(BlockStateProperties.OPEN));
            return;
        }
        Block b = hotbar[slot];
        double fy = target.getLocation().y - at.getY();
        // a slab on a slab makes a double slab
        if (b instanceof SlabBlock && there.getBlock() == b && there.getValue(BlockStateProperties.SLAB_TYPE) != SlabType.DOUBLE) {
            SlabType t = there.getValue(BlockStateProperties.SLAB_TYPE);
            if (t == SlabType.BOTTOM && face == Direction.UP || t == SlabType.TOP && face == Direction.DOWN) {
                world.set(at.getX(), at.getY(), at.getZ(), there.setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE));
                return;
            }
        }
        BlockPos p = at.relative(face);
        if (!MiniWorld.inside(p.getX(), p.getY(), p.getZ()) || !world.get(p.getX(), p.getY(), p.getZ()).isAir()) return;
        Direction facing = Direction.fromYRot(yaw);
        boolean top = face == Direction.DOWN || face != Direction.UP && fy > 0.5;
        BlockState s = b.defaultBlockState();
        if (s.hasProperty(BlockStateProperties.AXIS)) s = s.setValue(BlockStateProperties.AXIS, face.getAxis());
        if (b instanceof StairBlock) s = s.setValue(BlockStateProperties.HORIZONTAL_FACING, facing).setValue(BlockStateProperties.HALF, top ? Half.TOP : Half.BOTTOM);
        if (b instanceof SlabBlock) s = s.setValue(BlockStateProperties.SLAB_TYPE, top ? SlabType.TOP : SlabType.BOTTOM);
        if (b instanceof FenceGateBlock) s = s.setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
        if (b instanceof TrapDoorBlock) {
            Direction tf = face.getAxis().isHorizontal() ? face : facing.getOpposite();
            s = s.setValue(BlockStateProperties.HORIZONTAL_FACING, tf).setValue(BlockStateProperties.HALF, top ? Half.TOP : Half.BOTTOM);
        }
        if (s.hasProperty(BlockStateProperties.PERSISTENT)) s = s.setValue(BlockStateProperties.PERSISTENT, true);
        // not inside yourself
        AABB me = box();
        for (AABB bb : s.getCollisionShape(world, p).toAabbs()) if (bb.move(p.getX(), p.getY(), p.getZ()).intersects(me.deflate(0.001))) return;
        world.set(p.getX(), p.getY(), p.getZ(), s);
        updateFences(p);
    }

    /** Fences join up with each other, gates and full blocks next to them. */
    private static void updateFences(BlockPos around) {
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                if (Math.abs(dx) + Math.abs(dz) > 1) continue;
                int fx = around.getX() + dx, fy = around.getY(), fz = around.getZ() + dz;
                BlockState s = world.get(fx, fy, fz);
                if (!(s.getBlock() instanceof FenceBlock)) continue;
                BlockState n = s;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockState o = world.get(fx + d.getStepX(), fy, fz + d.getStepZ());
                    boolean join = o.getBlock() instanceof FenceBlock || o.isSolidRender()
                            || o.getBlock() instanceof FenceGateBlock && o.getValue(BlockStateProperties.HORIZONTAL_FACING).getAxis() != d.getAxis();
                    n = n.setValue(side(d), join);
                }
                if (n != s) world.set(fx, fy, fz, n);
            }
    }

    private static BooleanProperty side(Direction d) {
        return switch (d) {
            case NORTH -> BlockStateProperties.NORTH;
            case SOUTH -> BlockStateProperties.SOUTH;
            case EAST -> BlockStateProperties.EAST;
            default -> BlockStateProperties.WEST;
        };
    }

    private static AABB box() {
        return new AABB(x - WIDTH / 2, y, z - WIDTH / 2, x + WIDTH / 2, y + HEIGHT, z + WIDTH / 2);
    }

    private static void physics(float dt) {
        boolean w = GameKit.down(InputConstants.KEY_W), s = GameKit.down(InputConstants.KEY_S), a = GameKit.down(InputConstants.KEY_A),
                d = GameKit.down(InputConstants.KEY_D), jump = GameKit.down(InputConstants.KEY_SPACE), sneak = GameKit.down(InputConstants.KEY_LSHIFT),
                sprint = GameKit.down(InputConstants.KEY_LCONTROL);
        if (inventory) w = s = a = d = jump = sneak = false;
        // looking with the arrow keys
        if (GameKit.down(InputConstants.KEY_LEFT)) yaw -= 110 * dt;
        if (GameKit.down(InputConstants.KEY_RIGHT)) yaw += 110 * dt;
        if (GameKit.down(InputConstants.KEY_UP)) pitch -= 90 * dt;
        if (GameKit.down(InputConstants.KEY_DOWN)) pitch += 90 * dt;
        pitch = Math.max(-89.9F, Math.min(89.9F, pitch));
        double f = (w ? 1 : 0) - (s ? 1 : 0), st = (d ? 1 : 0) - (a ? 1 : 0);
        double len = Math.hypot(f, st);
        if (len > 0) {
            f /= len;
            st /= len;
        }
        double yr = Math.toRadians(yaw);
        double fx = -Math.sin(yr), fz = Math.cos(yr), rx = -Math.cos(yr), rz = -Math.sin(yr);
        double speed = flying ? (sprint ? 21 : 10.9) : sneak ? 1.3 : sprint ? 5.6 : 4.3;
        double tx = (fx * f + rx * st) * speed, tz = (fz * f + rz * st) * speed;
        double grip = Math.min(1, dt * (flying ? 6 : onGround ? 14 : 3));
        vx += (tx - vx) * grip;
        vz += (tz - vz) * grip;
        if (flying) {
            double ty = ((jump ? 1 : 0) - (sneak ? 1 : 0)) * 7.5;
            vy += (ty - vy) * Math.min(1, dt * 8);
        } else {
            if (jump && onGround) vy = 8.7;
            vy = Math.max(-60, vy - 32 * dt);
        }
        move(vx * dt, vy * dt, vz * dt);
        if (y < -16) respawn();
        if (y > MiniWorld.SY + 6) {
            y = MiniWorld.SY + 6;
            vy = Math.min(0, vy);
        }
    }

    /** Moves with collision: up/down first, then across (stepping up onto slabs and stairs). */
    private static void move(double dx, double dy, double dz) {
        AABB b = box();
        List<AABB> walls = world.boxes(b.expandTowards(dx, dy, dz).inflate(0, 0.7, 0));
        double ry = dy;
        for (AABB w : walls) ry = clip(1, b, w, ry);
        b = b.move(0, ry, 0);
        boolean hitFloor = dy < 0 && ry > dy + 1e-7, hitCeil = dy > 0 && ry < dy - 1e-7;
        onGround = hitFloor;
        if (hitFloor || hitCeil) vy = 0;
        if (hitFloor && flying) flying = false;   // landing stops flying, like in Minecraft
        double rx = dx, rz = dz;
        for (AABB w : walls) rx = clip(0, b, w, rx);
        AABB bx = b.move(rx, 0, 0);
        for (AABB w : walls) rz = clip(2, bx, w, rz);
        boolean blocked = Math.abs(rx - dx) > 1e-7 || Math.abs(rz - dz) > 1e-7;
        if (blocked && (onGround || flying)) {   // try stepping up a little first
            AABB up = b;
            double step = 0.6;
            for (AABB w : walls) step = clip(1, up, w, step);
            up = up.move(0, step, 0);
            double sx = dx, sz = dz;
            for (AABB w : walls) sx = clip(0, up, w, sx);
            AABB ux = up.move(sx, 0, 0);
            for (AABB w : walls) sz = clip(2, ux, w, sz);
            AABB moved = ux.move(0, 0, sz);
            double down = -step;
            for (AABB w : walls) down = clip(1, moved, w, down);
            if (sx * sx + sz * sz > rx * rx + rz * rz + 1e-6) {
                b = moved.move(0, down, 0);
                x = (b.minX + b.maxX) / 2;
                y = b.minY;
                z = (b.minZ + b.maxZ) / 2;
                return;
            }
        }
        if (Math.abs(rx - dx) > 1e-7) vx = 0;
        if (Math.abs(rz - dz) > 1e-7) vz = 0;
        b = bx.move(0, 0, rz);
        x = (b.minX + b.maxX) / 2;
        y = b.minY;
        z = (b.minZ + b.maxZ) / 2;
    }

    /** How far {@code box} can go along an axis (0 x, 1 y, 2 z) before touching {@code w}. */
    private static double clip(int axis, AABB box, AABB w, double d) {
        double e = 1e-7;
        boolean ox = box.maxX > w.minX + e && box.minX < w.maxX - e, oy = box.maxY > w.minY + e && box.minY < w.maxY - e,
                oz = box.maxZ > w.minZ + e && box.minZ < w.maxZ - e;
        switch (axis) {
            case 0 -> {
                if (!oy || !oz) return d;
                if (d > 0 && w.minX >= box.maxX - e) return Math.min(d, w.minX - box.maxX);
                if (d < 0 && w.maxX <= box.minX + e) return Math.max(d, w.maxX - box.minX);
            }
            case 1 -> {
                if (!ox || !oz) return d;
                if (d > 0 && w.minY >= box.maxY - e) return Math.min(d, w.minY - box.maxY);
                if (d < 0 && w.maxY <= box.minY + e) return Math.max(d, w.maxY - box.minY);
            }
            default -> {
                if (!ox || !oy) return d;
                if (d > 0 && w.minZ >= box.maxZ - e) return Math.min(d, w.minZ - box.maxZ);
                if (d < 0 && w.maxZ <= box.minZ + e) return Math.max(d, w.maxZ - box.minZ);
            }
        }
        return d;
    }

    // ------------------------------------------------------------------ screen

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        world.load();
        if (!spawned) {
            spawned = true;
            respawn();
        }
        float dt = clock.tick();
        time += dt;
        helpT = Math.max(0, helpT - dt);
        heldKeys.removeIf(k -> !GameKit.down(k));
        physics(dt);
        target = world.look(eye(), forward(), REACH);
        // buttons held down keep going, like in Minecraft
        if (leftHeld && wantsMouse()) {
            leftT -= dt;
            if (leftT <= 0) {
                leftT = 0.3F;
                breakBlock();
            }
        }
        if (rightHeld && wantsMouse()) {
            rightT -= dt;
            if (rightT <= 0) {
                rightT = 0.2F;
                place();
            }
        }
        if (!wantsMouse()) leftHeld = rightHeld = false;
        if (wantsMouse() && PhoneUI.field != GameKit.KEYS) PhoneUI.focus(GameKit.KEYS);
        saveT += dt;
        if (saveT > 30) {
            saveT = 0;
            world.save();
        }

        // the view, under the status bar
        float top = 31, bottom = H;
        MiniView.aspect = W / (bottom - top);
        MiniView.shownAt = Util.getMillis();
        c.fill(0, 0, W, H, MiniView.SKY, 0);
        PhoneUI.statusBar(c, 0xFF000000 | 0x1D1D21);
        c.text(PhoneUI.bold("CraftMine"), 6, 17, 0xFF1D1D21, 1);
        String fly = flying ? "Flying" : "";
        if (!fly.isEmpty()) c.text(fly, W - 6 - c.width(fly), 18, 0xFF1D1D21);
        if (MiniView.ready) {
            c.exact(true);
            c.image(MiniView.ID, 0, top, W, bottom, 0, 1, 1, 0, 1);   // stored upside down
            c.exact(false);
        } else c.text("Loading...", (W - c.width("Loading...")) / 2F, (top + bottom) / 2F, 0xFF1D1D21);
        // with the mouse free: clicking the view takes it again; right click still places
        hit(c, 0, top, W, bottom, p -> {
            if (!inventory) locked = true;
        });
        c.rightClick(0, top, W, bottom, () -> {
            PhoneUI.keepFocus();
            PhoneUI.focus(GameKit.KEYS);
            if (!inventory) place();
        });
        // crosshair
        float cx = Math.round(W / 2F), cy = Math.round((top + bottom) / 2F);
        c.fill(cx - 3.5F, cy - 0.5F, cx + 3.5F, cy + 0.5F, 0xDDFFFFFF, 4);
        c.fill(cx - 0.5F, cy - 3.5F, cx + 0.5F, cy - 0.5F, 0xDDFFFFFF, 4);   // in two, so the middle isn't drawn twice
        c.fill(cx - 0.5F, cy + 0.5F, cx + 0.5F, cy + 3.5F, 0xDDFFFFFF, 4);
        hotbar(c, W, top, bottom);
        if (inventory) inventory(c, W, H, top);
        else if (!locked) {   // the mouse is free: say how to get back in
            String h = "Click to play";
            float hw = c.width(h);
            c.round((W - hw) / 2F - 4, top + 4, (W + hw) / 2F + 4, top + 15, 2, 0x99000000, 3);
            c.text(h, (W - hw) / 2F, top + 6, 0xFFFFFFFF);
        } else if (helpT > 0) {   // the controls, for a few seconds
            String[] help = {"WASD move · Space x2 fly", "Click break · right click place", "E blocks · Esc frees the mouse"};
            float hy = top + 4;
            for (String h : help) {
                float hw = c.width(h);
                c.round((W - hw) / 2F - 3, hy - 1, (W + hw) / 2F + 3, hy + 9, 2, 0x99000000, 3);
                c.text(h, (W - hw) / 2F, hy, 0xFFFFFFFF);
                hy += 11;
            }
        }
    }

    /** A tap that keeps the keyboard with the game (so WASD doesn't go back to walking you around). */
    private static void hit(Canvas c, float x0, float y0, float x1, float y1, java.util.function.Consumer<float[]> action) {
        c.hit(x0, y0, x1, y1, p -> {
            PhoneUI.keepFocus();
            PhoneUI.focus(GameKit.KEYS);
            action.accept(p);
        });
    }

    private static void icon(Canvas c, Block b, float x0, float y0, float s, int layer) {
        int index = java.util.Arrays.asList(BLOCKS).indexOf(b);
        if (index >= 0 && CraftMineIcons.ready()) {   // the block's own inventory icon
            float[] uv = CraftMineIcons.uv(index);
            c.exact(true);
            c.image(CraftMineIcons.ID, x0, y0, x0 + s, y0 + s, uv[0], uv[1], uv[2], uv[3], layer);
            c.exact(false);
            return;
        }
        float[] i = MiniWorld.icon(b.defaultBlockState());
        if (i == null) return;
        c.image(TextureAtlas.LOCATION_BLOCKS, x0, y0, x0 + s, y0 + s, i[0], i[1], i[2], i[3], Float.floatToRawIntBits(i[4]), layer);
    }


    /** Where the hotbar goes in the 3D picture's pixels: left, top, and pixels per hotbar pixel (a whole number, so it stays sharp). */
    private static float[] hotbarSpot(int texW, int texH) {
        float p = Math.max(1, (float) Math.floor(texW * 0.96F / 182));
        return new float[]{Math.round((texW - 182 * p) / 2), texH - 22 * p - p, p};
    }

    static Identifier[] hudTextures() {
        return new Identifier[]{HOTBAR, HOTBAR_SELECTION, CraftMineIcons.ID};
    }

    /** The hotbar's pieces for the 3D picture: texture, box, uv, layer (0 bar, 1 blocks, 2 selection). */
    static float[][] hudParts(int texW, int texH) {
        if (texW <= 0) return null;
        float[] h = hotbarSpot(texW, texH);
        float x0 = h[0], y0 = h[1], p = h[2];
        java.util.List<float[]> out = new java.util.ArrayList<>();
        out.add(new float[]{0, x0, y0, x0 + 182 * p, y0 + 22 * p, 0, 0, 1, 1, 0});
        if (CraftMineIcons.ready())
            for (int i = 0; i < 9; i++) {
                int index = java.util.Arrays.asList(BLOCKS).indexOf(hotbar[i]);
                if (index < 0) continue;
                float[] uv = CraftMineIcons.uv(index);
                float bx = x0 + (3 + i * 20) * p, by = y0 + 3 * p;
                out.add(new float[]{2, bx, by, bx + 16 * p, by + 16 * p, uv[0], uv[1], uv[2], uv[3], 1});
            }
        float sx = x0 + (slot * 20 - 1) * p;
        out.add(new float[]{1, sx, y0 - p, sx + 24 * p, y0 + 22 * p, 0, 0, 1, 1, 2});
        return out.toArray(new float[0][]);
    }

    private static final Identifier HOTBAR = Identifier.withDefaultNamespace("textures/gui/sprites/hud/hotbar.png"),
            HOTBAR_SELECTION = Identifier.withDefaultNamespace("textures/gui/sprites/hud/hotbar_selection.png");

    /** The hotbar is drawn into the 3D picture (see MiniView); here only its slots, to click while the mouse is free. */
    private static void hotbar(Canvas c, int W, float top, float bottom) {
        if (MiniView.texW <= 0) return;
        float[] h = hotbarSpot(MiniView.texW, MiniView.texH);
        float kx = W / (float) MiniView.texW, ky = (bottom - top) / MiniView.texH;
        for (int i = 0; i < 9; i++) {
            int idx = i;
            hit(c, (h[0] + (1 + i * 20) * h[2]) * kx, top + h[1] * ky, (h[0] + (21 + i * 20) * h[2]) * kx, top + (h[1] + 22 * h[2]) * ky, p -> slot = idx);
        }
    }

    /** All the blocks: tap one to put it in the selected hotbar slot. */
    private static void inventory(Canvas c, int W, int H, float top) {
        c.fill(0, top, W, H, 0xAA000000, 6);
        int per = W > H ? 8 : 5;
        float s = Math.min(16, (W - 16) / per - 3), gap = 3, total = per * s + (per - 1) * gap;
        float x0 = (W - total) / 2, y0 = top + 18;
        CraftMineIcons.ready();
        c.text(PhoneUI.bold("Blocks"), x0, top + 5, 0xFFFFFFFF, 1);
        String done = "Done";
        float dw = c.width(done) + 8;
        boolean dh = PhoneUI.hover(W - 6 - dw, top + 3, W - 6, top + 15);
        c.round(W - 6 - dw, top + 3, W - 6, top + 15, 2, dh ? Theme.dark(Theme.accent) : Theme.accent, 7);
        c.text(done, W - 6 - dw + 4, top + 5, 0xFFFFFFFF);
        hit(c, W - 6 - dw, top + 3, W - 6, top + 15, p -> {
            inventory = false;
            locked = true;   // back to playing
        });
        for (int i = 0; i < BLOCKS.length; i++) {
            float bx = x0 + (i % per) * (s + gap), by = y0 + (i / per) * (s + gap);
            boolean hot = PhoneUI.hover(bx - 1, by - 1, bx + s + 1, by + s + 1), on = BLOCKS[i] == hotbar[slot];
            c.round(bx - 1, by - 1, bx + s + 1, by + s + 1, 1, on ? 0xFFFFFFFF : hot ? 0xFF6A6A70 : 0xFF3A3A3E, 7);
            icon(c, BLOCKS[i], bx, by, s, 8);
            Block b = BLOCKS[i];
            hit(c, bx - 1, by - 1, bx + s + 1, by + s + 1, p -> hotbar[slot] = b);
        }
        // a fresh world (tap twice)
        int rows = (BLOCKS.length + per - 1) / per;
        float ny = y0 + rows * (s + gap) + 8;
        boolean armed = Util.getMillis() - newWorldArmed < 3000;
        String nw = armed ? "Tap again for a new world" : "New world";
        float nwW = c.width(nw) + 8;
        boolean nh = PhoneUI.hover((W - nwW) / 2, ny, (W + nwW) / 2, ny + 12);
        c.round((W - nwW) / 2, ny, (W + nwW) / 2, ny + 12, 2, armed ? 0xFFB02E26 : nh ? 0xFF4A4A50 : 0xFF333336, 7);
        c.text(nw, (W - nwW) / 2 + 4, ny + 2, 0xFFFFFFFF);
        hit(c, (W - nwW) / 2, ny, (W + nwW) / 2, ny + 12, p -> {
            if (Util.getMillis() - newWorldArmed > 3000) {
                newWorldArmed = Util.getMillis();
                return;
            }
            newWorldArmed = 0;
            world.generate(new java.util.Random().nextLong());
            world.save();
            respawn();
            inventory = false;
        });
    }
}
