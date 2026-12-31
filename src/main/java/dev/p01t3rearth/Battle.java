package dev.p01t3rearth;

import dev.p01t3rearth.Dex.Move;
import dev.p01t3rearth.Dex.Species;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import net.minecraft.world.level.Level;

/**
 * A turn-based battle with one wild mob. A turn is worked out in one go when you choose; what happened is then played
 * back step by step (the words on the phone, the HP bars, and the mobs in the world).
 */
public final class Battle {
    /** The battle that's on, or null. */
    public static Battle now;
    private static final double LEAVE = 24;
    private static final RandomGenerator RNG = RandomGenerator.getDefault();
    private static final Map<String, Integer> hurt = new HashMap<>();   // wild mobs you ran from, and the HP they had left

    /** A raised or lowered stat: A attack, D defense, S speed, C accuracy. */
    private record Mod(char stat, float by, int[] turns) {
    }

    public static final class Fighter {
        public final Mon mon;
        public final boolean mine;
        final List<Mod> mods = new ArrayList<>();
        final Set<String> once = new HashSet<>();
        int burn, poison, wither, dot, dotSize, dizzy, spikes;
        boolean frozen, stunned, dodge, decoy, focus, block, hidden, acted;
        String last = "";
        // what's shown: follows the playback, not the maths
        public float hp;
        float hpTo;
        public String status = "";
        String statusTo = "";
        public long lunge, hit, faint, in;   // when each animation started (0: not yet)

        Fighter(Mon mon, boolean mine) {
            this.mon = mon;
            this.mine = mine;
            hp = hpTo = mon.hp;
        }

        public Species dex() {
            return mon.dex();
        }

        float mod(char stat) {
            float m = 1;
            for (Mod x : mods) if (x.stat == stat) m += x.by;
            return Math.max(0.25F, m);
        }

        float stat(char stat) {
            return mon.stat(stat == 'A' ? 1 : stat == 'D' ? 2 : 3) * mod(stat);
        }

        String state() {
            return mon.hp <= 0 ? "Fainted" : frozen ? "Frozen" : burn > 0 ? "Burnt" : poison > 0 ? "Poisoned" : wither > 0 ? "Withered" : dizzy > 0 ? "Dizzy" : "";
        }

        String name() {
            return mine ? mon.name() : "Wild " + mon.species;
        }
    }

    private record Step(String text, int ms, Runnable show, Fighter f, float a, float b, String sa, String sb) {
    }

    public enum End { WON, CAUGHT, FLED, LOST }

    public final Spawns.Wild spawn;
    public final Fighter wild;
    Fighter you;             // the one fighting, by the maths
    public Fighter shown;    // the one on show: catches up with the playback
    /** Where yours stands in the world. */
    public double yourX, yourY, yourZ;
    public String text = "";
    /** Everything that's happened, oldest first; "#" starts a turn. */
    public final List<String> log = new ArrayList<>();
    private int turns;
    public End end;
    public final boolean auto;   // your buddy, by itself: the phone stays as it is
    private String won = "";
    public long textAt;
    private final Deque<Step> steps = new ArrayDeque<>();
    private long nextAt;
    private boolean mustSwap;
    private final Level level;
    public long ballAt;        // a ball is being thrown (its animation), and whether it holds
    public boolean ballHolds;
    public Items ballKind;

    private Battle(Spawns.Wild spawn, Mon first, Level level, boolean auto) {
        this.auto = auto;
        this.spawn = spawn;
        this.level = level;
        Mon w = Mon.make(spawn.species, spawn.level);
        w.shiny = spawn.shiny;
        w.hp = Math.min(w.maxHp(), hurt.getOrDefault(spawn.key, w.maxHp()));
        wild = new Fighter(w, false);
        you = shown = new Fighter(first, true);
    }

    /** Starts one, or says why it can't. */
    public static boolean start(Spawns.Wild spawn) {
        if (now != null) return false;
        Player.begin();
        Mon first = Player.party().stream().filter(m -> m.hp > 0).findFirst().orElse(null);
        if (first == null) {
            Earth.tell(Player.party().isEmpty() ? "Your party is empty" : "Your party has fainted. Feed them berries, or walk");
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        now = new Battle(spawn, first, mc.level, false);
        Player.seen(spawn.species);
        now.say("A wild " + (spawn.shiny ? "shiny " : "") + spawn.species.name + " wants to fight!", 1100, null);
        Fighter f = now.you;
        now.say("Go, " + first.name() + "!", 700, () -> f.in = Util.getMillis());
        now.stand(mc);
        return true;
    }

    // ------------------------------------------------------------------ auto battle

    private static long autoAt;
    private static boolean toldFaint;
    private static final Set<String> toldShiny = new HashSet<>();

    /** The battle you're in yourself, or null (your buddy's own don't count). */
    public static Battle manual() {
        return now == null || now.auto ? null : now;
    }

    /** Your buddy leaves the battle it's in, and doesn't start another for a moment. */
    public static void pause() {
        autoAt = Util.getMillis() + 3000;
        if (now != null && now.auto) drop();
    }

    public static void toggleAuto() {
        Save.Data d = Save.get();
        Mon b = Player.buddy();
        if (!d.auto && b == null) {
            Earth.tell("Pick a buddy first");
            return;
        }
        if (!d.auto && b.moves().stream().noneMatch(m -> m.power() > 0)) {
            Earth.tell(b.name() + " needs a move that does damage");
            return;
        }
        d.auto = !d.auto;
        toldFaint = false;
        if (!d.auto) pause();
        autoAt = 0;
        Save.changed();
    }

    /** Auto battle is on: your buddy takes on the nearest wild mob in reach, never a shiny one, nor one it can't get anything from any more. */
    private static void autoStart(Minecraft mc) {
        Save.Data d = Save.get();
        if (!d.auto || Util.getMillis() < autoAt || !mc.player.isAlive() || mc.player.isSpectator()) return;
        if (mc.gui.screen() instanceof Pc || mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.BeaconScreen) return;
        autoAt = Util.getMillis() + 500;
        Mon b = Player.buddy();
        if (b == null) return;
        Spawns.Wild near = null;
        double best = World.REACH;
        for (Spawns.Wild w : Spawns.around()) {
            double far = w.distance(mc.player.getX(), mc.player.getY(), mc.player.getZ());
            if (far > World.REACH) continue;
            if (w.shiny) {
                if (toldShiny.add(w.key)) Earth.tell("A shiny " + w.species.name + " is nearby!");
                continue;
            }
            if (far > best || d.rewarded.containsKey(w.key)) continue;
            best = far;
            near = w;
        }
        if (near == null) return;
        if (b.hp <= 0) {
            if (!toldFaint) Earth.tell(b.name() + " fainted. Heal it to go on");
            toldFaint = true;
            return;
        }
        if (b.moves().stream().noneMatch(m -> m.power() > 0)) return;
        toldFaint = false;
        now = new Battle(near, b, mc.level, true);
        Player.seen(near.species);
        Fighter f = now.you;
        now.say("Go, " + b.name() + "!", 700, () -> f.in = Util.getMillis());
        now.stand(mc);
    }

    /** What your buddy does with its turn: heals when it's low, else what should hurt most. */
    private Move best() {
        Move pick = null;
        double high = -1;
        for (Move m : you.mon.moves()) {
            if (!canUse(m)) continue;
            boolean heals = m.power() == 0 && m.fx().length > 0 && m.fx()[0].contains("heal:");
            double v = heals ? you.mon.hp < you.mon.maxHp() * 0.35F && !you.last.equals(m.name()) ? 1e6 : 0
                    : m.power() * wild.dex().takes(m.type()) * m.accuracy() / 100.0 * (m.has("boom") ? 0.001 : 1);
            if (v > high) {
                high = v;
                pick = m;
            }
        }
        return pick;
    }

    private void autoOver() {
        autoAt = Util.getMillis() + 1500;
        if (end == End.WON && !won.isEmpty()) Earth.tell(you.mon.name() + " beat " + wild.mon.species + "! " + won);
        if (end == End.LOST) {
            toldFaint = true;
            Earth.tell(you.mon.name() + " fainted. Heal it to go on");
        }
    }

    /** Yours stands a few blocks from the wild mob, on your side of it. */
    private void stand(Minecraft mc) {
        double dx = mc.player.getX() - spawn.x, dz = mc.player.getZ() - spawn.z, d = Math.hypot(dx, dz);
        if (d < 0.5) {
            dx = 1;
            dz = 0;
            d = 1;
        }
        dx /= d;
        dz /= d;
        // off the line between you, on the side away from the phone, so you see both
        double side = mc.options.mainHand().get() == net.minecraft.world.entity.HumanoidArm.RIGHT ? 1 : -1;
        double off = d < 5.5 ? 2.6 : 1.7, near = Math.min(3, Math.max(1, d - 2.5));
        yourX = spawn.x + dx * near + dz * off * side;
        yourZ = spawn.z + dz * near - dx * off * side;
        yourY = World.floor(mc.level, yourX, spawn.y, yourZ);
    }

    // ------------------------------------------------------------------ playback

    private void say(String text, int ms, Runnable show) {
        steps.add(new Step(text, ms, show, you, you.mon.hp, wild.mon.hp, you.state(), wild.state()));
    }

    /** Still telling what happened: nothing to choose yet. */
    public boolean playing() {
        return !steps.isEmpty() || Util.getMillis() < nextAt;
    }

    public boolean mustSwap() {
        return mustSwap && !playing();
    }

    static void tick(Minecraft mc) {
        Battle b = now;
        if (b == null) {
            autoStart(mc);
            return;
        }
        if (b.auto && b.end == null && Player.buddy() != b.you.mon) {   // not your buddy any more
            pause();
            return;
        }
        if (b.end == null && (mc.level != b.level || !mc.player.isAlive() || b.spawn.distance(mc.player.getX(), mc.player.getY(), mc.player.getZ()) > LEAVE)) b.flee(true);
        long t = Util.getMillis();
        while (t >= b.nextAt && !b.steps.isEmpty()) {
            Step s = b.steps.poll();
            b.log.add(s.text);
            if (s.text.startsWith("#")) continue;
            b.text = s.text;
            b.textAt = t;
            b.shown = s.f;
            b.shown.hpTo = s.a;
            b.wild.hpTo = s.b;
            b.shown.statusTo = s.sa;
            b.wild.statusTo = s.sb;
            if (s.show != null) s.show.run();
            b.nextAt = t + s.ms;
        }
        for (Fighter f : new Fighter[]{b.shown, b.wild}) {   // bars slide to where they should be
            float speed = Math.max(0.5F, f.mon.maxHp() / 25F);
            f.hp = f.hp > f.hpTo ? Math.max(f.hpTo, f.hp - speed) : Math.min(f.hpTo, f.hp + speed);
            f.status = f.statusTo;
        }
        if (b.end != null && !b.playing()) {
            now = null;
            if (b.auto) b.autoOver();
            Earth.battleOver(b);
        } else if (b.auto && b.ready()) {
            Move m = b.best();
            if (m == null) pause();
            else b.use(m);
        }
    }

    /** Left the world: it ends there and then. */
    static void drop() {
        if (now == null) return;
        if (now.end == null) now.flee(true);
        now = null;
    }

    // ------------------------------------------------------------------ your choices

    private boolean ready() {
        return now == this && end == null && !playing();
    }

    public boolean canUse(Move m) {
        return !(m.has("once") && you.once.contains(m.name())) && !(m.has("norepeat") && you.last.equals(m.name()));
    }

    public void use(Move m) {
        if (!ready() || mustSwap || !canUse(m)) return;
        turn(m, null);
    }

    public void swap(Mon to) {
        if (!ready() || to == you.mon || to.hp <= 0) return;
        boolean free = mustSwap;   // sending the next one in after a faint isn't a turn
        Runnable go = () -> {
            if (!free) say("Come back, " + you.mon.name() + "!", 600, null);
            Fighter f = new Fighter(to, true);
            you = f;
            say("Go, " + to.name() + "!", 800, () -> f.in = Util.getMillis());
        };
        mustSwap = false;
        if (free) go.run();
        else turn(null, go);
    }

    public void feed(Items berry) {
        if (!ready() || mustSwap || berry.heal == 0 || you.mon.hp >= you.mon.maxHp() || !berry.take()) return;
        turn(null, () -> {
            you.mon.heal(Math.max(1, you.mon.maxHp() * berry.heal / 100));
            say(you.mon.name() + " ate " + berry.label, 900, null);
        });
    }

    /** The chance of catching it with this ball, in %. */
    public float chance(Items ball) {
        if (ball == Items.NETHERITE_BALL) return 100;
        float lost = 100F * (wild.mon.maxHp() - wild.mon.hp) / wild.mon.maxHp();
        return Math.min(100, (wild.dex().rarity.catchChance + lost * 0.5F) * ball.ball);
    }

    public void throwBall(Items ball) {
        if (!ready() || mustSwap || ball.ball == 0) return;
        float chance = chance(ball);
        if (!ball.take()) return;
        boolean caught = RNG.nextFloat() * 100 < chance;
        Runnable go = () -> {
            say("You threw a " + ball.label + "!", 2400, () -> {
                ballAt = Util.getMillis();
                ballHolds = caught;
                ballKind = ball;
            });
            if (caught) caught();
            else say(wild.mon.name() + " broke free!", 900, () -> ballAt = 0);
        };
        turn(null, go);
    }

    public void flee() {
        if (ready()) flee(false);
    }

    private void flee(boolean left) {
        steps.clear();
        nextAt = 0;
        end = End.FLED;
        hurt.put(spawn.key, wild.mon.hp);
        say(left ? "You left the battle" : "Got away safely", left ? 1 : 900, null);
        Save.changed();
    }

    // ------------------------------------------------------------------ a turn

    /** Your move, or something else that takes your turn (which goes first); then theirs, and what lingers. */
    private void turn(Move mine, Runnable other) {
        say("#Turn " + ++turns, 0, null);
        you.acted = wild.acted = false;
        you.block = you.hidden = wild.block = wild.hidden = false;
        Move theirs = choose();
        if (other != null) {
            other.run();
            if (end != null) return;
            you.last = "";
            act(wild, you, theirs);
        } else {
            boolean a = mine.has("first"), b = theirs.has("first");
            float sa = you.stat('S'), sb = wild.stat('S');
            boolean first = a != b ? a : sa != sb ? sa > sb : RNG.nextBoolean();
            if (first) act(you, wild, mine);
            else act(wild, you, theirs);
            if (end == null && you.mon.hp > 0 && wild.mon.hp > 0) {
                if (first) act(wild, you, theirs);
                else act(you, wild, mine);
            }
        }
        for (Fighter f : new Fighter[]{you, wild}) if (you.mon.hp > 0 && wild.mon.hp > 0) lingers(f);
        settle();
        Save.changed();
    }

    /** The wild mob picks any move it knows, leaving out ones that would do nothing. */
    private Move choose() {
        List<Move> can = new ArrayList<>();
        for (Move m : wild.mon.moves()) {
            if (m.has("once") && wild.once.contains(m.name()) || m.has("norepeat") && wild.last.equals(m.name())) continue;
            boolean heals = m.power() == 0 && m.fx().length > 0 && m.fx()[0].contains("heal:");
            if (heals && wild.mon.hp > wild.mon.maxHp() * 0.7F) continue;
            can.add(m);
            if (m.power() > 0) can.add(m);   // attacks twice as likely
        }
        return can.isEmpty() ? wild.mon.moves().get(0) : can.get(RNG.nextInt(can.size()));
    }

    private void act(Fighter f, Fighter foe, Move m) {
        f.acted = true;
        if (f.frozen || f.stunned) {
            boolean ice = f.frozen;
            f.frozen = f.stunned = false;
            f.last = "";
            say(f.name() + (ice ? " is frozen solid!" : " can't move!"), 900, null);
            return;
        }
        if (f.dizzy > 0) {
            f.dizzy--;
            if (RNG.nextBoolean()) {
                f.last = "";
                say(f.name() + " is too dizzy to move!", 900, null);
                return;
            }
        }
        f.last = m.name();
        if (m.has("once")) f.once.add(m.name());
        say(f.name() + " used " + m.name() + "!", 750, m.power() > 0 ? () -> f.lunge = Util.getMillis() : null);
        boolean aimed = m.power() > 0 || aimsAtFoe(m);
        boolean sure = m.has("sure") || f.focus;
        if (aimed) {
            if (foe.hidden || foe.block && m.power() > 0) {
                say(foe.hidden ? foe.name() + " is underground!" : foe.name() + " blocked it!", 900, null);
                return;
            }
            boolean miss = foe.dodge || !sure && RNG.nextFloat() * 100 >= m.accuracy() * f.mod('C') || !sure && foe.decoy && RNG.nextBoolean();
            foe.dodge = foe.decoy = false;
            if (miss) {
                say("It missed!", 800, null);
                return;
            }
        }
        int dealt = m.power() > 0 ? strike(f, foe, m) : 0;
        for (String fx : m.fx()) effect(f, foe, fx, dealt);
        if (m.power() > 0 && foe.spikes > 0 && f.mon.hp > 0 && f.poison == 0) {
            f.poison = 4;
            say(f.name() + " was poisoned by the spikes!", 850, null);
        }
    }

    private static boolean aimsAtFoe(Move m) {
        for (String f : m.fx())
            if (f.startsWith("foe") || f.equals("burn") || f.equals("poison") || f.equals("wither") || f.equals("freeze") || f.equals("dizzy")) return true;
        return false;
    }

    /** Damage: level, power, Attack against Defense, both of the target's types, a little luck. Returns how much. */
    private int strike(Fighter f, Fighter foe, Move m) {
        int power = m.power();
        for (String x : m.fx()) if (x.startsWith("night:") && Spawns.night(level)) power = Integer.parseInt(x.substring(6));
        boolean crit = f.focus || RNG.nextInt(m.has("crit") ? 4 : 20) == 0;
        f.focus = false;
        float def = foe.stat('D');
        if (m.has("pierce")) def = Math.min(def, foe.mon.stat(2));
        float type = foe.dex().takes(m.type());
        float d = ((2F * f.mon.level / 5 + 2) * power * f.stat('A') / def / 50 + 2) * type * (crit ? 1.5F : 1) * (0.85F + RNG.nextFloat() * 0.15F);
        int dealt = Math.max(1, Math.min(foe.mon.hp, Math.round(d)));
        foe.mon.hp -= dealt;
        String how = type == 1 ? "It hit!" : "It's " + Dex.effect(type).toLowerCase(java.util.Locale.ROOT) + (type > 1 ? "!" : "");
        say((crit ? "Critical hit! " : "") + how, 850, () -> foe.hit = Util.getMillis());
        return dealt;
    }

    private void effect(Fighter f, Fighter foe, String fx, int dealt) {
        String[] p = fx.split(":");
        switch (p[0]) {
            case "chance" -> {
                if (foe.mon.hp > 0 && RNG.nextInt(100) < Integer.parseInt(p[1])) effect(f, foe, p[2], dealt);
            }
            case "burn", "poison", "wither", "freeze", "stun", "dizzy" -> afflict(foe, p[0]);
            case "drain" -> {
                if (f.mon.hp > 0 && f.mon.hp < f.mon.maxHp()) {
                    f.mon.heal(Math.max(1, dealt * Integer.parseInt(p[1]) / 100));
                    say(f.name() + " drained some HP", 800, null);
                }
            }
            case "recoil" -> {
                f.mon.hp = Math.max(0, f.mon.hp - Math.max(1, dealt * Integer.parseInt(p[1]) / 100));
                say(f.name() + " was hurt by it too", 800, () -> f.hit = Util.getMillis());
            }
            case "boom" -> f.mon.hp = 0;
            case "dot" -> {
                if (foe.mon.hp > 0) {
                    foe.dotSize = Integer.parseInt(p[1]);
                    foe.dot = Integer.parseInt(p[2]);
                }
            }
            case "heal", "dayheal" -> {
                int by = Integer.parseInt(p[0].equals("heal") || Spawns.night(level) ? p[1] : p[2]);
                healed(f, by);
            }
            case "block" -> {
                f.block = true;
                say(f.name() + " is guarding", 700, null);
            }
            case "hidden" -> f.hidden = true;
            case "dodge" -> {
                f.dodge = true;
                say(f.name() + " is ready to dodge", 700, null);
            }
            case "decoy" -> {
                f.decoy = true;
                say(f.name() + " is hard to pick out", 700, null);
            }
            case "focus" -> {
                f.focus = true;
                say(f.name() + " is listening closely", 700, null);
            }
            case "spikes" -> f.spikes = Integer.parseInt(p[1]);
            case "clear" -> f.burn = f.poison = f.wither = f.dot = f.dizzy = 0;
            case "random" -> {
                int r = RNG.nextInt(3);
                if (r == 0) healed(f, Integer.parseInt(p[1]));
                else change(f, p[2].charAt(r - 1), Integer.parseInt(p[3]) / 100F, 3);
            }
            default -> {   // ownA+25*3, foeS-15*3
                if (!fx.startsWith("own") && !fx.startsWith("foe")) return;   // first, crit, sure...: looked at where they matter
                Fighter who = fx.startsWith("own") ? f : foe;
                int star = fx.indexOf('*');
                if (who.mon.hp > 0) change(who, fx.charAt(3), Integer.parseInt(fx.substring(4, star)) / 100F, Integer.parseInt(fx.substring(star + 1)));
            }
        }
    }

    private void healed(Fighter f, int percent) {
        boolean full = f.mon.hp >= f.mon.maxHp();
        f.mon.heal(Math.max(1, f.mon.maxHp() * percent / 100));
        say(f.name() + (full ? " is already full" : " healed"), 800, null);
    }

    private void afflict(Fighter foe, String what) {
        if (foe.mon.hp <= 0) return;
        switch (what) {
            case "burn" -> foe.burn = 3;
            case "poison" -> foe.poison = 4;
            case "wither" -> foe.wither = 3;
            case "dizzy" -> foe.dizzy = 2;
            case "freeze" -> foe.frozen = true;
            default -> foe.stunned = true;
        }
        String s = switch (what) {
            case "burn" -> " was burnt!";
            case "poison" -> " was poisoned!";
            case "wither" -> " is withering!";
            case "dizzy" -> " got dizzy!";
            case "freeze" -> " froze!";
            default -> " was knocked off balance!";
        };
        say(foe.name() + s, 850, null);
    }

    private void change(Fighter f, char stat, float by, int turns) {
        f.mods.add(new Mod(stat, by, new int[]{turns + 1}));   // counts down at the end of this turn too
        String name = switch (stat) {
            case 'A' -> "Attack";
            case 'D' -> "Defense";
            case 'S' -> "Speed";
            default -> "accuracy";
        };
        say(f.name() + "'s " + name + (by > 0 ? " rose!" : " fell!"), 800, null);
    }

    /** The end of a turn: burns and poisons bite, raised and lowered stats wear off. */
    private void lingers(Fighter f) {
        if (f.burn > 0) bite(f, f.burn--, 5, " is hurt by its burn");
        if (f.poison > 0) bite(f, f.poison--, 5, " is hurt by poison");
        if (f.wither > 0) bite(f, f.wither--, 8, " is withering away");
        if (f.dot > 0) bite(f, f.dot--, f.dotSize, " is still in the mist");
        if (f.spikes > 0) f.spikes--;
        for (Mod m : f.mods) m.turns[0]--;
        f.mods.removeIf(m -> m.turns[0] <= 0);
    }

    private void bite(Fighter f, int left, int percent, String how) {
        if (f.mon.hp <= 0) return;
        f.mon.hp = Math.max(0, f.mon.hp - Math.max(1, f.mon.maxHp() * percent / 100));
        say(f.name() + how, 800, () -> f.hit = Util.getMillis());
    }

    /** Anyone out of HP? */
    private void settle() {
        if (end != null) return;
        if (you.mon.hp <= 0) {
            Fighter f = you;
            say(f.mon.name() + " fainted!", 1500, () -> f.faint = Util.getMillis());
        }
        if (wild.mon.hp <= 0) {
            say("The wild " + wild.mon.name() + " fainted!", 1500, () -> wild.faint = Util.getMillis());
            end = End.WON;
            boolean first = finish();
            long xp = first ? Math.round((30 + 5L * wild.mon.level) * wild.dex().rarity.winXp) : 0;
            say(first ? "You won! +" + xp + " XP, +1 " + wild.dex().family + " Essence" : "You won!", 1300, null);
            if (first) {
                won = "+" + xp + " XP";
                Player.essence(wild.dex(), 1);
                gain(xp);
            }
            return;
        }
        if (you.mon.hp > 0) return;
        if (auto) {   // on its own: nobody takes over
            end = End.LOST;
            return;
        }
        if (Player.party().stream().noneMatch(m -> m.hp > 0)) {
            end = End.LOST;
            hurt.remove(spawn.key);   // the wild mob is fully healed
            say("All your mobs have fainted", 1400, null);
        } else mustSwap = true;
    }

    private void gain(long xp) {
        if (!Player.xp(xp)) return;
        won += ", you're level " + Save.get().level + " now";
        say("You reached level " + Save.get().level + "!", 1300, null);
    }

    private void caught() {
        end = End.CAUGHT;
        Mon m = Mon.make(spawn.species, spawn.level);   // its own bonuses, rolled now
        m.hp = Math.max(1, Math.min(m.maxHp(), Math.round(m.maxHp() * wild.mon.hp / (float) wild.mon.maxHp())));
        m.moves = new ArrayList<>(wild.mon.moves);   // it knows what it fought with
        m.shiny = spawn.shiny;
        m.local = Earth.local();
        Player.add(m);
        boolean first = finish();
        int xp = first ? spawn.species.rarity.catchXp : 0, essence = first ? new int[]{3, 5, 10}[Math.min(3, spawn.species.stage) - 1] : 0;
        say("Gotcha! You caught " + (m.shiny ? "a shiny " : "") + m.species + (m.local ? " (Local)" : "") + "!", 1500, null);
        if (first) {
            say("+" + xp + " XP, +" + essence + " " + spawn.species.family + " Essence", 1400, null);
            Player.essence(spawn.species, essence);
            gain(xp);
        }
    }

    /**
     * This spawn is done with: gone for you, unless it was with cheats on (Local), when it stays. Either way it only
     * gives XP and essence once. True the first time.
     */
    private boolean finish() {
        Save.Data d = Save.get();
        hurt.remove(spawn.key);
        if (!Earth.local()) d.used.put(spawn.key, spawn.until);
        return d.rewarded.put(spawn.key, spawn.until) == null;
    }
}
