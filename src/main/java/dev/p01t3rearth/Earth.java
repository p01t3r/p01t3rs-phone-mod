package dev.p01t3rearth;

import dev.p01t3rphone.EarthApp;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.BeaconBlock;
import net.minecraft.world.level.block.BellBlock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Minecraft Earth: a game on the phone. Everything in it is off unless the app is on the phone (see DevLock). */
public final class Earth implements ClientModInitializer {
    public static final String ID = "p01t3rearth";
    public static final Logger LOG = LoggerFactory.getLogger(ID);
    private static boolean inWorld;
    private static Object level;

    @Override
    public void onInitializeClient() {
        EarthApp.register();
        Pc.register();
        ClientTickEvents.END_CLIENT_TICK.register(Earth::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
            drop();
            Save.flush();
        });
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {   // bells and beacons: what they really do still happens
            if (world.isClientSide() && hand == InteractionHand.MAIN_HAND && on() && !player.isSpectator()
                    && world.getBlockState(hit.getBlockPos()).getBlock() instanceof BellBlock) Items.ring();
            if (world.isClientSide() && hand == InteractionHand.MAIN_HAND && on() && !player.isSpectator() && Battle.manual() == null
                    && world.getBlockState(hit.getBlockPos()).getBlock() instanceof BeaconBlock) {
                Battle.pause();
                Player.healAll();
            }
            return InteractionResult.PASS;
        });
    }

    /** The app is on the phone (removing it in the App Store turns all of this off). */
    public static boolean on() {
        return EarthApp.installed();
    }

    static void tell(String text) {
        EarthApp.tell(text);
    }

    private static void tick(Minecraft mc) {
        Pc.tick(mc);
        if (mc.player == null || mc.level == null || !on()) {
            if (inWorld) {
                drop();
                Spawns.clear();
                World.clear();
                Player.stopped();
                Save.flush();
            }
            inWorld = false;
            return;
        }
        inWorld = true;
        if (level != mc.level) {   // another dimension or world
            level = mc.level;
            Spawns.clear();
            World.clear();
            Player.stopped();
        }
        dragon(mc);
        Battle.tick(mc);
        Spawns.tick(mc);
        World.tick(mc);
        Player.walk(mc);
        Player.afk(mc);
        EarthApp.tick(mc);
        Save.tick();
    }

    private static final java.util.Set<java.util.UUID> slain = new java.util.HashSet<>();

    /** The real Ender Dragon dying while you're in the End with it, alive. Each one counts once. */
    private static void dragon(Minecraft mc) {
        if (mc.level.dimension() != net.minecraft.world.level.Level.END || !mc.player.isAlive() || mc.player.isSpectator()) return;
        for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering())
            if (e instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon d && d.isDeadOrDying() && slain.add(d.getUUID())) Player.slayed();
    }

    /** A battle cut short (left the world, app removed): the phone is held as before again. */
    private static void drop() {
        if (Battle.now == null) return;
        if (Battle.now.auto) {
            Battle.pause();
            return;
        }
        Battle.drop();
        EarthApp.dropped();
    }

    /** Catches here are marked Local: cheats are on in this world, or you're in creative. */
    static boolean local() {
        Minecraft mc = Minecraft.getInstance();
        return mc.getSingleplayerServer() != null && mc.getSingleplayerServer().getWorldData().isAllowCommands() || mc.player != null && mc.player.hasInfiniteMaterials();
    }

    static void battleOver(Battle b) {
        EarthApp.battleOver(b);
        Save.changed();
    }

    /** Right click in the world: on a wild mob it starts a battle (and does nothing else). Sneaking with an empty hand: tells your buddy where to sit. */
    public static boolean rightClick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !on() || Battle.manual() != null || mc.player.isSpectator()) return false;
        Spawns.Wild w = World.target(mc);
        if (w == null) return mc.player.isShiftKeyDown() && mc.player.getMainHandItem().isEmpty() && World.sendBuddy(mc);
        EarthApp.battle(w);
        return true;
    }
}
