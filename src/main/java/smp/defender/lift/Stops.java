package smp.defender.lift;

import java.util.TreeSet;

/**
 * The floors that somebody pressed, and in which order the lift goes there: on in the same direction as long as somebody waits there, then back.
 * So it does not drive to and fro, and nobody waits forever. Only maths, a floor is its height.
 */
final class Stops {
    private final TreeSet<Integer> all = new TreeSet<>();
    private boolean up = true;

    void add(int floor) { all.add(floor); }
    /** Served, or the floor is gone. */
    void remove(int floor) { all.remove(floor); }
    void clear() { all.clear(); }
    boolean isEmpty() { return all.isEmpty(); }
    boolean has(int floor) { return all.contains(floor); }

    /** Where to from here? Null when nobody waits. */
    Integer next(int here) {
        if (all.isEmpty()) return null;
        if (all.contains(here)) return here;
        Integer on = up ? all.higher(here) : all.lower(here);
        if (on != null) return on;
        up = !up;
        return up ? all.higher(here) : all.lower(here);
    }
}
