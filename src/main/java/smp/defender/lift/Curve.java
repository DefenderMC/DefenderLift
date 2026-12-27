package smp.defender.lift;

/** How the cabin drives from one floor to the other: a soft start, an even speed, a soft stop. Blocks and ticks. */
final class Curve {
    /** The strongest pull at the start and the stop: 4 blocks per second, each second. */
    static final double PULL = 4.0 / 400;
    /** A start is never shorter than this. */
    private static final double SHORTEST = 8;
    /** How far, with a minus for down. The fastest it gets, and how long the start and the stop take. */
    final double way, top, ramp;
    private final double far, all;
    /** After so many ticks it is there. */
    final int ticks;

    /** @param speed blocks per second. A short way does not reach it. */
    Curve(double way, double speed) {
        this.way = way;
        far = Math.abs(way);
        double v = speed / 20, t = Math.max(SHORTEST, v * Math.PI / (2 * PULL));
        if (v * t > far) {
            v = Math.sqrt(2 * PULL * far / Math.PI);
            t = v * Math.PI / (2 * PULL);
            if (t < SHORTEST) { t = SHORTEST; v = far / t; }
        }
        top = v;
        ramp = t;
        all = 2 * t + (far - v * t) / v;
        ticks = (int) Math.ceil(all - 1e-9);
    }

    /** The shortest way that can still be made of this ride after so many ticks, without anybody feeling a jerk. It may be longer than the ride itself. */
    double least(double tick) { return at(Math.max(tick + 3, ramp)) * Math.signum(way) + top * ramp / 2 + 1e-6; }
    /** The same ride so far, but with another end. Null when it is too late for that, or when it was a short way that never gets to the full speed. */
    Curve ending(double way, double speed, double tick) {
        if (way * this.way <= 0 || tick + 3 > all - ramp || Math.abs(way) < least(tick)) return null;
        Curve c = new Curve(way, speed);
        return Math.abs(c.top - top) < 1e-12 && Math.abs(c.ramp - ramp) < 1e-12 ? c : null;
    }

    /** How far it is from where it started, after so many ticks. */
    double at(double tick) {
        if (tick <= 0) return 0;
        if (tick >= all || tick >= ticks) return way;
        double d = tick <= all / 2 ? begin(tick) : far - begin(all - tick);
        return Math.copySign(Math.clamp(d, 0, far), way);
    }

    private double begin(double t) { return t < ramp ? top / 2 * (t - ramp / Math.PI * Math.sin(Math.PI * t / ramp)) : top * ramp / 2 + top * (t - ramp); }
}
