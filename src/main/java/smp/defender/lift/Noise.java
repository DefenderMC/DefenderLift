package smp.defender.lift;

import org.bukkit.*;
import org.bukkit.entity.*;

/** The sounds. All of them are in the game already, and quiet. The server only sends a sound of this loudness to players within 16 blocks. */
final class Noise {
    /** The motor is played again after so many ticks, like the game does it with its beacons. */
    static final int AGAIN = 80;
    /** Nothing else uses this kind, so when we stop the motor nobody's beacon stops. */
    private static final SoundCategory KIND = SoundCategory.NEUTRAL;
    private Noise() {}

    /** It drives along with the cabin. */
    static void hum(Entity cabin) { cabin.getWorld().playSound(cabin, Sound.BLOCK_BEACON_AMBIENT, KIND, 0.4f, 0.7f); }
    static void quiet(Cabin c) { for (Player p : c.world.getPlayers()) if (c.near(p.getLocation(), 24)) p.stopSound(Sound.BLOCK_BEACON_AMBIENT, KIND); }
    static void door(Location at, boolean open) { at.getWorld().playSound(at, open ? Sound.BLOCK_COPPER_DOOR_OPEN : Sound.BLOCK_COPPER_DOOR_CLOSE, KIND, 0.35f, 1.3f); }
    static void click(Location at, boolean good) { at.getWorld().playSound(at, Sound.BLOCK_STONE_BUTTON_CLICK_ON, KIND, 0.4f, good ? 1.2f : 0.6f); }
    static void ding(Location at) { at.getWorld().playSound(at, Sound.BLOCK_NOTE_BLOCK_BELL, KIND, 0.45f, 1.05f); }
}
