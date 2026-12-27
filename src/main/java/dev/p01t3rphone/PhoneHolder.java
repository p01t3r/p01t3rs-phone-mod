package dev.p01t3rphone;

/** Added to AvatarRenderState: is this player model the local player holding the phone? */
public interface PhoneHolder {
    boolean p01t3rphone$holding();

    void p01t3rphone$setHolding(boolean holding);

    /** Selfie camera: one arm out, the phone turned back toward the face. */
    boolean p01t3rphone$selfie();

    void p01t3rphone$setSelfie(boolean selfie);

    /** Which hand holds it: 0 left, 1 both, 2 right. Landscape: held sideways. (Your own player only.) */
    int p01t3rphone$hand();

    void p01t3rphone$setHand(int hand, boolean landscape);

    boolean p01t3rphone$landscape();
}
