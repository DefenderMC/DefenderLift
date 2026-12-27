package smp.defender.lift;

import java.util.Set;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;

/** The test cabin of /lift test: two floors, no doors and no walls. It is gone after a restart. */
final class TestLift extends Cabin {
    /** The block above the floor in the middle, at the lower stop. */
    final int y, height;
    /** Where it stands, or where it goes to. */
    private boolean up;

    TestLift(DefenderLift plugin, World world, int x, int y, int z, int height) { super(plugin, world, x, z, y); this.y = y; this.height = height; }

    boolean up() { return up; }
    @Override int low() { return y; }
    @Override int high() { return y + height; }
    @Override int speed() { return plugin.speed; }
    @Override boolean open(int side) { return side == 2; }
    @Override Set<Integer> sides() { return Set.of(2); }
    @Override Set<Integer> bare(double from, double to) { return Set.of(0, 1, 2, 3); }
    @Override boolean hold(Player p) { return plugin.hold || p.getPing() >= POOR || plugin.poor.contains(p.getUniqueId()); }
    @Override boolean logEmpty() { return true; }
    @Override void touch(Location at) {
        Interaction touch = Parts.spawn(at, Interaction.class, i -> { i.setInteractionWidth(3); i.setInteractionHeight(HIGH); i.setResponsive(true); });
        parts.add(touch);
        base.addPassenger(touch);
    }

    /** @return why it does not drive, or null */
    String go(boolean to) {
        if (state != State.REST) return "The lift is already driving";
        if (to == up) return "The cabin is already at the " + (up ? "top" : "bottom");
        Block b = blocked(low(), high());
        if (b != null) return "Something is in the shaft at " + place(b) + ". Take it away first";
        show();
        if (!there()) return "The lift is not there right now. Try again in a moment";
        up = to;
        start(up ? high() : low());
        return null;
    }
    @Override void arrived() { slide(2, true); plugin.rest(this); }
    @Override void failed() { up = false; level = to = y; plugin.rest(this); show(); }
    /** To the lower floor, where the admin stood who made the lift. */
    @Override void down(Player p) { bring(p, at(0, y, 0)); }
}
