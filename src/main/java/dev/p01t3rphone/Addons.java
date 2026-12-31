package dev.p01t3rphone;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.Identifier;

/** Apps that come in their own jar (add-ons, like Minecraft Earth): they register here as the game starts. */
public final class Addons {
    /** Something an add-on shows on the Maps app. */
    public record Pin(double x, double z, Identifier icon, String name) {
    }

    public abstract static class AddonApp {
        final String id, name, about;
        final boolean game;
        final Identifier icon;

        protected AddonApp(String id, String name, String about, boolean game, Identifier icon) {
            this.id = id;
            this.name = name;
            this.about = about;
            this.game = game;
            this.icon = icon;
        }

        protected abstract void draw(Canvas c);

        protected void opened() {
        }

        protected void closed() {
        }

        protected void scroll(double amount) {
        }

        /** True while the phone can't be put away: it goes in the off hand with Play mode on instead. */
        protected boolean busy() {
            return false;
        }

        // its own messages in Essential chats: "{id} words: code" (see MineFinder.sys)

        /** A message of its own in words, for the chat list and banners. */
        protected String chatText(String kind) {
            return name;
        }

        /** The line shown for one in the chat, "" to hide it, or null for a bubble with buttons. */
        protected String chatStatus(String kind, String who) {
            return "";
        }

        protected String[] chatButtons(String id) {
            return null;
        }

        protected void chatButton(String id, String which) {
        }

        protected List<Pin> pins() {
            return List.of();
        }
    }

    static final List<AddonApp> LIST = new ArrayList<>();

    private Addons() {
    }

    public static void register(AddonApp a) {
        LIST.add(a);
        HomeScreen.APPS.add(new HomeScreen.App(a.id, a.name, () -> PhoneUI.openAddon(a), a.about, a.game));
    }

    static Identifier icon(String id) {
        for (AddonApp a : LIST) if (a.id.equals(id)) return a.icon;
        return Tex.SETTINGS_APP;
    }

    static AddonApp byId(String id) {
        for (AddonApp a : LIST) if (a.id.equals(id)) return a;
        return null;
    }

    /** One of an add-on's chat messages: {@code kind:id:args}. */
    static MineFinder.Tag tag(String app, String payload, String label) {
        String[] k = payload.split(":", -1);
        if (k.length < 2 || !k[0].matches("[a-z]+") || !k[1].matches("[0-9]{6,12}")) return null;
        return new MineFinder.Tag(k[0], k[1], java.util.Arrays.copyOfRange(k, 1, k.length), label, app);
    }

    static boolean busy() {
        for (AddonApp a : LIST) if (a.busy()) return true;
        return false;
    }
}
