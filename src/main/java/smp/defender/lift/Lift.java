package smp.defender.lift;

import java.util.*;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.*;
import net.kyori.adventure.text.format.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.joml.Vector3f;

/** A lift that somebody built: a motor on top of the shaft, a door on every floor and a cabin. */
final class Lift extends Cabin {
    static final int LEAST = 4, MOST = 100, FLOORS = 10, FASTEST = 5, SLOWEST = 2, NAME = 20;
    /** How long the door stays open at most and at least, in ticks, and how long somebody may stand in it before the others stop waiting. */
    private static final int OPEN = 120, SHORT = 30, STUCK = 200;
    /** So far from the shaft somebody has to be, or it does not drive on. */
    private static final int NEAR = 48;

    final String id;
    final UUID owner;
    final int motorY;
    final TreeMap<Integer, Door> doors = new TreeMap<>();
    final Stops stops = new Stops();
    private int speed = 4;
    /** The floor where it stands, or stood before this ride. */
    int here;
    /** Was it ever complete? Only then there is a cabin. */
    boolean ready;
    private boolean open, turned;
    private int clock, until, again, far;
    private final List<Player> last = new ArrayList<>();
    private final List<Entity> look = new ArrayList<>();
    private ItemDisplay panel, motor;
    private TextDisplay screen, list;
    private Interaction touch;
    static final TextColor AMBER = TextColor.color(255, 170, 60);
    private static final Key BUTTONS = Key.key("stalin", "lift");
    /** What it uses while it drives: 2 in a second, taken twice a second. */
    static final double USES = 1;
    static final int EVERY = 10;
    /** How it looks, as it is in the file. */
    String style = Looks.GLASS;
    private Current current;
    private boolean powered;
    /** Why there is no power, for people. */
    private String why = "DefenderPower is missing or too old";
    /** The power went away on this ride. It goes slowly to the nearest floor. */
    private boolean out;
    /** The way on which something was in the way: up or down. */
    private boolean upward;

    Lift(DefenderLift plugin, String id, World world, int x, int motorY, int z, UUID owner) { super(plugin, world, x, z, motorY - HIGH - 1); this.id = id; this.motorY = motorY; this.owner = owner; here = motorY - HIGH - 1; }

    @Override int low() { return doors.isEmpty() ? motorY : doors.firstKey(); }
    @Override int high() { return doors.isEmpty() ? motorY - HIGH : doors.lastKey(); }
    @Override int speed() { return speed; }
    void speed(int s) { speed = Math.clamp(s, SLOWEST, FASTEST); }
    @Override boolean hold(Player p) { return p.getPing() >= POOR || plugin.poor.contains(p.getUniqueId()); }
    @Override boolean open(int side) { return open && doors.containsKey(here) && doors.get(here).side == side; }
    boolean isOpen() { return open; }
    @Override Set<Integer> sides() { Set<Integer> s = new TreeSet<>(); for (Door d : doors.values()) s.add(d.side); return s; }
    @Override String style() { return Looks.style(style); }
    @Override boolean lit() { return powered; }
    @Override double wheels() { return motorY + Looks.WHEELS; }

    // ---- electricity

    boolean powered() { return powered; }
    /** For people. Null: it has power. */
    String noPower() { return powered ? null : why; }
    void plug() { if (current == null && plugin.electric) current = Power.join(this); }
    void unplug() { if (current != null) current.leave(); current = null; }
    /** The power came or went, or something else is the reason now. It can come in the middle of everything, also of a ride. */
    void power(boolean on, String why) {
        this.why = on || why != null ? why : "The power is gone";
        if (on == powered) return;
        powered = on;
        if (!on) {
            stops.clear();
            if (state != State.REST) {
                out = true;
                for (Rider r : riders.values()) r.player.sendMessage(Component.text("The power is gone. The lift goes slowly to the nearest floor", NamedTextColor.RED));
                if (state == State.DRIVE && !turned && level != from) softly();
            }
        }
        dress();
        if (motor != null && motor.isValid()) motor.setItemStack(Looks.item(on ? "motor" : "motor_dark"));
        text();
    }
    /** Stops where it can without a jerk. On a short way, or when it stops already, it is nearly there anyway. */
    private boolean softly() {
        int t = tick - since;
        if (t + 3 > curve.ticks - curve.ramp) return false;
        double way = Math.copySign(curve.least(t), to - from);
        Curve c = curve.ending(way, pace, t);
        if (c == null) return false;
        curve = c;
        to = from + way;
        return true;
    }
    @Override double pace(double way) { return !out ? speed : Math.abs(way) > 12 ? 2 : 1; }
    @Override boolean cancelled() { return out && level == here; }

    // ---- where

    Block motorBlock() { return world.getBlockAt(x, motorY, z); }
    boolean isMotor(Block b) { return b.getX() == x && b.getY() == motorY && b.getZ() == z && b.getWorld() == world; }
    /** The door that this block belongs to, or null. */
    Door door(Block b) {
        if (b.getWorld() != world) return null;
        Map.Entry<Integer, Door> d = doors.floorEntry(b.getY());
        return d != null && d.getValue().holds(b) ? d.getValue() : null;
    }
    /** Its parts, the shaft and the open door. Nothing may come there. */
    boolean holds(Block b) { return isMotor(b) || !doors.isEmpty() && shaft(b) || door(b) != null; }
    boolean inShaft(Location l) { return !doors.isEmpty() && near(l, 1.5) && l.getY() > low() - 0.5 && l.getY() < high() + HIGH; }
    /** On the way, what the server knows of the players is always a little behind. */
    boolean inside(Player p) { return riders.containsKey(p.getUniqueId()) || inCabin(p.getLocation()); }
    @Override boolean inTrouble(Player p) { return ready && (inShaft(p.getLocation()) || doors.values().stream().anyMatch(d -> d.stands(p.getLocation()))); }

    /** To the nearest floor where one can stand in front of the door. */
    @Override void down(Player p) {
        double y = p.getLocation().getY();
        List<Door> near = new ArrayList<>(doors.values());
        near.sort(Comparator.comparingDouble(d -> Math.abs(d.y - y)));
        for (Door d : near) { Location to = d.outside(); if (to != null) { bring(p, to); return; } }
        // The land goes away right now, so nobody can look. In front of the nearest door it was fine when it was built.
        if (!landThere() && !near.isEmpty()) { Door d = near.getFirst(); bring(p, at(3 * SIDES[d.side][0], d.y, 3 * SIDES[d.side][1])); return; }
        // Nothing is free in front of any door. Under the lowest floor there may be ground.
        int low = low();
        for (int h = low - 1; h > low - 4 && h >= world.getMinHeight(); h--) if (!world.getBlockAt(x, h, z).isPassable()) { bring(p, at(0, h + 1, 0)); return; }
        bring(p, world.getSpawnLocation());
    }

    // ---- floors

    String name(int y) { Door d = doors.get(y); return d == null ? "?" : d.name != null ? d.name : "Floor " + number(y); }
    int number(int y) { return doors.headMap(y, true).size(); }

    /** Is it a full block, so nobody can get out or get stuck on it? */
    private static boolean full(Block b) {
        if (b.isPassable()) return false;
        var all = b.getCollisionShape().getBoundingBoxes();
        return all.size() == 1 && all.iterator().next().getVolume() > 0.999;
    }
    /** The first block of the wall of this side that is not full, or null. */
    private Block hole(int side, int from, int to) {
        int nx = SIDES[side][0], nz = SIDES[side][1];
        for (int h = from; h < to; h++) for (int a = -1; a <= 1; a++) { Block b = world.getBlockAt(x + 2 * nx - a * nz, h, z + 2 * nz + a * nx); if (!full(b)) return b; }
        return null;
    }
    /** Sides where the wall has a hole somewhere on this way. */
    @Override Set<Integer> bare(double from, double to) {
        Set<Integer> all = new TreeSet<>();
        for (int i = 0; i < 4; i++) if (hole(i, (int) from, (int) to + HIGH) != null) all.add(i);
        return all;
    }

    /** What is still missing or in the way between these two floors, for people. Null: it can drive. */
    String problem(int from, int to) {
        if (doors.size() < 2) return doors.isEmpty() ? "It still needs two floor doors" : "It still needs one more floor door";
        if (!landThere()) return "Not all land of the lift is loaded";
        Block b = blocked(from, to);
        if (b != null) return "Something is in the shaft: " + what(b) + ". Take it away";
        for (Door d : doors.subMap(from, true, to, true).values()) for (int i = 0; i < 4; i++) if (i != d.side) {
            Block hole = hole(i, d.y, d.y + HIGH);
            if (hole != null) return name(d.y) + " needs a wall on the " + NAMES[i] + " side of the shaft, at " + place(hole) + ". Use full blocks, like stone or glass";
        }
        for (int i : bare(from, to)) for (Lift o : plugin.lifts.all) if (o != this && o.world == world) {
            // The invisible wall is 3 blocks thick and would reach into the other cabin.
            int out = (o.x - x) * SIDES[i][0] + (o.z - z) * SIDES[i][1], along = Math.abs((o.x - x) * SIDES[i][1] + (o.z - z) * SIDES[i][0]);
            if (out > 0 && out < 6 && along < 3 && o.low() < to + HIGH && from < o.high() + HIGH) return "The lift beside it is too near without a wall between them, at " + place(hole(i, from, to + HIGH));
        }
        return null;
    }
    static String what(Block b) { return b.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ') + " at " + place(b); }
    String problem() { return problem(low(), high()); }

    /** Looks if the cabin can come now. */
    boolean complete() {
        if (ready || problem() != null) return ready;
        ready = true;
        here = low();
        level = to = here;
        show();
        return true;
    }

    // ---- what one sees

    @Override boolean there() { return super.there() && look.stream().allMatch(Entity::isValid); }
    @Override void show() {
        if (state != State.REST || !landThere()) return;
        if (motorBlock().isEmpty()) motorBlock().setType(Material.BARRIER, false);
        if (motor == null || !motor.isValid()) { motor = Looks.show(at(0, motorY, 0), powered ? "motor" : "motor_dark", 2, new Vector3f(), 3.2f, 1.2f, 1); }
        if (ready) super.show();
        for (Door d : doors.values()) {
            // Whatever happened before: a door is only open where the cabin stands.
            if (open && d.y == here && there()) d.show(true); else { d.close(); d.show(false); }
        }
        text();
    }
    /** The panel: in a corner, so it is never in the way of a door. */
    @Override void touch(Location at) {
        panel = Looks.show(at(Looks.PANEL_X, level + Looks.PANEL_Y, Looks.PANEL_Z), "panel", 0, new Vector3f(), 1.2f, 1.8f, 0.6f);
        Looks.light(panel, powered);
        touch = Parts.spawn(panel.getLocation(), Interaction.class, i -> { i.setInteractionWidth(0.8f); i.setInteractionHeight(1.65f); i.setResponsive(true); });
        panel.addPassenger(touch);
        look.addAll(List.of(panel, touch));
        carry(screen = Parts.words(at, 0, new Vector3f((float) Looks.PANEL_X + 0.045f, (float) Looks.PANEL_Y + 1.31f, (float) Looks.PANEL_Z), 0.9f));
        carry(list = Parts.words(at, 0, new Vector3f(), 0.5f));
        list.setAlignment(TextDisplay.TextAlignment.LEFT);
    }
    boolean isPanel(Entity e) { return e.equals(touch); }
    @Override void follow() {
        Parts.move(panel, at(Looks.PANEL_X, level + Looks.PANEL_Y, Looks.PANEL_Z));
        screens();
    }
    @Override void dress() { super.dress(); if (panel != null) Looks.light(panel, powered); }
    private String said = "", listed = "";
    /** Where the cabin is, on all screens, and which buttons are pressed. Only sent when it changes. */
    private void text() { screens(); if (list != null && list.isValid()) floors(); }
    private void screens() {
        Map.Entry<Integer, Door> d = doors.isEmpty() ? null : state == State.REST ? doors.floorEntry(here) : doors.floorEntry((int) Math.floor(level + 1.5));
        String s = !powered ? "" : !ready || d == null ? "--" : number(d.getKey()) + (state != State.DRIVE ? "" : to > from ? " ▲" : " ▼");
        for (Door o : doors.values()) o.text(s, !powered ? "dark" : stops.has(o.y) ? "call" : "on");
        if (screen != null && screen.isValid() && !s.equals(said)) { said = s; screen.text(Component.text(s, AMBER)); }
    }
    /** The buttons on the panel, the highest floor on top. The round ones are letters of the texture pack. */
    private void floors() {
        StringBuilder key = new StringBuilder();
        TextComponent.Builder all = Component.text();
        int wide = 0, n = 0;
        if (powered) for (int y : doors.descendingKeySet()) {
            boolean on = stops.has(y);
            String name = name(y);
            // The whole name is in the window.
            if (name.length() > 12) name = name.substring(0, 11).trim() + "…";
            key.append(on ? "+" : "-").append(name).append('\n');
            if (n++ > 0) all.append(Component.newline());
            all.append(Component.text(String.valueOf((char) ((on ? 0xE010 : 0xE000) + number(y) - 1)), NamedTextColor.WHITE).font(BUTTONS)).append(Component.text(" " + name, on ? AMBER : NamedTextColor.WHITE));
            wide = Math.max(wide, 14 + wide(name));
        }
        if (key.toString().equals(listed)) return;
        listed = key.toString();
        list.text(all.build());
        if (n == 0) return;
        // A letter of the game is a 40th of a block at size 1, a line is 10 high.
        float size = (float) Math.min(1.12 / (n * 0.25), Math.min(0.7 / (wide * 0.025), 0.75));
        double left = Looks.PANEL_Z + 0.35, low = Looks.PANEL_Y + 1.22 - n * 0.25 * size;
        Looks.glide(list, new Vector3f((float) Looks.PANEL_X + 0.035f, (float) low, (float) (left - wide * 0.0125 * size)), new Vector3f(size), 0);
    }
    /** About how wide this is in the game's own letters. */
    static int wide(String s) { int w = 0; for (char c : s.toCharArray()) w += "i.,:;|!'".indexOf(c) >= 0 ? 2 : c == 'l' ? 3 : "It[] ".indexOf(c) >= 0 ? 4 : "fk<>()".indexOf(c) >= 0 ? 5 : c < 0x250 ? 6 : 9; return w; }
    @Override void clear() { super.clear(); for (Entity e : look) e.remove(); look.clear(); panel = null; screen = list = null; touch = null; said = listed = ""; }
    @Override boolean isPart(Entity e) { return super.isPart(e) || isPanel(e); }
    @Override boolean owns(Entity e) { return super.owns(e) || look.contains(e) || e.equals(motor) || doors.values().stream().anyMatch(d -> d.owns(e)); }

    // ---- calling it

    static void tell(Player p, String s, boolean good) { p.sendActionBar(Component.text(s, good ? NamedTextColor.GREEN : NamedTextColor.RED)); }

    /** Somebody pressed a button: here, or in the cabin. */
    void press(Player p, int y) {
        if (!doors.containsKey(y)) return;
        Noise.click(inside(p) ? at(Looks.PANEL_X, level + 1.3, Looks.PANEL_Z) : doors.get(y).middle(), ready && powered);
        if (!ready && complete()) plugin.lifts.save();
        if (!ready) { p.sendMessage(Component.text("The lift is not ready. " + problem(), NamedTextColor.RED)); return; }
        if (state == State.REST && !there()) show();
        if (!there()) { tell(p, "The lift is not there right now. Try again in a moment", false); return; }
        // Whoever is in the cabin can always get out.
        if (!powered && !(state == State.REST && y == here && inside(p))) { tell(p, "No power", false); p.sendMessage(Component.text("The lift has no power. " + why, NamedTextColor.RED)); return; }
        if (state == State.REST && y == here) { if (open) until = Math.max(until, clock + OPEN); else open(); return; }
        // Say it now, and not only when the door is shut.
        String no = state == State.REST ? problem(Math.min(here, y), Math.max(here, y)) : null;
        if (no != null) { p.sendMessage(Component.text(no, NamedTextColor.RED)); return; }
        stops.add(y);
        text();
        tell(p, inside(p) ? "Next stop: " + name(y) : "The lift is coming", true);
        if (state == State.DRIVE && !turned) shorten(y);
        again = clock;
        if (state == State.REST && open) until = Math.min(until, Math.max(clock, SHORT));
        plugin.run(this);
    }
    /** Somebody waits on the way: stop there first, if there is still time to do it softly. */
    private void shorten(int y) {
        if (to > from ? y >= to : y <= to) return;
        Curve c = curve.ending(y - from, pace, tick - since);
        if (c == null) return;
        curve = c;
        to = y;
    }

    // ---- the door

    @Override boolean busy() { return state != State.REST || open || !stops.isEmpty(); }

    /** The only place where a door ever opens. */
    void open() {
        Door d = doors.get(here);
        if (state != State.REST || d == null || level != here || !there()) return;
        open = true;
        clock = again = 0;
        until = stops.isEmpty() ? OPEN : OPEN / 2;
        if (!slid) { slide(d.side, true); d.slide(true); Noise.door(d.middle(), true); }
        slid = false;
        d.open();
        text();
        plugin.run(this);
    }
    private void shut() {
        open = false;
        Door d = doors.get(here);
        if (d != null) { d.close(); d.slide(false); slide(d.side, false); Noise.door(d.middle(), false); }
    }

    @Override void tick() {
        if (state != State.REST) {
            // It may be told in take already that there is nothing left.
            if (state == State.DRIVE && !out && (tick - since) % EVERY == 0 && (current == null || !current.take(USES)) && !out) power(false, why);
            super.tick();
            return;
        }
        clock++;
        if (base == null || !base.isValid()) { sleep(); return; }
        if (open) {
            // Did the solid floor come up in time for everybody?
            if (clock <= 20) for (Player p : last) if (p.isOnline() && !p.isDead() && near(p.getLocation(), 1.5) && p.getLocation().getY() < level - 0.3 && p.getLocation().getY() > level - 6) { Location l = p.getLocation(); bring(p, at(Math.clamp(l.getX() - x - 0.5, -1.1, 1.1), level + 0.05, Math.clamp(l.getZ() - z - 0.5, -1.1, 1.1))); }
            if (clock < until) return;
            // Without power the door stays open as long as somebody is in the cabin.
            if (!powered && world.getPlayers().stream().anyMatch(p -> p.getGameMode() != GameMode.SPECTATOR && !p.isDead() && inCabin(p.getLocation()))) { until = clock + 20; return; }
            Door d = doors.get(here);
            Player in = null;
            if (d != null) for (Player p : world.getPlayers()) if (p.getGameMode() != GameMode.SPECTATOR && !p.isDead() && d.stands(p.getLocation())) in = p;
            if (in != null) {
                until = clock + 10;
                if (!stops.isEmpty()) tell(in, "Step away from the door", false);
                if (clock > STUCK && !stops.isEmpty()) { stops.clear(); }
                return;
            }
            out(d);
            shut();
            again = clock;
        }
        if (stops.isEmpty()) { plugin.rest(this); return; }
        if (clock >= again) { again = clock + 10; depart(); }
    }
    /** Animals and other things that live can't ride. They wait in front of the door. */
    private void out(Door d) {
        if (d == null) return;
        Location to = d.outside();
        if (to == null) return;
        for (Entity e : world.getNearbyEntities(at(0, level + 1.5, 0), 2.6, 1.6, 2.6)) if (e instanceof LivingEntity && !(e instanceof Player) && !e.getPersistentDataContainer().has(Parts.PART) && !e.isInsideVehicle() && (!stops.isEmpty() && inCabin(e.getLocation()) || d.stands(e.getLocation()))) e.teleport(to);
    }

    private void depart() {
        Integer next = stops.next(here);
        if (next != null && !doors.containsKey(next)) { stops.remove(next); return; }
        if (next == null) return;
        if (next == here) { stops.remove(here); open(); return; }
        int low = Math.min(here, next), high = Math.max(here, next);
        List<Player> in = world.getPlayers().stream().filter(p -> inCabin(p.getLocation()) && p.getGameMode() != GameMode.SPECTATOR).toList();
        String no = !powered ? "No power" : world.getPlayers().stream().noneMatch(p -> near(p.getLocation(), NEAR)) ? "Nobody is here" : in.stream().anyMatch(Entity::isInsideVehicle) ? "Get off first, then the lift can drive" : problem(low, high);
        if (no == null && other(next > here ? level + HIGH : low - 1, next > here ? high + HIGH : level - 0.6)) no = "Somebody is in the shaft";
        if (no != null) {
            stops.clear();
            for (Player p : world.getPlayers()) if (near(p.getLocation(), 6)) tell(p, no, false);
            if (!in.isEmpty()) open(); else plugin.rest(this);
            return;
        }
        if (plugin.driving() >= DefenderLift.DRIVING) { for (Player p : in) tell(p, "Too many lifts are driving. This one goes in a moment", false); return; }
        turned = out = false;
        far = Integer.MIN_VALUE;
        start(next);
    }
    /** Is somebody in this part of the shaft who does not ride? */
    private boolean other(double low, double high) {
        for (Player p : world.getPlayers()) {
            Location l = p.getLocation();
            if (!riders.containsKey(p.getUniqueId()) && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR && near(l, 1.5) && l.getY() > low && l.getY() < high) return true;
        }
        return false;
    }

    /** Looks so far ahead that it can still stop softly, and goes back when something is there. */
    @Override void look() {
        int t = tick - since;
        if (turned || t + 3 > curve.ticks - curve.ramp) return;
        boolean up = to > from;
        double brake = curve.least(t) - Math.abs(level - from) + 1;
        int h = up ? (int) Math.floor(level + HIGH + brake) : (int) Math.floor(level - brake);
        if (up ? h >= to + HIGH : h < to) h = (int) (up ? to + HIGH - 1 : to);
        Block b = null;
        if (h != far) { far = h; b = blocked(h); }
        boolean man = b == null && t % 5 == 0 && other(up ? level + HIGH : to - 1, up ? to + HIGH : level - 0.6 - 0.5);
        if (b == null && !man) return;
        if (!softly()) return;
        turned = true;
        upward = up;
        stops.clear();
        for (Rider r : riders.values()) r.player.sendMessage(Component.text(man ? "Somebody is in the shaft. The lift goes back" : "Something is in the shaft: " + what(b) + ". The lift goes back", NamedTextColor.RED));
    }
    @Override double onward() {
        if (!turned && !out) return Double.NaN;
        Integer goal = null;
        if (out) {
            // Never to where something is in the way.
            NavigableMap<Integer, Door> free = !turned ? doors : upward ? doors.headMap((int) Math.floor(to), true) : doors.tailMap((int) Math.ceil(to), true);
            for (int y : free.keySet()) if (goal == null || Math.abs(y - to) < Math.abs(goal - to)) goal = y;
        }
        if (goal == null) goal = here;
        return goal == to ? Double.NaN : goal;
    }

    /** The doors begin to slide while the riders still float the last moment. */
    @Override void coming() {
        Door d = doors.get((int) to);
        if (d == null) return;
        slid = true;
        d.slide(true);
        slide(d.side, true);
        if (powered) Noise.ding(at(0, to + 2, 0));
        Noise.door(d.middle(), true);
    }
    private boolean slid;
    @Override void arrived() {
        here = (int) to;
        level = here;
        stops.remove(here);
        turned = out = false;
        open();
        text();
        plugin.lifts.saveSoon();
    }
    @Override void start(double target) { last.clear(); super.start(target); last.addAll(riders.values().stream().map(r -> r.player).toList()); text(); }
    /** The cabin is again where it stood before. All doors are shut. */
    @Override void failed() { open = false; turned = out = slid = false; stops.clear(); level = to = here; plugin.rest(this); show(); }

    /** Its land is gone. It comes back with it. */
    private void sleep() {
        for (Player p : empty()) tell(p, "The lift is not there right now", false);
        stops.clear();
        if (open) { open = false; if (landThere()) shut(); }
        clear();
        plugin.rest(this);
        show();
    }

    // ---- building

    void add(Door d) {
        doors.put(d.y, d);
        d.close();
        dress();
        if (landThere()) d.show(false);
        if (!ready) complete();
        text();
    }
    /** Only while it stands. */
    void take(Door d) {
        settle();
        d.remove();
        doors.remove(d.y);
        stops.remove(d.y);
        if (doors.size() < 2) ready = false;
        else if (here == d.y) { Integer up = doors.ceilingKey(here); here = up != null ? up : doors.lastKey(); level = to = here; }
        show();
    }
    /** Everybody out, the door shut, no cabin. */
    private void settle() {
        empty();
        if (open) shut();
        open = false;
        stops.clear();
        clear();
        plugin.rest(this);
    }
    /** The whole lift is taken down. */
    void takeAll() {
        unplug();
        settle();
        for (Door d : doors.values()) d.remove();
        if (motor != null) motor.remove();
        motor = null;
        if (motorBlock().getType() == Material.BARRIER) motorBlock().setType(Material.AIR, false);
    }
    /** The server stops or the plugin goes off: doors shut, nobody in the shaft. The barriers stay. */
    void off() {
        // On the way it is still nearer to where it came from, or it is there already.
        if (state == State.ARRIVE || state == State.LAND) here = (int) to;
        unplug();
        empty();
        open = slid = out = turned = false;
        state = State.REST;
        clear();
        if (landThere()) for (Door d : doors.values()) d.close();
        for (Door d : doors.values()) d.hide();
        if (motor != null) motor.remove();
        motor = null;
        plugin.rest(this);
    }
}
