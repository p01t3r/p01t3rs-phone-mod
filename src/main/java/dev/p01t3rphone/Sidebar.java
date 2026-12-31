package dev.p01t3rphone;

import net.minecraft.client.Minecraft;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/** The scoreboard at the side of the screen: reading it for the phone, and hiding it from everything else. */
public final class Sidebar {
    /** Above 0: the real answer, even while it's hidden (the phone reading it, the game tidying up). Game thread only. */
    public static int truth;

    private Sidebar() {
    }

    /** Whether to say there's nothing in this slot: hidden, a sidebar slot (yours or a team's), on your own game's board. */
    public static boolean hides(Scoreboard board, DisplaySlot slot) {
        if (PhoneConfig.sidebar || slot == DisplaySlot.LIST || slot == DisplaySlot.BELOW_NAME) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.level.getScoreboard() != board) return false;   // a world you host has one of its own
        return !mc.isSameThread() || truth <= 0;
    }

    /** Back on: the game is told again what's at the side, for clients that only look when the server changes it. */
    static void announce(Minecraft mc) {
        if (mc.level == null || mc.getConnection() == null) return;
        Scoreboard sb = mc.level.getScoreboard();
        for (DisplaySlot slot : DisplaySlot.values()) {
            if (slot == DisplaySlot.LIST || slot == DisplaySlot.BELOW_NAME) continue;
            Objective o = sb.getDisplayObjective(slot);
            if (o != null) mc.getConnection().handleSetDisplayObjective(new net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket(slot, o));
        }
    }

    /** What the game shows at the side: your team's board if there is one, else everyone's. */
    static Objective shown(Minecraft mc) {
        truth++;
        try {
            Scoreboard sb = mc.level.getScoreboard();
            PlayerTeam team = sb.getPlayersTeam(mc.player.getScoreboardName());
            Objective o = team == null ? null : team.getColor().map(col -> sb.getDisplayObjective(col.displaySlot())).orElse(null);
            return o != null ? o : sb.getDisplayObjective(DisplaySlot.SIDEBAR);
        } finally {
            truth--;
        }
    }
}
