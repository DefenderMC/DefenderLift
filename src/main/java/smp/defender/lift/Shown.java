package smp.defender.lift;

/**
 * Where the players see the cabin. Their games do not jump to a new height, they slide there over SMOOTH ticks, so the cabin they see is a little behind.
 * This does the same sums as the game (LinearInterpolationHandler in 26.3). Only the steps under 3 millimetres, which the server does not send, are left in,
 * because leaving them out would give the riders a kick at the start.
 */
final class Shown {
    static final int SMOOTH = 2;
    double at;
    private double sent;
    private int steps;

    Shown(double at) { this.at = sent = at; }

    /** The next tick, in which the server puts the cabin there. */
    double step(double to) {
        if (to != sent) { sent = to; steps = SMOOTH; }
        if (steps > 0) { at += (sent - at) / steps; steps--; }
        return at;
    }

    /** What step would give. */
    double peek(double to) { Shown s = new Shown(at); s.sent = sent; s.steps = steps; return s.step(to); }
}
