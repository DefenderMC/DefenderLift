package smp.defender.lift;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

/**
 * A cabin of 3 x 3 blocks that drives in a shaft. While it stands, nothing of it runs.
 * Under it is an invisible solid floor. While it drives, that floor stays a block lower, so it never touches the riders: see Servo for what carries them.
 * Sides of the shaft without a wall get an invisible solid one that drives along.
 */
abstract class Cabin {
    /** SETTLE: the riders already float, the solid floor is still there. ARRIVE: it is there, they still float. LAND: the solid floor comes up under them. */
    enum State { REST, SETTLE, DRIVE, ARRIVE, LAND }
    static final int HIGH = 3;
    /** How long new walls need to get their size in the players' games, how long the solid floor needs to come up, and when we stop waiting for somebody. */
    static final int GROW = 8, RAISE = 3, PATIENCE = 40;
    /** A ping from which on standing never works. */
    static final int POOR = 250;
    static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    static final String[] NAMES = {"east", "west", "south", "north"};

    final DefenderLift plugin;
    final World world;
    /** The middle of the shaft. */
    final int x, z;
    State state = State.REST;
    int tick, since;
    private int checked;
    /** Where it is, and from where to where it drives. */
    double level, from, to;
    Curve curve;
    /** The speed of this way. */
    double pace;
    private Shown shown;
    ItemDisplay base;
    final List<Entity> parts = new ArrayList<>();
    /** The sliding doors: two halves on each side that has a door on some floor. */
    private final ItemDisplay[][] leaves = new ItemDisplay[4][];
    private ItemDisplay cables;
    private boolean humming;
    private Parts.Box ground;
    private final Map<Integer, Parts.Box> walls = new TreeMap<>();
    final Map<UUID, Rider> riders = new LinkedHashMap<>();

    Cabin(DefenderLift plugin, World world, int x, int z, double level) { this.plugin = plugin; this.world = world; this.x = x; this.z = z; this.level = to = level; }

    /** The lowest and the highest floor. */
    abstract int low();
    abstract int high();
    abstract int speed();
    /** Is this side of the cabin open while it stands? */
    abstract boolean open(int side);
    /** The sides where the cabin has a door. */
    abstract Set<Integer> sides();
    /** How it looks. */
    String style() { return Looks.GLASS; }
    /** Does the light in the cabin burn? */
    boolean lit() { return true; }
    /** How high the cables end, or NaN when it has none. */
    double wheels() { return Double.NaN; }
    /** How fast it drives right now, in blocks a second. */
    double pace(double way) { return speed(); }
    /** Should it stay where it is, although it was about to go? Only asked before it moves. */
    boolean cancelled() { return false; }
    /** Sides that need an invisible wall on this way. */
    abstract Set<Integer> bare(double from, double to);
    /** What one can click. */
    abstract void touch(Location at);
    abstract boolean hold(Player p);
    /** It is there and everybody stands. */
    abstract void arrived();
    /** Something went wrong. All riders are down already, and the cabin is gone. */
    abstract void failed();
    /** Brings somebody out of the shaft. */
    abstract void down(Player p);
    /** It has just stopped, the riders still float. */
    void coming() {}
    /** Every tick on the way. */
    void look() {}
    /** Turned round in the middle: where to now? NaN: it is there. */
    double onward() { return Double.NaN; }

    State state() { return state; }
    boolean stands() { return state == State.REST; }
    /** Does the clock have to run for it? */
    boolean busy() { return state != State.REST; }
    Location at(double dx, double h, double dz) { return new Location(world, x + 0.5 + dx, h, z + 0.5 + dz); }

    // ---- where

    /** In the 3 x 3 blocks of the shaft, from the lower floor to the roof of the upper stop. */
    boolean shaft(Block b) { return b.getWorld() == world && Math.abs(b.getX() - x) <= 1 && Math.abs(b.getZ() - z) <= 1 && b.getY() >= low() && b.getY() < high() + HIGH; }
    /** In the shaft or right beside it. */
    boolean near(Location l) { return near(l, 4.5); }
    boolean near(Location l, double wide) { return l.getWorld() == world && Math.abs(l.getX() - x - 0.5) <= wide && Math.abs(l.getZ() - z - 0.5) <= wide && l.getY() > low() - 4 && l.getY() < high() + HIGH + 1; }
    boolean inCabin(Location l) { return near(l, 1.5) && l.getY() > level - 0.6 && l.getY() < level + HIGH; }
    /** So high in the shaft that they would fall without the lift. */
    boolean hangs(Location l) {
        if (!near(l, 1.8) || l.getY() <= low() + 0.6) return false;
        // Who stands on a block beside the shaft stays there.
        for (int d = 0; d <= 3; d++) if (!l.clone().subtract(0, d, 0).getBlock().isPassable()) return false;
        return true;
    }
    /** The first block from this height up to the roof of the cabin at that height that is not air, or null. */
    Block blocked(int from, int to) {
        for (int h = from; h < to + HIGH; h++) { Block b = blocked(h); if (b != null) return b; }
        return null;
    }
    Block blocked(int h) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) { Block b = world.getBlockAt(x + dx, h, z + dz); if (!b.isEmpty()) return b; }
        return null;
    }
    static String place(Block b) { return b.getX() + " " + b.getY() + " " + b.getZ(); }

    // ---- what one sees

    /** Never loads land. The shaft and its doors can be in up to four chunks. */
    boolean landThere() {
        for (int cx = x - 3 >> 4; cx <= x + 3 >> 4; cx++) for (int cz = z - 3 >> 4; cz <= z + 3 >> 4; cz++) if (!world.isChunkLoaded(cx, cz) || !world.getChunkAt(cx, cz).isEntitiesLoaded()) return false;
        return true;
    }
    boolean there() { return base != null && base.isValid() && ground != null && ground.there() && parts.stream().allMatch(Entity::isValid); }
    /** Puts the standing cabin there, or again when its land was away for a while. */
    void show() {
        if (state != State.REST || !landThere()) return;
        if (there()) { dress(); return; }
        clear();
        Location at = at(0, level, 0);
        Looks.Body b = Looks.body(sides());
        base = Looks.show(at, body(b), b.front(), new Vector3f(), 3.2f, 3.2f, 1.5f);
        Looks.light(base, lit());
        if (!Double.isNaN(wheels())) {
            cables = Looks.show(at, "cable", 2, new Vector3f(0, (float) Looks.ROOF, 0), 0, 0, 1.5f);
            hang(0);
            carry(cables);
        }
        dress();
        touch(at);
        ground = new Parts.Box(at(0, level - 3, 0));
    }
    private String body(Looks.Body b) { return style() + "_cabin_" + b.kind() + (lit() ? "" : "_dark"); }
    /** Something that rides on the cabin and has its light. */
    void carry(Display d) { parts.add(d); base.addPassenger(d); if (d instanceof ItemDisplay) Looks.light(d, lit()); }
    /** Doors on the right sides, and the light on or off. Nobody in the cabin feels anything of it. */
    void dress() {
        if (base == null) return;
        Set<Integer> doors = sides();
        Looks.Body b = Looks.body(doors);
        base.setItemStack(Looks.item(body(b)));
        Looks.turned(base, b.front());
        Looks.light(base, lit());
        for (int i = 0; i < 4; i++) {
            if (!doors.contains(i)) { if (leaves[i] != null) for (ItemDisplay d : leaves[i]) { parts.remove(d); d.remove(); } leaves[i] = null; continue; }
            if (leaves[i] == null) {
                leaves[i] = new ItemDisplay[2];
                for (int k = 0; k < 2; k++) carry(leaves[i][k] = Looks.show(at(0, level, 0), style() + "_leaf", i, Looks.leaf(i, OUT, 2 * k - 1, open(i)), 3.2f, 3.2f, 1));
            }
        }
        for (Entity e : parts) if (e instanceof ItemDisplay d) Looks.light(d, lit());
    }
    /** So far from the middle its doors are. */
    private static final double OUT = 1.37;
    /** Only how it looks. */
    void slide(int side, boolean open) { if (leaves[side] != null) for (int k = 0; k < 2; k++) if (leaves[side][k].isValid()) Looks.slide(leaves[side][k], Looks.leaf(side, OUT, 2 * k - 1, open)); }
    /** The cables reach up to the motor. They stand on the roof and are only made longer and shorter. */
    private void hang(int ticks) { if (cables != null && cables.isValid()) Looks.glide(cables, new Vector3f(0, (float) Looks.ROOF, 0), new Vector3f(1, (float) Math.max(0.1, wheels() - level - Looks.ROOF), 1), ticks); }
    private void quiet() { if (humming) Noise.quiet(this); humming = false; }
    private void noWalls() { walls.values().forEach(Parts.Box::remove); walls.clear(); }
    void clear() {
        noWalls();
        if (ground != null) ground.remove();
        ground = null;
        quiet();
        Arrays.fill(leaves, null);
        cables = null;
        for (Entity e : parts) e.remove();
        parts.clear();
        if (base != null) base.remove();
        base = null;
    }
    /** Other things of the cabin that have to move with it. */
    void follow() {}
    /** The invisible floor and walls: what somebody could hit. */
    boolean isPart(Entity e) { return parts.contains(e) || ground != null && ground.box().equals(e) || walls.values().stream().anyMatch(b -> b.box().equals(e)); }
    /** Everything of this lift, also what nobody can click. */
    boolean owns(Entity e) { return isPart(e) || e.equals(base) || ground != null && ground.owns(e) || walls.values().stream().anyMatch(b -> b.owns(e)) || riders.values().stream().anyMatch(r -> e.equals(r.seat)); }

    // ---- driving

    /** Everybody in the cabin rides. All that could be wrong was checked before. */
    void start(double target) {
        for (Player p : world.getPlayers()) {
            if (!inCabin(p.getLocation()) || p.isDead() || p.isInsideVehicle() || p.getGameMode() == GameMode.SPECTATOR) continue;
            Rider r = new Rider(p);
            riders.put(p.getUniqueId(), r);
            if (p.isFlying()) p.setFlying(false);
            if (!hold(p) || !sit(r)) {
                r.servo = new Servo(p.getPing());
                Location l = p.getLocation();
                // Who jumps right now or stands on the edge.
                if (l.getY() > level + 0.01 || l.getY() < level - 0.01 || Math.abs(l.getX() - x - 0.5) > 1.15 || Math.abs(l.getZ() - z - 0.5) > 1.15) put(r, level, 0);
                r.gravity(0);
            }
        }
        from = level;
        to = target;
        shown = new Shown(level);
        curve = new Curve(to - from, pace = pace(to - from));
        for (int i = 0; i < 4; i++) slide(i, false);
        // Who is held can't walk away.
        if (riders.values().stream().anyMatch(r -> r.seat == null)) for (int i : bare(Math.min(from, to), Math.max(from, to))) walls.put(i, new Parts.Box(at(3 * SIDES[i][0], level, 3 * SIDES[i][1])));
        tick = 0;
        checked = Integer.MIN_VALUE;
        next(State.SETTLE);
        plugin.run(this);
    }
    void next(State s) { state = s; since = tick; }

    /** Sits them on an own display that moves like the cabin. The feet are 0.6 under it. */
    private boolean sit(Rider r) {
        Player p = r.player;
        Location l = p.getLocation(), to = at(Math.clamp(l.getX() - x - 0.5, -1.1, 1.1), level + 0.6, Math.clamp(l.getZ() - z - 0.5, -1.1, 1.1));
        ItemDisplay seat = Parts.spawn(to, ItemDisplay.class, d -> {});
        plugin.moving(p, () -> { if (!seat.addPassenger(p)) seat.remove(); else r.seat = seat; });
        if (r.seat == null) return false;
        r.servo = null;
        r.free();
        return true;
    }

    /** Puts them on the floor. Only when it went wrong, because this is what one feels. */
    private void put(Rider r, double floor, double speed) {
        Player p = r.player;
        Location l = p.getLocation(), to = at(Math.clamp(l.getX() - x - 0.5, -1.1, 1.1), floor + Servo.HOVER, Math.clamp(l.getZ() - z - 0.5, -1.1, 1.1));
        to.setYaw(l.getYaw());
        to.setPitch(l.getPitch());
        plugin.moving(p, () -> p.teleport(to));
        p.setVelocity(new Vector(0, speed, 0));
        r.servo.reset(speed);
        r.far = 0;
    }

    /** One tick of the way. */
    void tick() {
        if (state == State.REST) return;
        tick++;
        if (base == null || !base.isValid()) { stop("The lift is gone, its land is not loaded"); return; }
        for (Rider r : List.copyOf(riders.values())) check(r);
        int t = tick - since;
        List<Rider> standing = riders.values().stream().filter(r -> r.servo != null).toList();
        int lag = (int) Math.ceil(standing.stream().mapToDouble(r -> r.servo.lag).max().orElse(0));
        if ((state == State.SETTLE || state == State.DRIVE) && level == from && cancelled()) { to = from; next(State.ARRIVE); quiet(); coming(); }
        switch (state) {
            case SETTLE -> {
                boolean ready = t >= (walls.isEmpty() ? 0 : GROW) && standing.stream().allMatch(r -> r.servo.ready());
                if (ready || t > PATIENCE) { next(State.DRIVE); t = 0; }
            }
            case DRIVE -> {
                if (t >= curve.ticks + 2) {
                    double more = onward();
                    if (Double.isNaN(more)) { next(State.ARRIVE); quiet(); coming(); }
                    else { from = to; to = more; curve = new Curve(to - from, pace = pace(to - from)); checked = Integer.MIN_VALUE; next(State.DRIVE); }
                } else { if (inTheWay()) return; look(); }
            }
            case ARRIVE -> {
                if (riders.isEmpty()) { next(State.LAND); }
                else if (standing.stream().allMatch(r -> r.servo.calm())) next(State.LAND);
                else if (t > PATIENCE && t % 20 == 1) for (Rider r : standing) if (!r.servo.calm()) { put(r, to, 0); r.back++; }
            }
            case LAND -> {
                // The floor came too late for them, and they sank through it.
                for (Rider r : standing) if (r.player.getLocation().getY() < to - 0.01) { put(r, to, 0); r.back++; since = tick; }
                if (riders.isEmpty() || tick - since >= RAISE + lag) { finish(); return; }
            }
            default -> {}
        }
        t = tick - since;
        if (state == State.DRIVE && t % Noise.AGAIN == 0) { Noise.hum(base); humming = true; }
        double now = switch (state) { case SETTLE -> from; case DRIVE -> from + curve.at(t); default -> to; }, soon = state == State.DRIVE ? from + curve.at(t + 1) : now;
        double was = shown.at, seen = shown.step(now), after = shown.peek(soon);
        if (now != level) {
            level = now;
            Parts.move(base, at(0, level, 0));
            hang(Shown.SMOOTH);
            follow();
            for (Map.Entry<Integer, Parts.Box> w : walls.entrySet()) w.getValue().move(at(3 * SIDES[w.getKey()][0], level, 3 * SIDES[w.getKey()][1]));
            for (Rider r : riders.values()) if (r.seat != null) { Location l = r.seat.getLocation(); l.setY(level + 0.6); Parts.move(r.seat, l); }
        }
        // A block lower on the way, so nobody touches it. Then it only has to come up, and it is there already.
        ground.top(state == State.DRIVE || state == State.ARRIVE ? level - 1 : level);
        for (Rider r : riders.values()) {
            r.player.setFallDistance(0);
            if (r.servo == null) continue;
            Location l = r.player.getLocation();
            boolean out = Math.abs(l.getX() - x - 0.5) > 1.6 || Math.abs(l.getZ() - z - 0.5) > 1.6;
            r.far = out || r.servo.lost() ? r.far + 1 : 0;
            if (r.far >= 6) {
                // Three times is no accident: this player's line is too bad for it.
                if (++r.back >= 3 && sit(r)) { plugin.poor.add(r.player.getUniqueId()); continue; }
                put(r, was, seen - was);
                l = r.player.getLocation();
            }
            r.gravity(r.servo.tick(seen, after, l.getY()));
        }
    }

    /** Somebody who is no rider any more. */
    private void check(Rider r) {
        Player p = r.player;
        boolean gone = !p.isOnline() || p.isDead() || p.getWorld() != world || p.getGameMode() == GameMode.SPECTATOR || (r.seat != null ? !r.seat.isValid() || !r.seat.equals(p.getVehicle()) : p.isInsideVehicle());
        if (gone) release(r);
        else if (p.isFlying()) p.setFlying(false);
    }

    /** A block that came into the shaft. Looks only when the cabin gets to a new block, and only at the 9 blocks in front of it. */
    private boolean inTheWay() {
        boolean up = to > from;
        int h = up ? (int) Math.floor(level + HIGH) + 1 : (int) Math.floor(level) - 1;
        if (h == checked || (up ? h >= to + HIGH : h < to)) return false;
        checked = h;
        Block b = blocked(h);
        if (b == null) return false;
        stop("Something is in the shaft at " + place(b));
        return true;
    }

    /** It is there. Everybody stands on the solid floor. */
    private void finish() {
        StringBuilder who = new StringBuilder();
        for (Rider r : List.copyOf(riders.values())) {
            who.append(String.format(Locale.ROOT, ", %s: ping %d ms, %s", r.player.getName(), r.player.getPing(), r.servo == null ? "held" : String.format(Locale.ROOT, "standing, answers after %.1f ticks, at most %.2f blocks off", r.servo.lag, r.servo.worst))).append(", put back ").append(r.back).append(" times");
            boolean sat = r.seat != null;
            Location l = r.player.getLocation();
            release(r);
            if (sat) { Location to = at(l.getX() - x - 0.5, this.to + 0.02, l.getZ() - z - 0.5); to.setYaw(l.getYaw()); to.setPitch(l.getPitch()); plugin.moving(r.player, () -> r.player.teleport(to)); }
        }
        if (!who.isEmpty() || logEmpty()) plugin.getLogger().info(String.format(Locale.ROOT, "Ride of %d blocks %s in %.1f s%s", Math.round(Math.abs(to - from)), to > from ? "up" : "down", tick / 20.0, who));
        noWalls();
        state = State.REST;
        arrived();
    }
    boolean logEmpty() { return false; }

    /** It can't go on. Everybody goes to a floor, and so does the cabin. */
    void stop(String why) {
        for (Player p : empty()) p.sendMessage(Component.text(why + ". You are at a floor now", NamedTextColor.RED));
        clear();
        state = State.REST;
        failed();
    }

    /** Would this player be in trouble without the cabin? */
    boolean inTrouble(Player p) { return hangs(p.getLocation()); }
    /** Brings everybody who would fall without the lift out of the shaft. */
    List<Player> empty() {
        List<Player> all = new ArrayList<>();
        for (Rider r : List.copyOf(riders.values())) { release(r); all.add(r.player); }
        for (Player p : world.getPlayers()) if (!all.contains(p) && p.getGameMode() != GameMode.SPECTATOR && !p.isInsideVehicle() && inTrouble(p)) all.add(p);
        all.removeIf(p -> !p.isOnline() || p.isDead() || p.getWorld() != world);
        all.forEach(this::down);
        return all;
    }
    void bring(Player p, Location to) {
        Location l = p.getLocation();
        to.setYaw(l.getYaw());
        to.setPitch(l.getPitch());
        p.setFallDistance(0);
        plugin.soft(p);
        plugin.moving(p, () -> p.teleport(to));
    }

    /** Not a rider any more: gravity, jumping and everything else as always. */
    void release(Rider r) {
        riders.remove(r.player.getUniqueId());
        r.free();
        plugin.soft(r.player);
        r.player.setFallDistance(0);
        if (r.seat != null) { ItemDisplay s = r.seat; r.seat = null; plugin.moving(r.player, () -> { if (s.equals(r.player.getVehicle())) r.player.leaveVehicle(); s.remove(); }); }
    }

    /** Somebody leaves the game. Now, before the game saves where they are. */
    void quit(Player p) {
        Rider r = riders.get(p.getUniqueId());
        if (r != null) release(r);
        if (r != null || p.getGameMode() != GameMode.SPECTATOR && !p.isInsideVehicle() && inTrouble(p)) down(p);
    }

    /** Takes everything away. */
    void remove() {
        empty();
        clear();
        state = State.REST;
        plugin.rest(this);
    }
}
