package smp.defender.lift;

import io.papermc.paper.event.player.PlayerFailMoveEvent;
import java.io.File;
import java.io.IOException;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.*;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/** Lifts that players build, and the test cabin. */
public final class DefenderLift extends JavaPlugin implements Listener {
    static final int LEAST = 4, MOST = 100;
    /** So many lifts may drive at once. */
    static final int DRIVING = 5;
    private static final String ADMIN = "defenderlift.admin";
    /** Half a second without falls and walls that hurt, after the lift let go of somebody. */
    private static final int SOFT = 10;
    /** The test cabin, or null. Mode and speed are only for it. */
    TestLift lift;
    boolean hold;
    int speed;
    Lifts lifts;
    Menus menus;
    private BukkitTask task;
    /** Everything that needs the clock now. */
    private Set<Cabin> busy;
    /** Shafts of test cabins that a crash took away: world, x, y, z, height. Who was saved high up in one is brought down when they join. */
    private List<String> old;
    private Map<UUID, Integer> soft;
    /** Who the lift itself moves right now. */
    private Set<UUID> moved;
    /** Whose line was too bad for standing. They are held until they leave the game. */
    Set<UUID> poor;

    @Override public void onEnable() {
        speed = 4;
        busy = new LinkedHashSet<>();
        old = new ArrayList<>(YamlConfiguration.loadConfiguration(file()).getStringList("shafts"));
        soft = new HashMap<>();
        moved = new HashSet<>();
        poor = new HashSet<>();
        lifts = new Lifts(this, getDataFolder());
        if (menus == null) menus = new Menus(this);
        lifts.load();
        for (World w : getServer().getWorlds()) tidy(w.getEntities());
        for (Player p : getServer().getOnlinePlayers()) Rider.free(p);
        String no = noElectricity();
        electric = no == null;
        if (!electric) getLogger().severe(no);
        for (Lift l : lifts.all) { l.plug(); l.show(); }
        getServer().getPluginManager().registerEvents(this, this);
    }
    @Override public void onDisable() {
        if (lift != null) take();
        if (lifts == null) return;
        for (Lift l : lifts.all) l.off();
        lifts.save();
    }

    private File file() { return new File(getDataFolder(), "shafts.yml"); }
    /** Written when a test cabin is made and when it is taken away. So after a crash we know where it was. */
    private void save() {
        List<String> all = new ArrayList<>(old);
        if (lift != null) all.add(lift.world.getName() + " " + lift.x + " " + lift.y + " " + lift.z + " " + lift.height);
        if (all.isEmpty() && !file().exists()) return;
        YamlConfiguration y = new YamlConfiguration();
        y.set("shafts", all.subList(Math.max(0, all.size() - 20), all.size()));
        try { y.save(file()); } catch (IOException e) { getLogger().warning("Could not save " + file() + ": " + e); }
    }
    private void take() { lift.remove(); lift = null; save(); }

    /** One clock for all lifts. It runs only while one of them does something. */
    void run(Cabin c) {
        busy.add(c);
        if (task == null) task = getServer().getScheduler().runTaskTimer(this, () -> {
            for (Cabin b : List.copyOf(busy)) {
                // One lift with a fault must not stop the others.
                try { if (busy.contains(b)) b.tick(); } catch (RuntimeException e) { getLogger().log(java.util.logging.Level.SEVERE, "A lift at " + b.x + " " + b.z + " had to stop", e); busy.remove(b); b.stop("The lift had a fault"); }
            }
        }, 1, 1);
    }
    /** It stands. */
    void rest(Cabin c) {
        busy.remove(c);
        if (busy.isEmpty() && task != null) { task.cancel(); task = null; }
        lifts.saveIfNew();
    }
    int driving() { return (int) busy.stream().filter(c -> !c.stands()).count(); }
    void soft(Player p) { soft.put(p.getUniqueId(), Bukkit.getCurrentTick() + SOFT); }
    /** Does something with a player that the lift must not take for somebody else's doing. */
    void moving(Player p, Runnable what) { moved.add(p.getUniqueId()); try { what.run(); } finally { moved.remove(p.getUniqueId()); } }

    /** Is there a DefenderPower that lifts can use? */
    boolean electric;
    /** @return what is wrong with it, or null */
    private String noElectricity() {
        org.bukkit.plugin.Plugin p = getServer().getPluginManager().getPlugin("DefenderPower");
        String need = " Lifts need DefenderPower 1.3.0 or newer. Until then all lifts stand still, and only owners and admins can change them";
        if (p == null) return "DefenderPower is missing." + need;
        try { Class.forName("smp.defender.power.api.PowerPlace", false, getClassLoader()); } catch (ClassNotFoundException | LinkageError e) { return "DefenderPower " + p.getPluginMeta().getVersion() + " is too old." + need; }
        return Power.there() ? null : "DefenderPower is there, but it did not start. Look for its fault further up in this log." + need;
    }
    /** The owner, their friends and admins. */
    boolean allowed(UUID owner, Player p) { return owner.equals(p.getUniqueId()) || p.hasPermission(ADMIN) || electric && Power.friend(owner, p.getUniqueId()); }

    // ---- the command

    private static void say(CommandSender s, String text, TextColor c) { s.sendMessage(Component.text(text, c)); }
    private static void no(CommandSender s, String text) { say(s, text, NamedTextColor.RED); }
    private static void yes(CommandSender s, String text) { say(s, text, NamedTextColor.GREEN); }
    /** A whole number in this range, or null. */
    private static Integer number(String a, int least, int most) { try { int n = Integer.parseInt(a); return n < least || n > most ? null : n; } catch (NumberFormatException e) { return null; } }

    @Override public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String what = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        boolean admin = s.hasPermission(ADMIN);
        switch (what) {
            case "up", "down" -> {
                if (!(s instanceof Player p)) { no(s, "Only players in the cabin can do that"); return true; }
                if (lift == null || !lift.inCabin(p.getLocation())) { no(s, "Stand in the cabin first"); return true; }
                String why = lift.go(what.equals("up"));
                if (why != null) no(s, why);
            }
            case "test", "mode", "speed", "remove", "give" -> {
                if (!admin) { no(s, "Only admins can do that"); return true; }
                switch (what) { case "test" -> test(s, a); case "mode" -> mode(s, a); case "speed" -> speed(s, a); case "give" -> give(s, a); default -> { if (lift == null) no(s, "There is no test cabin. To take a real lift down, right-click its motor"); else { take(); yes(s, "The lift is gone. No block was changed"); } } }
            }
            default -> say(s, admin ? "/lift give <motor|door> [how many]. The test cabin: /lift test [height 4-100] | up | down | mode <stand|hold> | speed <1-8> | remove" : "Press the button beside the door, then right-click the panel in the cabin", NamedTextColor.GRAY);
        }
        return true;
    }

    private void give(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) { no(s, "Only a player can do that"); return; }
        String t = a.length < 2 ? "" : a[1].toLowerCase(Locale.ROOT);
        Integer n = a.length < 3 ? Integer.valueOf(1) : number(a[2], 1, 64);
        if (!t.equals("motor") && !t.equals("door") || n == null) { no(s, "/lift give <motor|door> [1-64]"); return; }
        Items i = t.equals("motor") ? Items.MOTOR : Items.DOOR;
        i.give(p, n);
        yes(s, "You have " + n + " x " + i.label);
    }

    private void test(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) { no(s, "Only a player can do that, the lift comes where you stand"); return; }
        if (lift != null) { no(s, "There already is a test lift at " + lift.x + " " + lift.y + " " + lift.z + ". Use /lift remove first"); return; }
        Integer height = a.length < 2 ? Integer.valueOf(20) : number(a[1], LEAST, MOST);
        if (height == null) { no(s, "The height is a whole number from " + LEAST + " to " + MOST); return; }
        if (p.isInsideVehicle()) { no(s, "Get off first"); return; }
        Location l = p.getLocation();
        World w = p.getWorld();
        TestLift n = new TestLift(this, w, l.getBlockX(), l.getBlockY(), l.getBlockZ(), height);
        if (n.y < w.getMinHeight() || n.y + height + Cabin.HIGH > w.getMaxHeight()) { no(s, "Too high: the world ends at " + w.getMaxHeight()); return; }
        for (int dx = -1; dx <= 1; dx += 2) for (int dz = -1; dz <= 1; dz += 2) if (!w.isChunkLoaded(n.x + dx >> 4, n.z + dz >> 4)) { no(s, "The land here is not loaded yet"); return; }
        // The lower floor has to be safe without the lift too.
        if (w.getBlockAt(n.x, n.y - 1, n.z).isPassable()) { no(s, "Stand on a solid block first"); return; }
        if (lifts.near(w, n.x, n.z, n.y, n.y + height + Cabin.HIGH)) { no(s, "Too near to a real lift. Go some blocks away"); return; }
        Block b = n.blocked(n.low(), n.high());
        if (b != null) { no(s, "No room: the lift needs 3 x 3 blocks of air, " + (height + Cabin.HIGH) + " high. In the way: " + b.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ') + " at " + b.getX() + " " + b.getY() + " " + b.getZ() + ". Nothing was changed"); return; }
        n.show();
        if (!n.there()) { n.remove(); no(s, "The lift could not be put here. Nothing was changed"); return; }
        lift = n;
        save();
        yes(s, "The test lift is here, " + height + " blocks high. Right-click the cabin or use /lift up. The south side is open");
    }

    private void mode(CommandSender s, String[] a) {
        String m = a.length < 2 ? "" : a[1].toLowerCase(Locale.ROOT);
        if (!m.equals("stand") && !m.equals("hold")) { say(s, "Now: " + (hold ? "hold" : "stand") + ". Use /lift mode stand or /lift mode hold", NamedTextColor.GRAY); return; }
        hold = m.equals("hold");
        yes(s, (hold ? "Hold: you sit still while it drives" : "Stand: you stand and can walk while it drives") + later());
    }
    private void speed(CommandSender s, String[] a) {
        Integer n = a.length < 2 ? null : number(a[1], 1, 8);
        if (n == null) { say(s, "Now: " + speed + " blocks per second. Use /lift speed <1-8>", NamedTextColor.GRAY); return; }
        speed = n;
        yes(s, "Speed: " + n + " blocks per second" + later());
    }
    private String later() { return lift != null && !lift.stands() ? ", from the next ride on" : ""; }

    @Override public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        boolean admin = s.hasPermission(ADMIN);
        List<String> all = a.length == 1 ? admin ? List.of("give", "test", "up", "down", "mode", "speed", "remove") : List.<String>of() : a.length != 2 || !admin ? List.of()
            : switch (a[0].toLowerCase(Locale.ROOT)) { case "test" -> List.of("20"); case "give" -> List.of("motor", "door"); case "mode" -> List.of("stand", "hold"); case "speed" -> List.of("1", "2", "3", "4", "5", "6", "7", "8"); default -> List.of(); };
        String begin = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
        return all.stream().filter(x -> x.startsWith(begin)).toList();
    }

    // ---- the cabin and the doors

    @EventHandler(ignoreCancelled = true) public void onClick(PlayerInteractEntityEvent e) {
        Player p = e.getPlayer();
        boolean may = e.getHand() == EquipmentSlot.HAND && p.getGameMode() != GameMode.SPECTATOR;
        if (lift != null && lift.isPart(e.getRightClicked())) {
            e.setCancelled(true);
            if (!may || !lift.stands()) return;
            String why = lift.go(!lift.up());
            if (why != null) p.sendActionBar(Component.text(why, NamedTextColor.RED));
            return;
        }
        if (!e.getRightClicked().getPersistentDataContainer().has(Parts.PART, PersistentDataType.BYTE)) return;
        e.setCancelled(true);
        if (may) for (Lift l : lifts.all) if (l.isPanel(e.getRightClicked())) { menus.floors(p, l); return; }
    }
    /** The doors and the motor are barrier blocks, so a click on them is a click on a block. */
    @EventHandler(priority = EventPriority.HIGH) public void onUse(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || b == null) return;
        Player p = e.getPlayer();
        Lift l = lifts.at(b);
        if (l != null) {
            e.setCancelled(true);
            if (e.getHand() != EquipmentSlot.HAND || p.getGameMode() == GameMode.SPECTATOR) return;
            Door d = l.door(b);
            if (l.isMotor(b)) menus.motor(p, l);
            // Somebody who got into the shaft and can't get out.
            else if (l.inTrouble(p) && !l.inside(p)) l.down(p);
            else if (d != null && p.isSneaking() && allowed(l.owner, p)) menus.door(p, l, d);
            else if (d != null) l.press(p, d.y);
            return;
        }
        Items i = Items.of(e.getItem());
        if (i == null) return;
        boolean denied = e.useItemInHand() == Event.Result.DENY;
        // They are normal blocks for the game. It must never put them down itself.
        e.setCancelled(true);
        if (denied || p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.ADVENTURE) return;
        Block to = b.getRelative(e.getBlockFace());
        Lift[] made = {null};
        String no = i == Items.MOTOR ? lifts.motor(p, to) : lifts.door(p, to, made);
        if (no != null) { no(p, no + ". Nothing was changed"); return; }
        if (p.getGameMode() != GameMode.CREATIVE) e.getItem().subtract();
        if (i == Items.MOTOR) { yes(p, "The motor is there. Now put a floor door into the wall of the shaft on each floor"); String off = lifts.at(to).noPower(); say(p, off == null ? "It has power from the house box" : "It has no power yet. " + off, off == null ? NamedTextColor.GREEN : NamedTextColor.YELLOW); return; }
        Lift n = made[0];
        String more = n.problem();
        if (more == null) { yes(p, "The door is there. The lift is ready, with " + n.doors.size() + " floors. Shift and right-click a door to give the floor a name"); if (!n.powered()) say(p, "It has no power yet. " + n.noPower(), NamedTextColor.YELLOW); }
        else say(p, "The door is there. " + more, NamedTextColor.YELLOW);
    }

    /** They are echo shards underneath. Nobody shall lose a motor in a compass. */
    @EventHandler public void onCraft(PrepareItemCraftEvent e) { for (ItemStack i : e.getInventory().getMatrix()) if (Items.of(i) != null) { e.getInventory().setResult(null); return; } }
    @EventHandler(ignoreCancelled = true) public void onCrafter(CrafterCraftEvent e) { if (e.getBlock().getState(false) instanceof org.bukkit.block.Container c) for (ItemStack i : c.getInventory().getContents()) if (Items.of(i) != null) { e.setCancelled(true); return; } }

    /** Nobody can break it, also not in creative mode. */
    @EventHandler(ignoreCancelled = true) public void onHit(EntityDamageEvent e) { if (!(e.getEntity() instanceof Player) && e.getEntity().getPersistentDataContainer().has(Parts.PART, PersistentDataType.BYTE)) e.setCancelled(true); }
    @EventHandler(ignoreCancelled = true) public void onPlace(BlockPlaceEvent e) {
        if (Items.of(e.getItemInHand()) != null) { e.setCancelled(true); return; }
        if (lift != null && lift.shaft(e.getBlockPlaced()) || lifts.at(e.getBlockPlaced()) != null) { e.setCancelled(true); e.getPlayer().sendActionBar(Component.text("The lift drives here", NamedTextColor.RED)); }
    }
    @EventHandler(ignoreCancelled = true) public void onBucket(PlayerBucketEmptyEvent e) { if (ours(e.getBlock())) e.setCancelled(true); }
    private boolean ours(Block b) { return lift != null && lift.shaft(b) || lifts.at(b) != null; }
    /** Its own blocks: not what somebody else has in the shaft, that has to go. */
    private boolean part(Block b) { return b.getType() == Material.BARRIER && lifts.at(b) != null; }

    @EventHandler(ignoreCancelled = true) public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        if (part(b)) { e.setCancelled(true); e.getPlayer().sendActionBar(Component.text("Shift and right-click a door, or right-click the motor, to take it down", NamedTextColor.RED)); return; }
        // What was in the way is gone: perhaps the cabin can come now.
        Lift l = lifts.at(b);
        if (l != null && !l.ready) getServer().getScheduler().runTask(this, () -> { if (lifts.all.contains(l) && !l.ready && l.complete()) { lifts.save(); yes(e.getPlayer(), "The lift is ready"); } });
    }
    @EventHandler(ignoreCancelled = true) public void onBang(EntityExplodeEvent e) { e.blockList().removeIf(this::part); }
    @EventHandler(ignoreCancelled = true) public void onBang(BlockExplodeEvent e) { e.blockList().removeIf(this::part); }
    @EventHandler(ignoreCancelled = true) public void onPush(BlockPistonExtendEvent e) { if (push(e.getBlock().getRelative(e.getDirection()), e.getBlocks(), e.getDirection())) e.setCancelled(true); }
    @EventHandler(ignoreCancelled = true) public void onPull(BlockPistonRetractEvent e) { if (push(null, e.getBlocks(), e.getDirection())) e.setCancelled(true); }
    private boolean push(Block head, List<Block> all, org.bukkit.block.BlockFace to) {
        if (head != null && ours(head)) return true;
        for (Block b : all) if (part(b) || ours(b.getRelative(to))) return true;
        return false;
    }
    /** Water and lava stay out. */
    @EventHandler(ignoreCancelled = true) public void onFlow(BlockFromToEvent e) { if (ours(e.getToBlock())) e.setCancelled(true); }
    /** Sand that falls in, and whoever carries blocks around. */
    @EventHandler(ignoreCancelled = true) public void onChange(EntityChangeBlockEvent e) { if (e.getTo() == Material.AIR ? part(e.getBlock()) : ours(e.getBlock())) e.setCancelled(true); }

    /** Its land was away and is here again. Things of a lift that is not ours are left over. */
    @EventHandler public void onLoad(EntitiesLoadEvent e) {
        tidy(e.getEntities());
        int cx = e.getChunk().getX(), cz = e.getChunk().getZ();
        List<Cabin> some = new ArrayList<>(lifts.in(e.getWorld(), cx, cz));
        if (lift != null && e.getWorld() == lift.world && cx == lift.x >> 4 && cz == lift.z >> 4) some.add(lift);
        if (!some.isEmpty()) getServer().getScheduler().runTask(this, () -> { for (Cabin c : some) if (c == lift || lifts.all.contains(c)) c.show(); });
    }
    @EventHandler public void onWorld(WorldLoadEvent e) { lifts.world(e.getWorld()); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onWorldGone(WorldUnloadEvent e) { lifts.gone(e.getWorld()); }
    private void tidy(Collection<? extends Entity> all) { for (Entity e : all) if (!(e instanceof Player) && e.getPersistentDataContainer().has(Parts.PART, PersistentDataType.BYTE) && (lift == null || !lift.owns(e)) && lifts.all.stream().noneMatch(l -> l.owns(e))) e.remove(); }

    // ---- the riders

    private Cabin cabin(Player p) { for (Cabin c : busy) if (c.riders.containsKey(p.getUniqueId())) return c; return null; }
    private Rider rider(Player p) { Cabin c = cabin(p); return c == null ? null : c.riders.get(p.getUniqueId()); }
    /** In or at a cabin or a shaft. */
    private boolean at(Player p) { Location l = p.getLocation(); return lift != null && lift.near(l) || lifts.all.stream().anyMatch(o -> o.ready && o.near(l, 2.5)); }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true) public void onHurt(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || e.getCause() != EntityDamageEvent.DamageCause.FALL && e.getCause() != EntityDamageEvent.DamageCause.SUFFOCATION) return;
        Integer until = soft.get(p.getUniqueId());
        if (until != null && Bukkit.getCurrentTick() > until) { soft.remove(p.getUniqueId()); until = null; }
        // Falling into the open shaft or off the cabin does not hurt either.
        if (until != null || rider(p) != null || e.getCause() == EntityDamageEvent.DamageCause.FALL && at(p)) e.setCancelled(true);
    }

    /** Shift does not work while it drives. Dying, leaving the game and other teleports do. */
    @EventHandler(ignoreCancelled = true) public void onLeave(EntityDismountEvent e) {
        if (!(e.getEntity() instanceof Player p) || moved.contains(p.getUniqueId())) return;
        Rider r = rider(p);
        if (r == null || r.seat == null || !r.seat.equals(e.getDismounted())) return;
        if (e.isCancellable() && p.isOnline() && !p.isDead() && (p.getCurrentInput().isSneak() || p.isSneaking())) { e.setCancelled(true); p.sendActionBar(Component.text("Wait until the lift has stopped", NamedTextColor.RED)); }
    }
    private void release(Player p) { Cabin c = cabin(p); if (c != null) c.release(c.riders.get(p.getUniqueId())); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onTeleport(PlayerTeleportEvent e) { if (!moved.contains(e.getPlayer().getUniqueId())) release(e.getPlayer()); }
    @EventHandler public void onDeath(PlayerDeathEvent e) { release(e.getEntity()); }
    @EventHandler(priority = EventPriority.LOWEST) public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        if (lift != null) lift.quit(p);
        for (Lift l : lifts.all) if (l.world == p.getWorld()) l.quit(p);
        soft.remove(p.getUniqueId());
        poor.remove(p.getUniqueId());
    }
    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Location l = p.getLocation();
        if (p.getGameMode() == GameMode.SPECTATOR) return;
        // After a crash they can be anywhere in the shaft, and the cabin somewhere else.
        for (Lift o : lifts.all) if (o.world == l.getWorld() && o.inTrouble(p)) { o.down(p); return; }
        for (String s : old) {
            String[] a = s.split(" ");
            // The name of a world may have spaces in it.
            int n = a.length - 4;
            if (n < 1 || !String.join(" ", Arrays.copyOf(a, n)).equals(l.getWorld().getName())) continue;
            TestLift was;
            try { was = new TestLift(this, l.getWorld(), Integer.parseInt(a[n]), Integer.parseInt(a[n + 1]), Integer.parseInt(a[n + 2]), Integer.parseInt(a[n + 3])); } catch (NumberFormatException x) { continue; }
            if (was.hangs(l)) { was.down(p); return; }
        }
    }

    @EventHandler(ignoreCancelled = true) public void onFly(PlayerToggleFlightEvent e) { if (e.isFlying() && rider(e.getPlayer()) != null) e.setCancelled(true); }
    @EventHandler(ignoreCancelled = true) public void onGlide(EntityToggleGlideEvent e) { if (e.isGliding() && e.getEntity() instanceof Player p && rider(p) != null) e.setCancelled(true); }
    /** The riders float, and the floor of the standing cabin is no block. The server must not take that for flying. */
    @EventHandler(ignoreCancelled = true) public void onKick(PlayerKickEvent e) { if (e.getCause() == PlayerKickEvent.Cause.FLYING_PLAYER && (rider(e.getPlayer()) != null || at(e.getPlayer()))) e.setCancelled(true); }
    /** For the server the cabin is always a little ahead of the players. It must not pull them back because of that. */
    @EventHandler public void onFail(PlayerFailMoveEvent e) { if (e.getFailReason() != PlayerFailMoveEvent.FailReason.MOVED_INTO_UNLOADED_CHUNK && rider(e.getPlayer()) != null) { e.setAllowed(true); e.setLogWarning(false); } }
}
