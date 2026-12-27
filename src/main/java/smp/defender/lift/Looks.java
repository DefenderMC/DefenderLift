package smp.defender.lift;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** The models of the texture pack and where they stand. They are made by pack/make_lift.py, which has the same places. All are drawn at half their size, so they are shown twice as big. */
final class Looks {
    /** How the lift looks. It is in lifts.yml too, so old hotel and mine cage can come later: add a name here and its models to the pack. */
    static final String GLASS = "glass";
    static final Set<String> STYLES = Set.of(GLASS);
    /** A style of a newer version looks like glass here, but its name is not forgotten. */
    static String style(String name) { return STYLES.contains(name) ? name : GLASS; }

    /** The panel in its corner, seen from the middle of the floor. */
    static final double PANEL_X = -1.3, PANEL_Y = 0.55, PANEL_Z = -0.97;
    /** Where the cables begin on the roof, and where they end in the motor. */
    static final double ROOF = 2.9, WHEELS = 0.5;
    private static final float SIZE = 2;
    /** The same light for everything that drives, as in the trains: 9 as from a lamp, 7 as from the sky. Without it the cabin is nearly black at night and with shaders. */
    private static final Display.Brightness ON = new Display.Brightness(9, 7), DARK = new Display.Brightness(5, 5);
    /** Once around: south, east, north, west, as numbers of Cabin.SIDES. */
    private static final int[] ROUND = {2, 0, 3, 1};
    private Looks() {}

    /** Which cabin this is, with doors on these sides, and which side its front looks to. There are only 6 different ones, all others are turned. */
    record Body(int kind, int front) {}
    static Body body(Collection<Integer> doors) {
        Body best = null;
        for (int i = 0; i < 4; i++) {
            int kind = 0;
            for (int k = 0; k < 4; k++) if (doors.contains(ROUND[(i + k) % 4])) kind |= 1 << k;
            if (best == null || kind < best.kind) best = new Body(kind, ROUND[i]);
        }
        return best;
    }

    static ItemStack item(String model) {
        ItemStack i = new ItemStack(Material.PAPER);
        i.editMeta(m -> m.setItemModel(new NamespacedKey("stalin", "lift_" + model)));
        return i;
    }
    /** The front of the model looks to that side. */
    static Quaternionf turn(int side) { return new Quaternionf().rotationY((float) Math.atan2(Cabin.SIDES[side][0], Cabin.SIDES[side][1])); }

    /** @param wide the box it fills, so the players' games leave it out when nobody looks there. 0: always drawn */
    static ItemDisplay show(Location at, String model, int side, Vector3f move, float wide, float high, float range) {
        return Parts.spawn(at, ItemDisplay.class, d -> {
            d.setItemStack(item(model));
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            d.setTransformation(new Transformation(move, turn(side), new Vector3f(SIZE), new Quaternionf()));
            d.setDisplayWidth(wide);
            d.setDisplayHeight(high);
            d.setViewRange(range);
        });
    }
    static void turned(ItemDisplay d, int side) { d.setTransformation(new Transformation(new Vector3f(), turn(side), new Vector3f(SIZE), new Quaternionf())); }
    static void light(Display d, boolean on) { d.setBrightness(on ? ON : DARK); }

    /** Where half of a sliding door is, seen from the middle of the shaft: k is -1 or 1. Open, it is behind the glass beside the way. */
    static Vector3f leaf(int side, double out, int k, boolean open) {
        double along = k * (open ? 0.73 : 0.25);
        return new Vector3f((float) (out * Cabin.SIDES[side][0] + along * Cabin.SIDES[side][1]), 0, (float) (out * Cabin.SIDES[side][1] + along * Cabin.SIDES[side][0]));
    }
    /** The players' own games do the movement. */
    static void glide(Display d, Vector3f to, Vector3f size, int ticks) {
        Transformation t = d.getTransformation();
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(new Transformation(to, t.getLeftRotation(), size, t.getRightRotation()));
    }
    static void slide(ItemDisplay d, Vector3f to) { glide(d, to, new Vector3f(SIZE), Door.SLIDE); }
}
