package dev.p01t3rearth;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.p01t3rearth.Battle.Fighter;
import dev.p01t3rearth.Spawns.Wild;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Util;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The mobs in the world: the wild ones, the two in a battle, and your buddy. Only your own phone draws them; the server
 * and other players know nothing about them. A mob without a model yet is a block with the missing texture.
 */
public final class World {
    public static final double REACH = 10;
    public static final Identifier MOB = MissingTextureAtlasSprite.getLocation();
    private static final Map<String, double[]> fall = new HashMap<>();   // where each one is on its way down, when blocks went
    private static double buddyX, buddyY, buddyZ, oldX, oldY, oldZ;
    private static boolean buddyOut;
    // told to stay: the spot (feet), the block under it, whether it's there yet, and how far down it is into sitting (0 to 1)
    private static boolean stay, there;
    private static int stayId;
    private static double stayX, stayY, stayZ;
    private static BlockPos seat;
    private static float sit, oldSit, buddyYaw;

    private World() {
    }

    static void clear() {
        fall.clear();
        buddyOut = stay = false;
    }

    // ------------------------------------------------------------------ standing on things

    /** The nearest place to stand to this height. */
    static double floor(ClientLevel level, double x, double y, double z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
        for (int off : new int[]{0, 1, -1, 2, -2, 3, -3, -4, -5}) {
            if (Spawns.solid(level, p.set(bx, by + off, bz))) continue;
            p.set(bx, by + off - 1, bz);
            if (Spawns.solid(level, p) || !level.getFluidState(p).isEmpty()) return Spawns.top(level, bx, by + off, bz);
        }
        return y;
    }

    static void tick(Minecraft mc) {
        Mon b = Battle.now == null ? Player.buddy() : null;
        if (b == null) {
            buddyOut = false;
            return;
        }
        oldSit = sit;
        sit = Math.max(0, Math.min(1, sit + (stay && there ? 0.2F : -0.2F)));
        if (stay && (b.id != stayId || mc.player.distanceToSqr(stayX, stayY, stayZ) > 64 * 64)) stay = false;   // too far: it comes along
        if (buddyOut && bumped(mc)) return;
        if (stay) {
            staying(mc.level);
            return;
        }
        double px = mc.player.getX(), py = mc.player.getY(), pz = mc.player.getZ(), yaw = Math.toRadians(mc.player.getYRot());
        double tx = px + Math.cos(yaw) * 1.8 - Math.sin(yaw) * 1.2, tz = pz + Math.sin(yaw) * 1.8 + Math.cos(yaw) * 1.2;   // ahead of you, to the left
        oldX = buddyX;
        oldY = buddyY;
        oldZ = buddyZ;
        double away = Math.sqrt((buddyX - px) * (buddyX - px) + (buddyY - py) * (buddyY - py) + (buddyZ - pz) * (buddyZ - pz));
        boolean lost = away > 16 || stuck > 40;   // far off, or something's in its way: it catches up
        if (!buddyOut || lost && (mc.player.onGround() || mc.player.isInWater() || away > 40)) {
            stuck = 0;
            fallBy = 0;
            oldX = buddyX = tx;
            oldZ = buddyZ = tz;
            oldY = buddyY = floor(mc.level, tx, py, tz);
            buddyOut = true;
            return;
        }
        double to = Math.hypot(tx - buddyX, tz - buddyZ), go = 0;
        boolean far = Math.hypot(px - buddyX, pz - buddyZ) > 3.5;
        if ((far || to < 0.2) && to > 0.05) go = Math.min(to, Math.max(0.12, Math.min(0.6, to * 0.12)));   // stays put until you move off
        step(mc.level, go == 0 ? 0 : (tx - buddyX) / to * go, go == 0 ? 0 : (tz - buddyZ) / to * go, 1.6);
        held(far && go > 0);
    }

    /** You walked into it: it's pushed out of the way, like any mob (you aren't: the server knows nothing about it). */
    private static boolean bumped(Minecraft mc) {
        AABB you = mc.player.getBoundingBox();
        double dx = buddyX - mc.player.getX(), dz = buddyZ - mc.player.getZ(), d = Math.hypot(dx, dz), near = you.getXsize() / 2 + 0.24;
        if (mc.player.isSpectator() || d >= near || you.minY >= buddyY + 0.6 || you.maxY <= buddyY) return false;
        if (d < 0.01) {
            dx = -Math.sin(Math.toRadians(mc.player.getYRot()));
            dz = Math.cos(Math.toRadians(mc.player.getYRot()));
            d = 1;
        }
        oldX = buddyX;
        oldY = buddyY;
        oldZ = buddyZ;
        double by = Math.min(0.3, near - Math.hypot(buddyX - mc.player.getX(), buddyZ - mc.player.getZ()) + 0.02);
        step(mc.level, dx / d * by, dz / d * by, 0);
        there = false;
        stuck = 0;
        return true;
    }

    private static int stuck;                    // ticks it's been trying to get somewhere and couldn't
    private static double heldX, heldZ;

    private static void held(boolean going) {
        stuck = going && Math.hypot(buddyX - heldX, buddyZ - heldZ) < 0.5 ? stuck + 1 : 0;
        if (stuck > 0) return;
        heldX = buddyX;
        heldZ = buddyZ;
    }
    private static double fallBy, climbed;       // falling speed; how far it has gone up something in its way

    /**
     * One step, like a mob's: it bumps into things instead of going through them. Up over what's in its way, as high as
     * {@code limit}, then across, then down to the ground (or up to the top of water).
     */
    private static void step(ClientLevel level, double dx, double dz, double limit) {
        if (!level.isLoaded(BlockPos.containing(buddyX, buddyY, buddyZ))) return;
        Vec3 want = new Vec3(dx, 0, dz), got = slide(level, want);
        double all = Math.hypot(dx, dz), done = all == 0 ? 0 : (got.x * dx + got.z * dz) / all;
        if (all > 0.01 && done < all * 0.6 && climbed < limit) {   // against something: up
            double up = slide(level, new Vec3(0, Math.min(0.22, limit - climbed), 0)).y;
            if (up > 0.01) {
                buddyY += up;
                climbed += up;
                fallBy = 0;
                got = slide(level, want);
                buddyX += got.x;
                buddyZ += got.z;
                return;
            }
        }
        buddyX += got.x;
        buddyZ += got.z;
        BlockPos at = BlockPos.containing(buddyX, buddyY + 0.1, buddyZ);
        if (!level.getFluidState(at).isEmpty()) {   // in water: up to the top of it
            fallBy = climbed = 0;
            double top = level.getFluidState(at.above()).isEmpty() ? at.getY() + 0.9 : buddyY + 0.2;
            buddyY += slide(level, new Vec3(0, Math.max(0, Math.min(0.2, top - buddyY)), 0)).y;
        } else {
            boolean over = !level.getFluidState(BlockPos.containing(buddyX, buddyY - 0.15, buddyZ)).isEmpty();   // on top of water
            fallBy = over ? 0 : Math.min(0.6, fallBy + 0.07);
            double down = slide(level, new Vec3(0, -fallBy, 0)).y;
            buddyY += down;
            if (over || down > -fallBy + 1e-4) fallBy = climbed = 0;   // landed
        }
    }

    /** How much of a move there's room for. */
    private static Vec3 slide(ClientLevel level, Vec3 by) {
        if (by.lengthSqr() == 0) return by;
        AABB box = new AABB(buddyX - 0.24, buddyY, buddyZ - 0.24, buddyX + 0.24, buddyY + 0.6, buddyZ + 0.24);
        return net.minecraft.world.entity.Entity.collideBoundingBox((net.minecraft.world.entity.Entity) null, by, box, level, java.util.List.of());
    }

    /** On its way to the spot you picked, or sitting there. */
    private static void staying(ClientLevel level) {
        oldX = buddyX;
        oldY = buddyY;
        oldZ = buddyZ;
        if (!buddyOut) {   // back from a battle: where it was
            oldX = buddyX = stayX;
            oldY = buddyY = stayY;
            oldZ = buddyZ = stayZ;
            buddyOut = there = true;
        }
        if (level.isLoaded(seat) && (!Spawns.solid(level, seat) || Spawns.solid(level, seat.above()))) {   // its block went, or one was put on it
            double y = floor(level, stayX, stayY, stayZ);
            if (y == stayY && !Spawns.solid(level, BlockPos.containing(stayX, y - 0.01, stayZ)) && level.getFluidState(BlockPos.containing(stayX, y - 0.01, stayZ)).isEmpty()) y = Math.ceil(y) - 1;   // a long way down
            if (y < level.getMinY()) {
                stay = false;
                return;
            }
            stayY = y;
            seat = BlockPos.containing(stayX, y - 0.01, stayZ);
        }
        double dx = stayX - buddyX, dz = stayZ - buddyZ, to = Math.hypot(dx, dz);
        if (to > 0.01) {
            double go = Math.min(to, 0.18);
            buddyYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            step(level, dx / to * go, dz / to * go, Math.max(1.6, stayY - buddyY + climbed + 0.6));
            held(true);
            if (stuck > 40) {   // no way there on foot
                oldX = buddyX = stayX;
                oldY = buddyY = stayY;
                oldZ = buddyZ = stayZ;
                stuck = 0;
            }
            to = Math.hypot(stayX - buddyX, stayZ - buddyZ);
        } else {
            fallBy = climbed = stuck = 0;
            buddyY += Math.max(-0.3, Math.min(0.3, stayY - buddyY));
        }
        there = to <= 0.05 && Math.abs(stayY - buddyY) < 0.05;
    }

    // ------------------------------------------------------------------ clicking them

    /** Sneak and right click: on a block, your buddy walks there and sits; on your buddy, it follows you again. */
    static boolean sendBuddy(Minecraft mc) {
        Mon b = Player.buddy();
        if (b == null || !buddyOut || Save.get().hidden) return false;
        Vec3 eye = mc.player.getEyePosition(), end = eye.add(mc.player.getViewVector(1).scale(REACH));
        if (mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.ENTITY) return false;
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        double wall = hit.getType() == HitResult.Type.MISS ? REACH : hit.getLocation().distanceTo(eye);
        Optional<Vec3> on = new AABB(buddyX - 0.3, buddyY, buddyZ - 0.3, buddyX + 0.3, buddyY + 0.6, buddyZ + 0.3).inflate(0.1).clip(eye, end);
        if (on.isPresent() && on.get().distanceTo(eye) < wall + 0.05) {
            if (!stay) return false;
            stay = there = false;
            return true;
        }
        if (hit.getType() == HitResult.Type.MISS) return false;
        BlockPos p = hit.getBlockPos();
        double y;
        if (!Spawns.solid(mc.level, p.above())) y = Spawns.top(mc.level, p.getX(), p.getY() + 1, p.getZ());   // on top of it
        else {   // no room on top: at the foot of the side you clicked
            BlockPos n = p.relative(hit.getDirection());
            if (Spawns.solid(mc.level, n)) return false;
            y = floor(mc.level, n.getX() + 0.5, n.getY(), n.getZ() + 0.5);
            p = BlockPos.containing(n.getX(), y - 0.01, n.getZ());
        }
        stay = true;
        there = false;
        stuck = 0;
        stayId = b.id;
        seat = p.immutable();
        stayX = p.getX() + 0.5;
        stayY = y;
        stayZ = p.getZ() + 0.5;
        return true;
    }

    /** The wild mob you're looking at, close enough to battle and with nothing in the way, or null. */
    static Wild target(Minecraft mc) {
        Vec3 eye = mc.player.getEyePosition(), end = eye.add(mc.player.getViewVector(1).scale(REACH + 1));
        double best = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player)).getLocation().distanceTo(eye) + 0.05;
        if (mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.ENTITY) best = Math.min(best, mc.hitResult.getLocation().distanceTo(eye));
        Wild hit = null;
        if (Save.get().hidden) return null;   // can't see it, can't click it
        for (Wild w : Spawns.around()) {
            if (!inReach(mc, w)) continue;
            Optional<Vec3> at = new AABB(w.x - 0.5, w.y, w.z - 0.5, w.x + 0.5, w.y + 1, w.z + 0.5).inflate(0.1).clip(eye, end);
            if (at.isEmpty() || at.get().distanceTo(eye) >= best) continue;
            best = at.get().distanceTo(eye);
            hit = w;
        }
        return hit;
    }

    public static boolean inReach(Minecraft mc, Wild w) {
        return w.distance(mc.player.getX(), mc.player.getY(), mc.player.getZ()) <= REACH;
    }

    // ------------------------------------------------------------------ drawing

    /** With the world's own entities; the pose is at the camera. */
    public static void draw(PoseStack ps, LevelRenderState state, SubmitNodeCollector out) {
        draw(ps, state.cameraRenderState, out);
    }

    private static boolean unnamed;

    /** In the phone's selfie, whose picture is drawn from your feet; no names in it, like everyone else's. */
    public static void selfie(PoseStack ps, SubmitNodeCollector out) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        CameraRenderState cam = new CameraRenderState();
        cam.pos = mc.player.getPosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(true));
        unnamed = true;
        try {
            draw(ps, cam, out);
        } finally {
            unnamed = false;
        }
    }

    private static void draw(PoseStack ps, CameraRenderState cam, SubmitNodeCollector out) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !Earth.on()) return;
        long now = Util.getMillis();
        Battle b = Battle.now;
        boolean hidden = Save.get().hidden;
        if (hidden && Battle.manual() == null) return;   // only a battle of your own is drawn
        for (Wild w : Spawns.around()) {
            if (hidden || b != null && w.key.equals(b.spawn.key)) continue;
            double[] y = fall.computeIfAbsent(w.key, k -> new double[]{w.y, now});
            if (y[0] > w.y) y[0] = Math.max(w.y, y[0] - (now - y[1]) * 0.012);   // the ground went: down it goes
            else y[0] = w.y;
            y[1] = now;
            double far = w.distance(cam.pos.x, cam.pos.y, cam.pos.z);
            Model model = Model.of(w.species);
            if (model == null) cube(ps, out, cam, mc.level, MOB, w.x, y[0], w.z, 1, 0, idle(now, w.key.hashCode()), false);
            else mob(ps, out, cam, mc.level, model, w.shiny, w.x, y[0], w.z, 1, Math.floorMod(w.key.hashCode() * 31, 360), Model.Pose.of("idle", clock(now, w.key.hashCode())), false);
            if (far < 14) name(ps, out, cam, mc.level, w.x, y[0] + 0.2 + (model == null ? 1 : model.height()), w.z, 0, Component.literal(w.name(w.unknown(mc.player.getX(), mc.player.getY(), mc.player.getZ())) + "  Lv " + w.level), 1);
        }
        if (b != null) {
            fighter(ps, out, cam, mc.level, b, b.shown, b.yourX, b.yourY, b.yourZ, b.spawn.x, b.spawn.z, now);
            float ball = b.ballAt == 0 ? 0 : (now - b.ballAt) / 1000F;
            if (b.ballAt == 0 || ball < 0.7F) fighter(ps, out, cam, mc.level, b, b.wild, b.spawn.x, b.spawn.y, b.spawn.z, b.yourX, b.yourZ, now);
            if (b.ballAt != 0) ball(ps, out, cam, mc, b, ball);
        } else if (buddyOut) {
            float t = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            double x = oldX + (buddyX - oldX) * t, y = oldY + (buddyY - oldY) * t, z = oldZ + (buddyZ - oldZ) * t;
            Mon m = Player.buddy();
            if (m != null) {
                float down = oldSit + (sit - oldSit) * t;   // sitting: down from where it hovers
                Model model = Model.of(m.dex());
                if (model != null) {
                    double go = Math.hypot(buddyX - oldX, buddyZ - oldZ), look = Math.toDegrees(Math.atan2(x - mc.player.getX(), mc.player.getZ() - z));
                    if (go > 0.02) look = Math.toDegrees(Math.atan2(oldX - buddyX, buddyZ - oldZ));   // the way it's going; else at you
                    float dt = Math.min(0.1F, (now - facedAt) / 1000F);
                    facedAt = now;
                    walk = Math.max(0, Math.min(1, walk + (go > 0.02 ? dt : -dt) * 5));
                    face += (float) net.minecraft.util.Mth.wrapDegrees(look - face) * Math.min(1, dt * 9);
                    mob(ps, out, cam, mc.level, model, m.shiny, x, y, z, 1, face, new Model.Pose("idle", clock(now, 7), "walk", clock(now, 0), walk, down), false);
                    name(ps, out, cam, mc.level, x, y + 0.15 + model.height() - 0.2 * down, z, 0, Component.literal(m.name()), 0.6F);
                    return;
                }
                cube(ps, out, cam, mc.level, MOB, x, y, z, 0.6F, stay ? buddyYaw : mc.player.getYRot(), idle(now, 7), false);
                name(ps, out, cam, mc.level, x, y + 0.75, z, 0, Component.literal(m.name()), 0.6F);
            }
        }
    }

    private static long facedAt;
    private static float face, walk;   // the buddy's: the way it's turned, and how much it's walking

    /** Seconds for an animation that goes round, starting somewhere else for each mob. */
    private static float clock(long now, int offset) {
        return ((now + (offset & 4095)) % 3_600_000L) / 1000F;
    }

    /** One mob with a model of its own. */
    private static void mob(PoseStack ps, SubmitNodeCollector out, CameraRenderState cam, ClientLevel level, Model model, boolean shiny,
                            double x, double y, double z, float size, float yaw, Model.Pose pose, boolean red) {
        if (size <= 0.01F) return;
        int light = light(level, x, y, z), overlay = OverlayTexture.pack(0, OverlayTexture.v(red));
        org.joml.Matrix4f[] placed = model.place(pose);
        ps.pushPose();
        ps.translate(x - cam.pos.x, y - cam.pos.y, z - cam.pos.z);
        shadow(ps, out, level, x, y, z, 0.4F * size);
        ps.rotateDegrees(Axis.YP, -yaw);
        ps.scale(size, size, size);
        out.submitCustomGeometry(ps, RenderTypes.entityCutout(model.skin(shiny)), (p, buf) -> model.draw(p, buf, placed, light, overlay));
        ps.popPose();
    }

    /** The soft round shadow every mob has, on the blocks under it (see EntityRenderer). */
    private static void shadow(PoseStack ps, SubmitNodeCollector out, ClientLevel level, double x, double y, double z, float radius) {
        if (unnamed || !Minecraft.getInstance().options.entityShadows().get()) return;
        java.util.List<net.minecraft.client.renderer.entity.state.EntityRenderState.ShadowPiece> pieces = new java.util.ArrayList<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(), under = new BlockPos.MutableBlockPos();
        for (int bx = (int) Math.floor(x - radius); bx <= (int) Math.floor(x + radius); bx++)
            for (int bz = (int) Math.floor(z - radius); bz <= (int) Math.floor(z + radius); bz++)
                for (int by = (int) Math.floor(y - 1); by <= (int) Math.floor(y + 0.01); by++) {
                    p.set(bx, by, bz);
                    var on = level.getBlockState(under.set(bx, by - 1, bz));
                    if (on.getRenderShape() == net.minecraft.world.level.block.RenderShape.INVISIBLE || !on.isCollisionShapeFullBlock(level, under)) continue;
                    var shape = on.getShape(level, under);
                    int bright = level.getMaxLocalRawBrightness(p);
                    if (shape.isEmpty() || bright <= 3) continue;
                    float dark = (float) ((1 - (y - by) * 0.5) * 0.5 * (0.25 + 0.75 * bright / 15.0));
                    if (dark > 0) pieces.add(new net.minecraft.client.renderer.entity.state.EntityRenderState.ShadowPiece((float) (bx - x), (float) (by - y), (float) (bz - z), shape, Math.min(1, dark)));
                }
        if (!pieces.isEmpty()) out.submitShadow(ps, radius, pieces);
    }

    /** Breathing: a slow, small stretch. */
    private static float idle(long now, int offset) {
        return (float) Math.sin((now + (offset & 4095)) / 420.0) * 0.04F;
    }

    private static void fighter(PoseStack ps, SubmitNodeCollector out, CameraRenderState cam, ClientLevel level, Battle b, Fighter f,
                                double x, double y, double z, double foeX, double foeZ, long now) {
        if (f.mine && f.in == 0) return;
        float size = 1;
        if (f.mine) size = Math.min(1, (now - f.in) / 250F);
        double dx = foeX - x, dz = foeZ - z, d = Math.max(0.01, Math.hypot(dx, dz));
        float lunge = (now - f.lunge) / 380F, hit = (now - f.hit) / 320F, faint = f.faint == 0 ? 0 : Math.min(1, (now - f.faint) / 700F);
        double ox = 0, oy = 0, oz = 0;
        Model model = Model.of(f.dex());
        Model.Pose pose = null;
        if (model != null) {   // its own animations, where it has them
            pose = Model.Pose.of("idle", clock(now, f.mine ? 0 : 900));
            float struck = (now - f.lunge) / 1000F, fell = (now - f.faint) / 1000F;
            if (model.has("attack") && struck >= 0 && struck < model.length("attack")) pose = Model.Pose.of("attack", struck);
            if (model.has("attack")) lunge = -1;
            if (f.faint != 0 && model.has("faint")) {
                pose = Model.Pose.of("faint", fell);
                faint = Math.max(0, Math.min(1, (fell - model.length("faint")) / 0.25F));   // lies there, then it's gone
            }
        }
        if (lunge >= 0 && lunge < 1) {   // at the other one and back
            double k = Math.sin(lunge * Math.PI) * 1.6;
            ox = dx / d * k;
            oz = dz / d * k;
            oy = Math.sin(lunge * Math.PI) * 0.35;
        }
        if (hit >= 0 && hit < 1) {
            double k = Math.sin(hit * Math.PI * 4) * 0.12 * (1 - hit);
            ox += -dz / d * k;
            oz += dx / d * k;
        }
        if (faint >= 1) return;
        size *= 1 - faint;
        if (model != null) mob(ps, out, cam, level, model, f.mon.shiny, x + ox, y + oy, z + oz, size, (float) Math.toDegrees(Math.atan2(-dx, dz)), pose, hit >= 0 && hit < 1);
        else cube(ps, out, cam, level, MOB, x + ox, y + oy, z + oz, size, (float) Math.toDegrees(Math.atan2(-dx, dz)), faint > 0 ? 0 : idle(now, f.mine ? 0 : 900), hit >= 0 && hit < 1);
        if (f.faint != 0) return;
        double above = y + 0.15 + (model == null ? 1 : model.height());
        int full = Math.round(12F * f.hp / f.mon.maxHp());
        if (f.hp > 0) full = Math.max(1, full);
        MutableComponent bar = Component.literal("█".repeat(full)).withStyle(full > 6 ? ChatFormatting.GREEN : full > 2 ? ChatFormatting.YELLOW : ChatFormatting.RED)
                .append(Component.literal("█".repeat(12 - full)).withStyle(ChatFormatting.DARK_GRAY));
        name(ps, out, cam, level, x, above, z, 0, bar, 0.6F);
        name(ps, out, cam, level, x, above, z, -11, Component.literal(f.mon.name() + "  Lv " + f.mon.level), 0.6F);
    }

    /** The ball: thrown from you in an arc, drops where the mob was, rocks, and holds or doesn't. */
    private static void ball(PoseStack ps, SubmitNodeCollector out, CameraRenderState cam, Minecraft mc, Battle b, float t) {
        Vec3 from = mc.player.getEyePosition();
        Identifier tex = Identifier.withDefaultNamespace("textures/block/" + (b.ballKind == Items.NETHERITE_BALL ? "netherite" : b.ballKind == Items.DIAMOND_BALL ? "diamond" : b.ballKind == Items.IRON_BALL ? "iron" : "copper") + "_block.png");
        double x, y, z;
        float turn = 0;
        if (t < 0.6F) {
            float k = t / 0.6F;
            x = from.x + (b.spawn.x - from.x) * k;
            z = from.z + (b.spawn.z - from.z) * k;
            y = from.y - 0.2 + (b.spawn.y + 0.5 - from.y) * k + Math.sin(k * Math.PI) * 1.2;
            turn = k * 720;
        } else {
            float k = Math.min(1, (t - 0.6F) / 0.25F);
            x = b.spawn.x;
            z = b.spawn.z;
            y = b.spawn.y + 0.5 * (1 - k * k);
            if (t > 1 && t < 2.3F) turn = (float) Math.sin((t - 1) * Math.PI * 4.6) * 25;
        }
        cube(ps, out, cam, mc.level, tex, x, y, z, 0.32F, turn, 0, false);
    }

    private static int light(ClientLevel level, double x, double y, double z) {
        return LightCoordsUtil.getLightCoords(level, BlockPos.containing(x, y + 0.5, z));
    }

    private static void name(PoseStack ps, SubmitNodeCollector out, CameraRenderState cam, ClientLevel level, double x, double y, double z, int up, Component text, float size) {
        if (unnamed || Minecraft.getInstance().gui.hud.isHidden()) return;   // F1
        ps.pushPose();
        ps.translate(x - cam.pos.x, y - cam.pos.y, z - cam.pos.z);
        ps.scale(size, size, size);
        out.submitNameTag(ps, Vec3.ZERO, up, text, true, light(level, x, y, z), cam);
        ps.popPose();
    }

    /** One mob: a block standing at x, y, z. */
    private static void cube(PoseStack ps, SubmitNodeCollector out, CameraRenderState cam, ClientLevel level, Identifier tex,
                             double x, double y, double z, float size, float yaw, float stretch, boolean red) {
        if (size <= 0.01F) return;
        int light = light(level, x, y, z), overlay = OverlayTexture.pack(0, OverlayTexture.v(red));
        ps.pushPose();
        ps.translate(x - cam.pos.x, y - cam.pos.y, z - cam.pos.z);
        ps.rotateDegrees(Axis.YP, -yaw);
        ps.scale(size * (1 - stretch / 2), size * (1 + stretch), size * (1 - stretch / 2));
        out.submitCustomGeometry(ps, RenderTypes.entityCutout(tex), (p, buf) -> {
            for (float[] f : FACES)
                for (int i = 0; i < 4; i++) {
                    int o = i * 3;
                    buf.addVertex(p, f[o], f[o + 1], f[o + 2]).setColor(-1).setUv(i == 0 || i == 3 ? 0 : 1, i < 2 ? 1 : 0)
                            .setOverlay(overlay).setLight(light).setNormal(p, f[12], f[13], f[14]);
                }
        });
        ps.popPose();
    }

    private static final float L = -0.5F, R = 0.5F;
    /** Four corners (from the outside: bottom left, bottom right, top right, top left) and the way each side faces. */
    private static final float[][] FACES = {
            {L, 0, R, R, 0, R, R, 1, R, L, 1, R, 0, 0, 1}, {R, 0, L, L, 0, L, L, 1, L, R, 1, L, 0, 0, -1},
            {R, 0, R, R, 0, L, R, 1, L, R, 1, R, 1, 0, 0}, {L, 0, L, L, 0, R, L, 1, R, L, 1, L, -1, 0, 0},
            {L, 1, R, R, 1, R, R, 1, L, L, 1, L, 0, 1, 0}, {L, 0, L, R, 0, L, R, 0, R, L, 0, R, 0, -1, 0}};
}
