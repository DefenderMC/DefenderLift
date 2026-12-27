package smp.defender.lift;

import java.util.function.Consumer;
import io.papermc.paper.entity.TeleportFlag;
import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.entity.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** The things of the lift that stand in the world. None is a block and none is ever saved, so after a crash nothing is left over. */
final class Parts {
    static final NamespacedKey PART = new NamespacedKey("defenderlift", "part");
    private Parts() {}

    static <T extends Entity> T spawn(Location at, Class<T> type, Consumer<T> more) {
        return at.getWorld().spawn(at, type, e -> {
            e.setPersistent(false);
            e.getPersistentDataContainer().set(PART, PersistentDataType.BYTE, (byte) 1);
            if (e instanceof Display d) d.setTeleportDuration(Shown.SMOOTH);
            more.accept(e);
        });
    }

    /** Words that look to one side, on something that carries them. The place is their middle at the bottom. */
    static TextDisplay words(Location at, int side, Vector3f move, float size) {
        return spawn(at, TextDisplay.class, d -> {
            d.setTransformation(new Transformation(move, Looks.turn(side), new Vector3f(size), new Quaternionf()));
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            d.setBrightness(new Display.Brightness(15, 15));
            d.setLineWidth(1000);
            d.setViewRange(0.4f);
        });
    }

    static void move(Entity e, Location to) { e.teleport(to, TeleportFlag.EntityState.RETAIN_PASSENGERS); }

    /**
     * An invisible box of 3 x 3 x 3 blocks that players can't walk through and can stand on. The only such thing in the game that is no block is a shulker.
     * It sits on an empty display, because a shulker alone jumps from block to block and does not slide.
     */
    static final class Box {
        private final ItemDisplay under;
        private final Shulker box;
        /** @param at the middle of its bottom */
        Box(Location at) {
            under = spawn(at, ItemDisplay.class, d -> {});
            box = spawn(at, Shulker.class, s -> {
                s.setAI(false);
                s.setInvisible(true);
                s.setInvulnerable(true);
                s.setSilent(true);
                s.setRemoveWhenFarAway(false);
                AttributeInstance size = s.getAttribute(Attribute.SCALE);
                if (size != null) size.setBaseValue(3);
            });
            under.addPassenger(box);
        }
        void move(Location to) { Parts.move(under, to); }
        /** How high one stands on it. */
        void top(double h) { Location l = under.getLocation(); if (Math.abs(l.getY() + 3 - h) < 1e-9) return; l.setY(h - 3); Parts.move(under, l); }
        void remove() { box.remove(); under.remove(); }
        boolean owns(Entity e) { return e.equals(box) || e.equals(under); }
        Shulker box() { return box; }
        boolean there() { return box.isValid() && under.isValid(); }
    }
}
