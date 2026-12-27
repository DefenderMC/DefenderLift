package smp.defender.lift;

/**
 * Keeps one standing player on the moving floor.
 *
 * Only the player's own game can move them without shaking. Moving them from the server every tick is what shakes: the game jumps to each new place,
 * and until it has answered (one ping) the server ignores where they walk. A solid floor that rises does not help either: the game lets players sink through it.
 * But the game adds their gravity to their speed in every tick, and the server may change that gravity. So the server sends exactly the gravity that gives
 * the speed of the floor. The player floats just above it, their own game does the movement, and walking is left alone.
 * On the even part of the way the gravity does not change, so nothing is sent and a bad connection can't disturb it.
 *
 * What the game does with the height in each tick (LivingEntity in 26.3): height += speed; speed = (speed - gravity) * 0.98. A speed under 0.003 counts as 0.
 */
final class Servo {
    /** So far above the floor. */
    static final double HOVER = 0.05;
    private static final double DRAG = 0.98, STILL = 0.003;
    private static final int KEEP = 128;
    /** For the last ticks: the floor as the player sees it, the speed we gave them, and the height they told us. */
    private final double[] floor = new double[KEEP], speeds = new double[KEEP], heights = new double[KEEP];
    /** How many ticks it takes until we see what the player's game did with something we sent. */
    double lag;
    private boolean sure;
    /** Ticks since the start, or since the player was put on the floor. Before from nothing is known. */
    private int now = -1, from, check, good, quiet, moving = -1;
    private double speed, slow;
    /** How far they are above the right height, as far as we know. */
    double off;
    /** The biggest off that counts, for the report. */
    double worst;

    Servo(int ping) { lag = Math.clamp((int) Math.ceil(ping / 50.0) + 1, 1, 24); }

    /** The player was put exactly on the floor and has this speed. */
    void reset(double speed) { this.speed = speed; from = now + 1; good = quiet = 0; off = slow = 0; check = 0; }

    private static double real(double v) { return Math.abs(v) < STILL ? 0 : v; }
    private static int i(int t) { return Math.floorMod(t, KEEP); }

    /**
     * One tick.
     * @param seen the floor as the player sees it now
     * @param next and one tick later
     * @param height where the player is, as far as the server knows
     * @return the gravity for the player from now on
     */
    double tick(double seen, double next, double height) {
        now++;
        floor[i(now)] = seen;
        heights[i(now)] = height;
        if (moving < 0 && next != seen) moving = now;
        double want = next - seen;
        int then = now - (int) Math.ceil(lag);
        if (then >= from) {
            double rate = then > from ? Math.abs(floor[i(then)] - floor[i(then - 1)]) : 0;
            boolean stands = rate == 0 && next == seen;
            off = height - floorAt(now - lag) - HOVER;
            // While it moves, what the player tells comes unevenly. Only what stays wrong is an error, and the sums alone are nearly right: following every small thing would shake.
            slow = stands ? off : slow + (off - slow) / 12;
            double free = stands ? 0.02 : 0.05 + rate * (sure ? 0.3 : 2), much = Math.abs(slow);
            // Before the start nothing is corrected: every small push would still be there when it drives.
            if (much > free && moving >= 0) want -= Math.copySign(stands ? Math.clamp(0.07 * (much - 0.01), 0.008, 0.08) : Math.min(0.03 * (much - free), 0.08), slow);
            quiet = stands && Math.abs(off) < 0.1 && Math.abs(height - heights[i(now - 1)]) < 0.0015 ? quiet + 1 : 0;
            // Sinking is fine as long as they are still above the floor when it is solid for them: one way there, and the way back that we see it late.
            double sinks = Math.min(0, Math.min(height - heights[i(now - 1)], speeds[i(now - 1)]));
            good = stands && off < 0.45 && off + HOVER + sinks * (lag + Cabin.RAISE + 1) > 0.015 ? good + 1 : 0;
            worst = Math.max(worst, Math.max(0, Math.abs(slow) - rate));
            // The soft start is over for them too.
            if (!sure && moving >= 0 && then > moving + 6 && rate - Math.abs(floor[i(then - 1)] - floor[i(then - 2)]) < 2e-4) measure();
            // Something else gave them another speed: a hit, or a jump at the wrong moment.
            int n = stands ? 3 : 8;
            if (then - n - 1 >= from && now >= check && moving >= 0) {
                double wrong = height - heights[i(now - n)], given = 0;
                for (int k = 1; k <= n; k++) given += speeds[i(then - k)];
                wrong = (wrong - given) / n;
                if (Math.abs(wrong) > (stands ? 0.0015 + 0.3 * Math.abs(given / n) : 0.015 + 0.35 * Math.abs(given / n))) { speed += wrong * Math.pow(DRAG, lag + 1); check = now + (int) lag + n + 2; }
            }
        }
        double v = real(speed), gravity = Math.clamp(v - want / DRAG, -1, 1);
        speed = (v - gravity) * DRAG;
        speeds[i(now)] = real(speed);
        return gravity;
    }

    /** The floor as the player saw it then, also between two ticks. */
    private double floorAt(double t) {
        int a = (int) Math.floor(t);
        double part = t - a;
        return part == 0 ? floor[i(a)] : floor[i(a)] * (1 - part) + floor[i(a + 1)] * part;
    }

    /** The soft start looks different for every lag, so it tells the right one. */
    private void measure() {
        sure = true;
        if (from > moving || now - moving > KEEP - 30) return;
        double least = Double.MAX_VALUE, best = lag;
        for (double k = 1; k <= 24; k += 0.25) {
            // Being too high all the time, or a small kick at the start that fades away, is no lag. So the best line through those is taken off first.
            double n = now - moving + 1, all = 0, squares = 0, x = 0, xx = 0, both = 0;
            for (int t = moving; t <= now; t++) {
                double d = heights[i(t)] - floorAt(Math.max(t - k, from)), kick = 1 - Math.pow(DRAG, t - moving);
                all += d; squares += d * d; x += kick; xx += kick * kick; both += kick * d;
            }
            double wide = xx - x * x / n, along = both - x * all / n, sum = squares - all * all / n - along * along / wide + 0.005 * (k - lag) * (k - lag);
            if (sum < least) { least = sum; best = k; }
        }
        lag = best;
        slow = 0;
    }

    /** They float without moving, so the cabin can start. */
    boolean ready() { return quiet >= 4; }
    /** For some ticks they are close above a floor that stands, and not sinking. They can stand on it as soon as it is solid. */
    boolean calm() { return good >= 2; }
    /** So far away that sliding back would take too long. */
    boolean lost() { int then = now - (int) Math.ceil(lag); return then > from && Math.abs(off) > 1 + 4 * Math.abs(floor[i(then)] - floor[i(then - 1)]); }
}
