package smp.defender.lift;

/** The electricity of one lift. Without DefenderPower there is none. */
interface Current {
    /** @return was there enough? */
    boolean take(double much);
    void leave();
}
