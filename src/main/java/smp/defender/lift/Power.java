package smp.defender.lift;

import java.util.UUID;
import org.bukkit.*;
import smp.defender.power.api.*;

/** One lift on the power of a house box, like a lamp. The only class that uses the code of DefenderPower, so it is never loaded without that plugin. */
final class Power implements PowerPlace, Current {
    private final PowerGrid grid;
    private final Lift lift;
    private Power(PowerGrid grid, Lift lift) { this.grid = grid; this.lift = lift; }

    private static PowerGrid grid() { return Bukkit.getServicesManager().load(PowerGrid.class); }
    static boolean there() { return grid() != null; }
    /** The lift hears at once whether there is power. */
    static Current join(Lift lift) { Power p = new Power(grid(), lift); p.grid.join(p); return p; }
    /** The same friends as for power stations and tracks. */
    static boolean friend(UUID owner, UUID who) { PowerGrid g = grid(); return g != null && g.friend(owner, who); }

    @Override public String name() { return "The lift of " + Menus.name(lift.owner); }
    @Override public Location at() { return new Location(lift.world, lift.x, lift.motorY, lift.z); }
    @Override public UUID owner() { return lift.owner; }
    @Override public void power(boolean on, String why) { lift.power(on, why); }
    @Override public boolean take(double much) { return grid.take(this, much) > much * 0.99; }
    @Override public void leave() { grid.leave(this); }
}
