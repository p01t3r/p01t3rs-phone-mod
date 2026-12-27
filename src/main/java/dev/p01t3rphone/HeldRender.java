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

    // where the screen sits on phone_hand.png (32x32): texels x 9..22, y 4..25. The map paper spans -7..135.
    private static final float TEXEL = 142F / 32F;
    private static final float SIZE = 142F;
    static final int SCREEN_TX = 14, SCREEN_TY = 22;   // the screen, in texels
    private static final float SCREEN_X = -7 + 9 * TEXEL, SCREEN_Y = -7 + 4 * TEXEL;
    /** The item's front face sits half a pixel in front of the middle; the screen goes just in front of that. */
    private static final float FRONT_Z = -SIZE / 32F - 0.02F;

    /** Set while vanilla's two-handed map code is drawing the phone. */
    public static boolean drawing;
    /** Set while it's drawn in one hand. */
    public static boolean selfieHold;

    private static final Matrix4f proj = new Matrix4f(), view = new Matrix4f();
    private static boolean haveCamera;
    private static final Matrix3f inverse = new Matrix3f();
    private static float w0, w1, w2;            // the w row, to reject points behind the camera
    private static long drawnAt = Long.MIN_VALUE;

    private HeldRender() {
    }

    /** Hands get drawn with the HUD projection and the camera's view rotation; keep both for click mapping. */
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
    public static float lowered(float partialTicks) {
        float a = Phone.prevAnim + (Phone.anim - Phone.prevAnim) * partialTicks;
        a = Math.max(0, Math.min(1, a));
        return 1 - a * a * (3 - 2 * a);
    }

    /** Replaces vanilla's renderMap for the phone. Starts from the same transform vanilla applies to the map. */
    public static void drawPhone(PoseStack ps, SubmitNodeCollector out, int light) {
        ps.rotateDegrees(Axis.YP, 180.0F);
        ps.rotateDegrees(Axis.ZP, 180.0F);
        ps.scale(0.38F, 0.38F, 0.38F);
        ps.translate(-0.5F, -0.5F, 0.0F);
        ps.scale(0.0078125F, 0.0078125F, 0.0078125F);
        PhoneUI.updateSize();
        float s = PhoneUI.appliedSize / 100F * (selfieHold ? 1.25F : 1F);   // in one hand it's held a bit closer
        boolean land = PhoneConfig.landscape;
        if (land) ps.translate(0, 12, 0);   // sideways: a little lower, out of the middle of the view
        ps.translate(64, 64, 0);
        ps.scale(s, s, s);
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

    private static void remember(Matrix4f pose) {
        if (!haveCamera) return;
        Matrix4f m = new Matrix4f(proj).mul(view).mul(pose);
        // screen pixels (u, v, 0) -> clip space is a 3x3 projective map on (u, v, 1)
        Matrix3f h = new Matrix3f(m.m00(), m.m01(), m.m03(), m.m10(), m.m11(), m.m13(), m.m30(), m.m31(), m.m33());
        if (Math.abs(h.determinant()) < 1e-12F) return;
        inverse.set(h).invert();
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
        float[] p = mc.mouseHandler.isMouseGrabbed() || !Phone.usable() ? null : toPhone(mc.mouseHandler.xpos(), mc.mouseHandler.ypos());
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
