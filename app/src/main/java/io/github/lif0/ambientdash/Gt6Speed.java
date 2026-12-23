package io.github.lif0.ambientdash;

/** Validate a new DSC speed against the four wheels and the normal instrument feed.
 * The 35 s status cache must never supply speed to the speedometer. */
final class Gt6Speed {
    static final double WHEEL_SCALE = 0.0643699;
    static final long LIMIT_MS = 45000, LEASE_MS = 1600;
    private long wheelAt = -1, dscAt = -1;
    private double mean;
    private int dsc;

    void wheels(int[] ticks, long now) {
        wheelAt = -1;
        if (ticks == null || ticks.length != 4) return;
        int sum = 0, min = Integer.MAX_VALUE, max = 0;
        for (int value : ticks) {
            if (value < 0 || value > 5000) return;
            sum += value;
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        mean = sum * WHEEL_SCALE / 4;
        if ((max - min) * WHEEL_SCALE <= Math.max(4, mean * .12)) wheelAt = now;
    }

    void vehicle(int word, long now) {
        dsc = word & 0xfff;
        dscAt = dsc < 0x800 ? now : -1;
    }

    void clear() { wheelAt = dscAt = -1; }

    Double value(long now, int gt6, long gt6Age) {
        if (gt6Age < 0 || gt6Age > 1200 || gt6 <= 0 || gt6 > 300 ||
                wheelAt < 0 || dscAt < 0 || now < wheelAt || now < dscAt ||
                now - wheelAt > 250 || now - dscAt > 250 || Math.abs(wheelAt - dscAt) > 80) {
            return null;
        }
        double speed = dsc * .103;
        if (speed <= 0 || Math.abs(speed - mean) > Math.max(1.5, speed * .04)
                || Math.abs(speed - gt6) > Math.max(3, gt6 * .08)) return null;
        return speed;
    }

    boolean receiving(long now) {
        return wheelAt >= 0 && dscAt >= 0 && now - wheelAt < 700 && now - dscAt < 700;
    }

    static boolean leased(long start, long last, long now) {
        return start <= last && last <= now && now - last < LEASE_MS && now - start < LIMIT_MS + LEASE_MS;
    }
}
