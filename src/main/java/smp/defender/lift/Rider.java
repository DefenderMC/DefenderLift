package smp.defender.lift;

import java.util.List;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.*;
import org.bukkit.entity.*;

/** Somebody in the driving cabin: standing (servo) or held (seat). */
final class Rider {
    private static final NamespacedKey PULL = new NamespacedKey("defenderlift", "pull"), JUMP = new NamespacedKey("defenderlift", "jump");
    final Player player;
    /** Null while held. */
    Servo servo;
    /** Null while standing. */
    ItemDisplay seat;
    /** How often they were put back on the floor, and for how many ticks they are too far away. */
    int back, far;
    private double sent = Double.NaN;

    Rider(Player player) { this.player = player; }

    /** The gravity in their own game. The server never saves it, so nobody can keep it after a crash. */
    void gravity(double g) {
        if (Math.abs(g - sent) < 1e-6) return;
        AttributeInstance a = player.getAttribute(Attribute.GRAVITY);
        if (a == null) return;
        if (Double.isNaN(sent)) {
            AttributeInstance jump = player.getAttribute(Attribute.JUMP_STRENGTH);
            if (jump != null) { jump.removeModifier(JUMP); jump.addTransientModifier(new AttributeModifier(JUMP, -1, AttributeModifier.Operation.MULTIPLY_SCALAR_1)); }
        }
        sent = g;
        a.removeModifier(PULL);
        a.addTransientModifier(new AttributeModifier(PULL, g - a.getBaseValue(), AttributeModifier.Operation.ADD_NUMBER));
        // The server sends a player's attributes only every second tick, unless something that everybody sees has changed. One of 140 steps to being frozen is
        // nothing that anybody can see, the server takes it away again in the same tick, and it makes the gravity go out at once.
        player.setFreezeTicks(1);
    }

    void free() { free(player); sent = Double.NaN; }
    /** Everything as always again. */
    static void free(Player p) {
        for (AttributeInstance a : new AttributeInstance[]{p.getAttribute(Attribute.GRAVITY), p.getAttribute(Attribute.JUMP_STRENGTH)}) if (a != null) for (NamespacedKey k : List.of(PULL, JUMP)) a.removeModifier(k);
    }
}
