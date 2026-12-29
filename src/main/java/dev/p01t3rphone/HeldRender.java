package dev.p01t3rphone;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Draws the held phone through vanilla's two-handed map code: the map paper becomes the phone texture and the
 * screen is drawn over its blue area. Also remembers where the screen landed on the window so mouse clicks can be
 * mapped back to phone pixels.
 */
public final class HeldRender {
    public static final Identifier PHONE_TEX = Identifier.fromNamespaceAndPath("p01t3rphone", "textures/phone.png");

    // where the screen sits on phone_hand.png (32x32): texels x 9..22, y 3..26. The map paper spans -7..135.
    private static final float TEXEL = 142F / 32F;
    private static final float SIZE = 142F;
    static final int SCREEN_TX = 14, SCREEN_TY = 24;   // the screen, in texels
    static final int SCREEN_LEFT = 9, SCREEN_TOP = 3;   // its top left texel
    private static final float SCREEN_X = -7 + SCREEN_LEFT * TEXEL, SCREEN_Y = -7 + SCREEN_TOP * TEXEL;
    /** The item's front face sits half a pixel in front of the middle; the screen goes just in front of that. */
    private static final float FRONT_Z = -SIZE / 32F - 0.02F;

    /** Set while vanilla's two-handed map code is drawing the phone. */
    public static boolean drawing;
    /** Set while it's drawn in one hand. */
    public static boolean selfieHold;
    /** Frames, counted where the game draws the hands; and the frame the phone was last drawn in. */
    public static int frame, drawnFrame = -1;
    /** ...and that hand is the off hand (drawn a little bigger again). */
    public static boolean offHand;

    private static final Matrix4f proj = new Matrix4f(), view = new Matrix4f();
    private static boolean haveCamera;
    private static final Matrix3f inverse = new Matrix3f();
    private static float w0, w1, w2;            // the w row, to reject points behind the camera
    private static long drawnAt = Long.MIN_VALUE;

    private HeldRender() {
    }

    /** Hands get drawn with the HUD projection; keep it for click mapping. */
    public static void capture(Matrix4f viewRotation, Projection hud) {
        if (viewRotation == null || hud == null || hud.height() <= 0) return;
        view.set(viewRotation);
        // only x, y and w matter for mapping, which don't depend on the near/far planes
        proj.setPerspective(hud.fov() * ((float) Math.PI / 180F), hud.width() / hud.height(), 0.05F, 100F);
        haveCamera = true;
    }

    /** Should the hands be replaced by the phone this frame? */
    /** Camera open (and unlocked): hold the phone up whatever way you look. */
    public static boolean cameraRaised() {
        return PhoneUI.page == PhoneUI.Page.CAMERA && !LockScreen.locked;
    }

    /**
     * The hand holding the phone alone, or null when both hands hold it. Set with the hand key; the selfie camera
     * always uses one hand (the right one, unless you picked the left).
     */
    public static net.minecraft.world.entity.HumanoidArm oneHand() {
        if (selfie() || PhoneConfig.hand != 1)
            return PhoneConfig.hand == 0 ? net.minecraft.world.entity.HumanoidArm.LEFT : net.minecraft.world.entity.HumanoidArm.RIGHT;
        return null;
    }

    /** The Camera's selfie mode is on: your player holds the phone out at arm's length. */
    public static boolean selfie() {
        return CameraApp.selfieActive();
    }

    /** Camera open in your hands (not mid-photo): the world gets copied for its live view. */
    public static boolean wantsPreview() {
        return Phone.held() && cameraRaised() && !CameraApp.capturing() && !selfie();
    }

    public static boolean visible() {
        if (CameraApp.capturing()) return false;   // out of the photo
        return Phone.anim > 0 || Phone.held;
    }

    /** Vanilla's "inverse arm height": 0 = fully raised, 1 = out of view. */
    /** How much of the hands' sway and walking bob is left: SteadyHold's share, none in Play mode. */
    public static float sway() {
        return Phone.playing() ? 0 : 1 - PhoneConfig.steadyHold / 100F;
    }

    public static float lowered(float partialTicks) {
        float a = Phone.prevAnim + (Phone.anim - Phone.prevAnim) * partialTicks;
        a = Math.max(0, Math.min(1, a));
        return Math.max(1 - a * a * (3 - 2 * a), swapDrop());
    }

    // switching hands: the phone dips out of view, changes hands at the bottom, and comes back up
    private static final float SWAP_MS = 340F;
    private static long swapAt = -1;
    private static int swapTo;
    private static boolean swapped;

    /** The hand key while the phone's out: changes hands with the dip (more presses go on to the next hand). */
    public static void swapHand(int to) {
        swapTo = to;
        if (swapAt < 0 || swapped) {   // not dipping yet, or already back on the way up: dip again
            swapAt = net.minecraft.util.Util.getMillis();
            swapped = false;
        }
    }

    /** The hand the phone's going to (where another press of the hand key starts from). */
    public static int handAfterSwap() {
        return swapAt >= 0 && !swapped ? swapTo : PhoneConfig.hand;
    }

    private static float swapDrop() {
        if (swapAt < 0) return 0;
        float t = (net.minecraft.util.Util.getMillis() - swapAt) / SWAP_MS;
        if (t >= 0.5F && !swapped) {   // out of view: change hands
            swapped = true;
            PhoneConfig.hand = swapTo;
            PhoneConfig.save();
        }
        if (t >= 1) {
            swapAt = -1;
            swapped = false;
            return 0;
        }
        float k = t < 0.5F ? t / 0.5F : (1 - t) / 0.5F;
        return 0.85F * k * k * (3 - 2 * k);
    }

    // the hands shaking when you're hurt: how much (eased), and the next buzz
    private static float shake;
    private static long shakeAt, buzzAt, buzzEnd;
    private static final java.util.Random RNG = new java.util.Random();

    /**
     * Hurt hands shake: below a quarter health the hands and phone tremble, more the lower it goes, and now and
     * then the phone buzzes in them (hard to read).
     */
    public static void tremble(PoseStack ps) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        float max = Math.max(1, mc.player.getMaxHealth()), frac = mc.player.isCreative() || mc.player.isSpectator() ? 1 : mc.player.getHealth() / max;
        float want = Math.max(0, Math.min(1, (0.25F - frac) / 0.2F));   // from a quarter health down, worst at 5%
        long now = net.minecraft.util.Util.getMillis();
        float dt = shakeAt == 0 ? 0 : Math.min(0.1F, (now - shakeAt) / 1000F);
        shakeAt = now;
        shake += (want - shake) * Math.min(1, dt * 3);
        if (shake < 0.01F) return;
        float k = shake, t = now / 1000F;
        // the tremble: a few wobbles at different speeds, so it never settles into a pattern
        float dx = (float) (Math.sin(t * 29) + 0.6 * Math.sin(t * 47 + 1.3) + 0.4 * Math.sin(t * 71 + 2.1));
        float dy = (float) (Math.sin(t * 33 + 0.7) + 0.6 * Math.sin(t * 53 + 2.4) + 0.4 * Math.sin(t * 67 + 0.2));
        float rz = (float) (Math.sin(t * 23 + 1.1) + 0.5 * Math.sin(t * 61 + 0.4));
        ps.translate(dx * 0.003F * k, dy * 0.003F * k, 0);
        ps.rotateDegrees(Axis.ZP, rz * 0.7F * k);
        ps.rotateDegrees(Axis.XP, dy * 0.4F * k);
        // the buzz: short bursts, more often the worse it gets
        if (now >= buzzAt) {
            buzzEnd = now + 250 + RNG.nextInt(200);
            buzzAt = now + (long) ((3200 - 2200 * k) * (0.6F + RNG.nextFloat() * 0.8F));
        }
        if (now < buzzEnd) {
            float b = 0.002F * (0.4F + k);
            ps.translate((RNG.nextFloat() * 2 - 1) * b, (RNG.nextFloat() * 2 - 1) * b, 0);
            ps.rotateDegrees(Axis.ZP, (RNG.nextFloat() * 2 - 1) * 0.6F * (0.4F + k));
        }
    }

    /** Replaces vanilla's renderMap for the phone. Starts from the same transform vanilla applies to the map. */
    public static void drawPhone(PoseStack ps, SubmitNodeCollector out, int light) {
        ps.rotateDegrees(Axis.YP, 180.0F);
        ps.rotateDegrees(Axis.ZP, 180.0F);
        ps.scale(0.38F, 0.38F, 0.38F);
        ps.translate(-0.5F, -0.5F, 0.0F);
        ps.scale(0.0078125F, 0.0078125F, 0.0078125F);
        PhoneUI.updateSize();
        float s = PhoneUI.appliedSize / 100F * (selfieHold ? 1.5625F : 1F);   // in one hand (either hand) it's held closer: the bigger size
        boolean land = Phone.landscape();
        // turning: the phone swings round to the new way up instead of jumping (and drops a little going sideways)
        long now = net.minecraft.util.Util.getMillis();
        float dt = turnAt == 0 ? 0 : Math.min(0.1F, (now - turnAt) / 1000F);
        turnAt = now;
        if (land != turnLand) {
            turn += land ? 90 : -90;   // start from how it looked: the new layout turned back the old way
            turnLand = land;
        }
        turn *= (float) Math.exp(-dt * 14);
        if (Math.abs(turn) < 0.3F) turn = 0;
        lower += ((land ? 1 : 0) - lower) * Math.min(1, dt * 14);
        ps.translate(0, 12 * lower, 0);   // sideways: a little lower, out of the middle of the view
        ps.translate(64, 64, 0);
        ps.scale(s, s, s);
        if (turn != 0) ps.rotateDegrees(Axis.ZP, turn);
        ps.translate(-64, -64, 0);

        // the phone body: a real item model built from the texture by Minecraft's own item generator
        // (front, back and a stitched side wall along every pixel edge), lit like any held item
        ps.pushPose();
        ps.translate(64, 64, 0);
        if (land) ps.rotateDegrees(Axis.ZP, -90.0F);   // sideways: the top to the left, the home button to the right
        ps.rotateDegrees(Axis.XP, 180.0F);            // item space is y-up and faces +z; the map is y-down and faces -z
        ps.scale(SIZE, SIZE, SIZE);   // item rendering centres the 0..1 model on this point itself
        PhoneItem.submit(ps, out, light, true);
        ps.popPose();

        // the screen, upright either way (turned sideways it's wider than tall)
        float px = (land ? SCREEN_TY : SCREEN_TX) * TEXEL / PhoneUI.W;   // map units per phone pixel
        ps.pushPose();
        if (land) ps.translate(SCREEN_Y, SCREEN_X, FRONT_Z);   // the screen rectangle turned about the middle (64, 64)
        else ps.translate(SCREEN_X, SCREEN_Y, FRONT_Z);
        ps.scale(px, px, 1);
        remember(ps.last().pose());
        updateHover();
        Canvas c = new Canvas(ps, out, PhoneUI.W, PhoneUI.H);
        PhoneUI.draw(c);
        c.flush();
        ps.popPose();
    }

    // the turn still to go (degrees), which way up it was last, and how far lowered it is (0 upright .. 1 sideways)
    private static float turn, lower;
    private static boolean turnLand;
    private static long turnAt;

    private static java.lang.reflect.Method irisInUse;
    private static boolean irisLooked;

    /** Is a shader pack drawing the hands (Iris's own hand pass)? */
    public static boolean shaderHands() {
        if (!irisLooked) {
            irisLooked = true;
            if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("iris")) {
                try {
                    irisInUse = Class.forName("net.irisshaders.iris.Iris").getMethod("isPackInUseQuick");
                } catch (Throwable t) {
                    Phone.LOG.warn("Couldn't find Iris's shader check: {}", t.toString());
                }
            }
        }
        if (irisInUse == null) return false;
        try {
            return Boolean.TRUE.equals(irisInUse.invoke(null));
        } catch (Throwable t) {
            irisInUse = null;
            return false;
        }
    }

    /** Iris puts the hurt tilt and walking bob into its hand projection; the same here. */
    private static Matrix4f shaderBob() {
        try {
            Minecraft mc = Minecraft.getInstance();
            var cam = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
            PoseStack b = new PoseStack();
            var inv = (dev.p01t3rphone.mixin.GameRendererInvoker) (Object) mc.gameRenderer;
            inv.p01t3rphone$bobHurt(cam, b);
            if (mc.options.bobView().get()) inv.p01t3rphone$bobView(cam, b);
            return new Matrix4f(b.last().pose());
        } catch (Throwable t) {
            return new Matrix4f();
        }
    }

    private static void remember(Matrix4f pose) {
        if (!haveCamera) return;
        // vanilla turns the hands' pose back by the camera turn, so it goes back in here; a shader pack (Iris) draws
        // the hands in its own pass with a plain pose and sets the model-view itself, so that's used instead
        Matrix4f m = new Matrix4f(proj);
        if (shaderHands()) m.mul(shaderBob()).mul(com.mojang.blaze3d.systems.RenderSystem.getModelViewStack());
        else m.mul(view);
        m.mul(pose);
        // screen pixels (u, v, 0) -> clip space is a 3x3 projective map on (u, v, 1)
        Matrix3f h = new Matrix3f(m.m00(), m.m01(), m.m03(), m.m10(), m.m11(), m.m13(), m.m30(), m.m31(), m.m33());
        if (Math.abs(h.determinant()) < 1e-12F) return;
        inverse.set(h).invert();
        PhoneShot.remember(m);
        w0 = m.m03();
        w1 = m.m13();
        w2 = m.m33();
        drawnAt = System.nanoTime();
    }

    /**
     * Window position (as the mouse reports it) to phone pixels, or null if the phone wasn't drawn just now
     * (third person, F1, a screen covering it...).
     */
    static float[] toPhone(double winX, double winY) {
        if (System.nanoTime() - drawnAt > 250_000_000L) return null;
        var win = Minecraft.getInstance().getWindow();
        int sw = win.getScreenWidth(), sh = win.getScreenHeight();
        if (sw <= 0 || sh <= 0) return null;
        float nx = (float) (2 * winX / sw - 1), ny = (float) (1 - 2 * winY / sh);
        Vector3f p = inverse.transform(new Vector3f(nx, ny, 1));
        if (Math.abs(p.z) < 1e-9F) return null;
        float u = p.x / p.z, v = p.y / p.z;
        if (w0 * u + w1 * v + w2 <= 0) return null;
        return new float[]{u, v};
    }

    static boolean onScreen(float[] p) {
        return p != null && p[0] >= 0 && p[0] < PhoneUI.W && p[1] >= 0 && p[1] < PhoneUI.H;
    }

    private static void updateHover() {
        Minecraft mc = Minecraft.getInstance();
        float[] p = mc.mouseHandler.isMouseGrabbed() || !Phone.usable() ? null : toPhone(Phone.mouseX(), Phone.mouseY());
        PhoneUI.rawX = p == null ? Float.NaN : p[0];
        PhoneUI.rawY = p == null ? Float.NaN : p[1];
        if (onScreen(p)) {
            PhoneUI.mx = p[0];
            PhoneUI.my = p[1];
        } else {
            PhoneUI.mx = PhoneUI.my = Float.NaN;
        }
    }
}
