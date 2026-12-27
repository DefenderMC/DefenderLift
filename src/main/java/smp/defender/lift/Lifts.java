package smp.defender.lift;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

/** All lifts that somebody built: the file, where they are, and what may be placed. */
final class Lifts {
    static final int EACH = 3;
    private final DefenderLift plugin;
    private final File file;
    final List<Lift> all = new ArrayList<>();
    /** The file could not be read. Then nothing is ever written over it, and nothing new is built. */
    boolean broken;
    private boolean dirty;
    /** Lifts in worlds that are not there now. They stay in the file. */
    private final Map<String, ConfigurationSection> away = new LinkedHashMap<>();
    private final Map<String, List<Lift>> cells = new HashMap<>();

    Lifts(DefenderLift plugin, File folder) { this.plugin = plugin; file = new File(folder, "lifts.yml"); }

    // ---- the file

    void load() {
        if (!file.exists()) return;
        try {
            YamlConfiguration c = new YamlConfiguration();
            c.load(file);
            ConfigurationSection s = c.getConfigurationSection("lifts");
            // A file that is empty or something else is not one of ours any more.
            if (s == null) throw new InvalidConfigurationException("there is no list of lifts in it");
            // The last line. Half a file can look fine too.
            if (!c.getBoolean("whole")) throw new InvalidConfigurationException("the end is missing");
            for (String id : s.getKeys(false)) {
                ConfigurationSection l = s.getConfigurationSection(id);
                if (l == null) throw new InvalidConfigurationException(id + " is no lift");
                read(id, l);
            }
        } catch (IOException | InvalidConfigurationException | RuntimeException e) {
            broken = true;
            all.clear();
            away.clear();
            plugin.getLogger().severe("lifts.yml could not be read, so there are no lifts now. All doors stay shut and the file is not changed. Repair it and restart. " + e);
        }
        index();
    }
    private static int number(ConfigurationSection c, String key) throws InvalidConfigurationException { if (!c.isInt(key)) throw new InvalidConfigurationException(c.getCurrentPath() + ": " + key + " is missing or no number"); return c.getInt(key); }
    private void read(String id, ConfigurationSection c) throws InvalidConfigurationException {
        String where = c.getString("world");
        ConfigurationSection doors = c.getConfigurationSection("floors");
        if (where == null || doors == null) throw new InvalidConfigurationException(id + ": world or floors are missing");
        World w = plugin.getServer().getWorld(where);
        UUID owner = UUID.fromString(String.valueOf(c.getString("owner")));
        Lift l = new Lift(plugin, id, w, number(c, "x"), number(c, "motor"), number(c, "z"), owner);
        l.speed(number(c, "speed"));
        // Up to 0.2.0 there was only one look, and no word about it.
        l.style = c.getString("style", Looks.GLASS);
        for (String y : doors.getKeys(false)) {
            int side = List.of(Cabin.NAMES).indexOf(String.valueOf(doors.getString(y + ".side")));
            if (side < 0) throw new InvalidConfigurationException(id + ": the side of floor " + y + " is wrong");
            int h = Integer.parseInt(y);
            l.doors.put(h, new Door(l, h, side, doors.getString(y + ".name")));
        }
        l.ready = c.getBoolean("ready") && l.doors.size() > 1;
        if (l.ready) {
            int here = number(c, "cabin");
            l.here = l.doors.containsKey(here) ? here : l.low();
            l.level = l.to = l.here;
        }
        if (w == null) away.put(id, c); else all.add(l);
    }
    /** A world came later than the plugin. */
    void world(World w) {
        for (String id : List.copyOf(away.keySet())) if (w.getName().equals(away.get(id).getString("world"))) {
            try { read(id, away.get(id)); away.remove(id); all.getLast().plug(); all.getLast().show(); } catch (InvalidConfigurationException e) { plugin.getLogger().warning(id + ": " + e.getMessage()); }
        }
        index();
    }
    /** A world goes. Its lifts wait for it in the file. */
    void gone(World w) {
        List<Lift> some = all.stream().filter(l -> l.world == w).toList();
        if (some.isEmpty()) return;
        for (Lift l : some) l.off();
        YamlConfiguration c = write();
        for (Lift l : some) { away.put(l.id, c.getConfigurationSection("lifts." + l.id)); all.remove(l); }
        index();
        save();
    }

    private YamlConfiguration write() {
        YamlConfiguration c = new YamlConfiguration();
        c.createSection("lifts");
        away.forEach((id, s) -> c.createSection("lifts." + id, s.getValues(false)));
        for (Lift l : all) {
            ConfigurationSection s = c.createSection("lifts." + l.id);
            s.set("world", l.world.getName());
            s.set("x", l.x);
            s.set("motor", l.motorY);
            s.set("z", l.z);
            s.set("owner", l.owner.toString());
            s.set("speed", l.speed());
            s.set("style", l.style);
            s.set("ready", l.ready);
            s.set("cabin", l.here);
            s.createSection("floors");
            for (Door d : l.doors.values()) { s.set("floors." + d.y + ".side", Cabin.NAMES[d.side]); if (d.name != null) s.set("floors." + d.y + ".name", d.name); }
        }
        c.set("whole", true);
        return c;
    }
    void save() {
        dirty = false;
        if (broken) return;
        try {
            Files.createDirectories(file.getParentFile().toPath());
            Path next = file.toPath().resolveSibling("lifts.yml.new");
            Files.writeString(next, write().saveToString());
            // Never half a file, also not when the server dies right now.
            Files.move(next, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) { plugin.getLogger().warning("Could not save the lifts: " + e); }
    }
    /** Only the floor of a cabin is new. Once the clock stops is soon enough. */
    void saveSoon() { dirty = true; }
    void saveIfNew() { if (dirty) save(); }

    // ---- where

    private static String cell(World w, int cx, int cz) { return w.getName() + " " + cx + " " + cz; }
    void index() {
        cells.clear();
        for (Lift l : all) for (int cx = l.x - 2 >> 4; cx <= l.x + 2 >> 4; cx++) for (int cz = l.z - 2 >> 4; cz <= l.z + 2 >> 4; cz++) cells.computeIfAbsent(cell(l.world, cx, cz), k -> new ArrayList<>()).add(l);
    }
    /** The lift that this block belongs to, with its shaft, or null. Quick, because water and pistons ask it all the time. */
    Lift at(Block b) {
        if (all.isEmpty()) return null;
        for (Lift l : cells.getOrDefault(cell(b.getWorld(), b.getX() >> 4, b.getZ() >> 4), List.of())) if (Math.abs(b.getX() - l.x) <= 2 && Math.abs(b.getZ() - l.z) <= 2 && l.holds(b)) return l;
        return null;
    }
    /** The lifts whose land is partly in this chunk. */
    List<Lift> in(World w, int cx, int cz) { return all.stream().filter(l -> l.world == w && cx >= l.x - 3 >> 4 && cx <= l.x + 3 >> 4 && cz >= l.z - 3 >> 4 && cz <= l.z + 3 >> 4).toList(); }

    // ---- building

    /** Would a shaft here be in another one? There has to be room for a wall between them. */
    private String clash(Lift me, World w, int x, int z, int low, int high) {
        for (Lift o : all) if (o != me && o.world == w && Math.abs(o.x - x) < 4 && Math.abs(o.z - z) < 4 && low <= o.motorY && Math.min(o.low(), o.motorY) <= high) return "Too near to another lift. Leave one block for a wall between the shafts";
        TestLift t = plugin.lift;
        if (t != null && t.world == w && Math.abs(t.x - x) < 7 && Math.abs(t.z - z) < 7 && low <= t.high() + 3 && t.low() <= high) return "The test cabin is here. Use /lift remove first";
        return null;
    }
    /** For the test cabin: is a lift where it would be? */
    boolean near(World w, int x, int z, int low, int high) { return all.stream().anyMatch(o -> o.world == w && Math.abs(o.x - x) < 7 && Math.abs(o.z - z) < 7 && low <= o.motorY && Math.min(o.low(), o.motorY) <= high); }

    /** @return what is wrong, or null when it is there */
    String motor(Player p, Block b) {
        if (broken) return "lifts.yml could not be read. An admin has to repair it first";
        if (!b.isEmpty()) return "Something is there already: " + Lift.what(b);
        if (b.getY() - 1 - Cabin.HIGH - Lift.LEAST < b.getWorld().getMinHeight()) return "Too low for a lift";
        if (all.stream().filter(l -> l.owner.equals(p.getUniqueId())).count() + away.values().stream().filter(s -> p.getUniqueId().toString().equals(s.getString("owner"))).count() >= EACH) return "You have " + EACH + " lifts already. That is the most";
        String no = clash(null, b.getWorld(), b.getX(), b.getZ(), b.getY() - 1, b.getY());
        if (no != null) return no;
        int n = 1;
        while (id("lift" + n)) n++;
        Lift l = new Lift(plugin, "lift" + n, b.getWorld(), b.getX(), b.getY(), b.getZ(), p.getUniqueId());
        if (!l.landThere()) return "The land here is not loaded yet";
        b.setType(Material.BARRIER, false);
        all.add(l);
        index();
        l.plug();
        l.show();
        save();
        return null;
    }
    private boolean id(String s) { return away.containsKey(s) || all.stream().anyMatch(l -> l.id.equals(s)); }

    /** The door goes into the wall of the nearest shaft under a motor. The block that was clicked only has to be one of the three beside each other. */
    String door(Player p, Block b, Lift[] made) {
        if (broken) return "lifts.yml could not be read. An admin has to repair it first";
        Lift l = null;
        int side = -1;
        boolean both = false;
        for (Lift o : all) if (o.world == b.getWorld() && b.getY() < o.motorY) for (int i = 0; i < 4; i++) {
            int dx = b.getX() - o.x, dz = b.getZ() - o.z;
            if (dx * Cabin.SIDES[i][0] + dz * Cabin.SIDES[i][1] != 2 || Math.abs(dx * Cabin.SIDES[i][1] + dz * Cabin.SIDES[i][0]) > 1) continue;
            // Of two lifts over each other it is the one with the nearer motor.
            if (l == null || o.motorY < l.motorY) { l = o; side = i; }
        }
        // A wall between two shafts.
        if (l != null) for (Lift o : all) if (o != l && o.world == l.world && b.getY() < o.motorY && (o.doors.isEmpty() || b.getY() + Cabin.HIGH > o.low()) && Math.max(Math.abs(b.getX() - o.x), Math.abs(b.getZ() - o.z)) <= 2) both = true;
        if (both) return "Behind this wall is another lift. Put the door on another side";
        if (l == null) return "There is no lift motor over this place. Put the motor on top of the shaft first. The door goes into the wall, 2 blocks from the middle";
        if (!plugin.allowed(l.owner, p)) return "This lift belongs to somebody else";
        if (!l.stands()) return "Wait until the lift has stopped";
        int y = b.getY(), low = Math.min(y, l.low()), high = Math.max(y, l.high());
        if (l.doors.size() >= Lift.FLOORS) return "A lift has at most " + Lift.FLOORS + " floors";
        if (l.doors.isEmpty()) { low = high = y; }
        for (int f : l.doors.keySet()) if (Math.abs(f - y) < Lift.LEAST) return f == y ? "This floor has a door already" : "Too near to the next floor. Leave at least " + Lift.LEAST + " blocks from floor to floor";
        if (high - low > Lift.MOST) return "Too high: at most " + Lift.MOST + " blocks from the lowest to the highest floor";
        if (y + Cabin.HIGH > l.motorY) return "Too near to the motor. The cabin needs " + Cabin.HIGH + " blocks over the floor";
        if (l.motorY - high > Lift.MOST) return "Too far under the motor: at most " + Lift.MOST + " blocks";
        String no = clash(l, l.world, l.x, l.z, low, l.motorY);
        if (no != null) return no;
        if (!l.landThere()) return "Not all land of the lift is loaded";
        Door d = new Door(l, y, side, null);
        for (Block k : d.blocks()) if (!k.isEmpty()) return "The door needs a hole of 3 x 3 blocks. In the way: " + Lift.what(k);
        if (l.world.getBlockAt(l.x + 2 * Cabin.SIDES[side][0], y - 1, l.z + 2 * Cabin.SIDES[side][1]).isPassable()) return "The door needs a solid block under its middle";
        for (Player o : l.world.getPlayers()) if (d.fills(o.getLocation()) && o.getGameMode() != GameMode.SPECTATOR) return "Somebody stands where the door will be";
        l.add(d);
        index();
        save();
        made[0] = l;
        return null;
    }

    void take(Lift l, Door d) { l.take(d); index(); save(); }
    void take(Lift l) { l.takeAll(); all.remove(l); index(); save(); }
}
