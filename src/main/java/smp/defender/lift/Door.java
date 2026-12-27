package smp.defender.lift;

import java.util.*;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.joml.Vector3f;

/**
 * The door of one floor: 3 blocks wide and 3 high, in the wall of the shaft. What one can't walk through are 9 barrier blocks, what one sees are displays.
 * Only the two blocks in the middle ever open. They are barriers all the rest of the time, also when the plugin is off, so nobody falls in.
 */
final class Door {
    static final int SLIDE = 8;
    final Lift lift;
    /** The block that one stands in. */
    final int y, side;
    /** Null: it has no name yet. */
    String name;
    private final List<Entity> parts = new ArrayList<>();
    private ItemDisplay frame;
    private final ItemDisplay[] leaves = new ItemDisplay[2];
    private TextDisplay screen;
    /** What the screen and the button show. */
    private String shown = "", state = "";

    Door(Lift lift, int y, int side, String name) { this.lift = lift; this.y = y; this.side = side; this.name = name; }

    /** along: -1 to 1 beside each other. */
    private Block block(int along, int up) { return lift.world.getBlockAt(lift.x + 2 * nx() - along * nz(), y + up, lift.z + 2 * nz() + along * nx()); }
    private int nx() { return Cabin.SIDES[side][0]; }
    private int nz() { return Cabin.SIDES[side][1]; }

    List<Block> blocks() {
        List<Block> all = new ArrayList<>();
        for (int a = -1; a <= 1; a++) for (int up = 0; up < 3; up++) all.add(block(a, up));
        return all;
    }
    boolean isWay(Block b) { return b.getY() >= y && b.getY() < y + 2 && b.getX() == lift.x + 2 * nx() && b.getZ() == lift.z + 2 * nz(); }
    boolean holds(Block b) {
        int dx = b.getX() - lift.x, dz = b.getZ() - lift.z;
        return b.getY() >= y && b.getY() < y + 3 && dx * nx() + dz * nz() == 2 && Math.abs(dx * nz() + dz * nx()) <= 1;
    }

    /** Puts barriers where there is nothing. Never touches a block that is there. */
    void close() { for (Block b : blocks()) if (b.isEmpty()) b.setType(Material.BARRIER, false); }
    void open() { for (int up = 0; up < 2; up++) { Block b = block(0, up); if (b.getType() == Material.BARRIER) b.setType(Material.AIR, false); } }
    /** Takes only its own barriers away. */
    void remove() { hide(); for (Block b : blocks()) if (b.getType() == Material.BARRIER) b.setType(Material.AIR, false); }

    /** Is somebody in the way of the door? */
    boolean stands(Location l) { return stands(l, 0.81, 2); }
    /** Or in the hole where it will be? */
    boolean fills(Location l) { return stands(l, 1.81, 3); }
    private boolean stands(Location l, double wide, double high) {
        if (l.getWorld() != lift.world) return false;
        double dx = l.getX() - lift.x - 0.5, dz = l.getZ() - lift.z - 0.5, out = dx * nx() + dz * nz(), along = dx * nz() + dz * nx();
        return out > 1.19 && out < 2.81 && Math.abs(along) < wide && l.getY() > y - 1.9 && l.getY() < y + high;
    }

    /** Where one stands well in front of the door, or null. Never loads land. */
    Location outside() {
        for (int far = 3; far <= 4; far++) {
            int bx = lift.x + far * nx(), bz = lift.z + far * nz();
            if (!lift.world.isChunkLoaded(bx >> 4, bz >> 4)) continue;
            Block feet = lift.world.getBlockAt(bx, y, bz);
            if (feet.isPassable() && !feet.isLiquid() && lift.world.getBlockAt(bx, y + 1, bz).isPassable() && !lift.world.getBlockAt(bx, y - 1, bz).isPassable()) return new Location(lift.world, bx + 0.5, y, bz + 0.5);
        }
        return null;
    }

    // ---- what one sees

    boolean there() { return frame != null && parts.stream().allMatch(Entity::isValid); }
    void show(boolean open) {
        if (there()) { slide(open); return; }
        hide();
        Location at = lift.at(2 * nx(), y, 2 * nz());
        // No light of its own: it looks like the wall around it.
        parts.add(frame = Looks.show(at, lift.style() + "_door_" + (state = "dark"), side, new Vector3f(), 3.2f, 3.1f, 0.75f));
        for (int k = 0; k < 2; k++) parts.add(leaves[k] = Looks.show(at, lift.style() + "_leaf", side, place(k, open), 3.2f, 3.1f, 0.75f));
        parts.add(screen = Parts.words(at, side, new Vector3f(0.55f * nx(), 2.51f, 0.55f * nz()), 1.1f));
        shown = "";
    }
    void hide() { for (Entity e : parts) e.remove(); parts.clear(); frame = null; screen = null; Arrays.fill(leaves, null); }
    /** They hang 2.2 blocks from the middle of the shaft. */
    private Vector3f place(int k, boolean open) { return Looks.leaf(side, 0.2, 2 * k - 1, open); }
    /** Only how it looks. The players' own games do the movement. */
    void slide(boolean open) { for (int k = 0; k < 2; k++) if (leaves[k] != null && leaves[k].isValid()) Looks.slide(leaves[k], place(k, open)); }
    /** @param on on, call (somebody pressed it) or dark */
    void text(String s, String on) {
        if (frame == null) return;
        if (!on.equals(state)) frame.setItemStack(Looks.item(lift.style() + "_door_" + (state = on)));
        if (s.equals(shown)) return;
        shown = s;
        screen.text(Component.text(s, Lift.AMBER));
    }
    Location middle() { return lift.at(2 * nx(), y + 1.3, 2 * nz()); }
    boolean owns(Entity e) { return parts.contains(e); }
}
