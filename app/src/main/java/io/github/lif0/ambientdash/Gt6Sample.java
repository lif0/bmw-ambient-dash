package io.github.lif0.ambientdash;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only trust a fresh dashboard feed and the interval between our CAN1 start and stop. */
final class Gt6Sample {
    static final long INTERVAL = 30000;
    private static final Pattern SERIAL = Pattern.compile(
        "^\\s*([0-9]+\\.[0-9]+)\\s+.*?SerialPortData:\\s+(sendData|receiveData):\\s+(.*)$");
    private final Gt6CanStream stream = new Gt6CanStream();
    private final Gt6Speed speed = new Gt6Speed();
    private boolean trial;
    private int dashSpeed;
    private long dashAt = -1;
    private long gaugeAt = -1, rawAt = -1, sampleAt = -1;
    private boolean armed, active, stopped, failed;
    private Gt6CanStream.Snapshot latest;
    private Integer doors, distance, millivolts;
    private long doorsAt = -1, distanceAt = -1, voltageAt = -1;

    static final class Reading {
        final Integer oilC, coolantC, doorMask, distanceKm, batteryMv;
        final Double liveSpeed;

        private Reading(Gt6Sample data, long now) {
            Gt6CanStream.Snapshot temp = data.snapshot(now);
            oilC = temp == null ? null : temp.oilC;
            coolantC = temp == null ? null : temp.coolantC;
            doorMask = fresh(now, data.doorsAt, 60000) ? data.doors : null;
            distanceKm = fresh(now, data.distanceAt, 1800000) ? data.distance : null;
            batteryMv = fresh(now, data.voltageAt, INTERVAL + 5000) ? data.millivolts : null;
            liveSpeed = data.trial && data.active ? data.speed.value(now, data.dashSpeed, now - data.dashAt) : null;
        }

        private static boolean fresh(long now, long at, long timeout) {
            return at >= 0 && now >= at && now - at < timeout;
        }
    }

    synchronized Reading read(long now) {
        return failed ? null : new Reading(this, now);
    }

    synchronized boolean ready(long now) {
        return !failed && !armed && !active && gaugeAt >= 0 && now - gaugeAt < 2500
                && (rawAt < 0 || now - rawAt > 3000);
    }

    synchronized boolean arm(long now) {
        if (!ready(now)) return false;
        armed = true;
        stopped = false;
        return true;
    }

    synchronized boolean failed() { return failed; }

    synchronized boolean armTrial(long now) {
        if (!arm(now)) return false;
        trial = true;
        return true;
    }

    synchronized boolean trialHealthy(long now) {
        return active && trial && !failed && now - dashAt < 2000 &&
                now - sampleAt < 1000 && sampleAt >= 0 && speed.receiving(now);
    }

    synchronized boolean completed(long now) {
        return !failed && stopped && sampleAt >= 0 && now - sampleAt < 6000
                && gaugeAt >= 0 && now - gaugeAt < 3000;
    }

    synchronized Gt6CanStream.Snapshot snapshot(long now) {
        return !failed && now >= sampleAt && now - sampleAt < INTERVAL + 5000 ? latest : null;
    }

    synchronized void close() {
        stream.stop();
        speed.clear();
        trial = false;
        latest = null;
        doors = distance = millivolts = null;
        failed = true;
    }

    synchronized void line(String line, long wallMs, long now) {
        if (failed || line.length() > 320) return;
        Matcher m = SERIAL.matcher(line);
        if (!m.matches()) return;
        long age = wallMs - Math.round(Double.parseDouble(m.group(1)) * 1000);
        if (age < -500 || age > 2000) return;
        byte[] b = Gt6CanStream.parse(m.group(3));
        if (!Gt6CanStream.validPacket(b)) return;
        if ("sendData".equals(m.group(2))) {
            if (b.length != 8 || b[2] != 0x70 || b[4] != 0x0f) return;
            if (b[5] == 0 && b[6] == 0) {
                if (active) stopped = true;
                active = armed = false;
                speed.clear();
                trial = false;
                stream.stop();
            } else if (armed && !active && b[5] == 1 && b[6] == 1) {
                stream.start();
                active = true;
            } else close();
            return;
        }
        if (Gt6CanStream.accOff(b)) { close(); return; }
        if ((b[2] & 255) != 0xa1) return;
        long observed = now - Math.max(0, age);
        if (b[4] == 0x19 && b.length == 24) {
            gaugeAt = now;
            dashAt = observed;
            dashSpeed = ((b[11] & 255) << 8) | (b[12] & 255);
        }
        // EventService.onCmdKSW0x00_0xA1_0x12Event, independent of the CAN mirror.
        if (b[4] == 0x12 && b.length == 7) {
            doors = (b[5] & 3) == 0 ? b[5] & 255 : null;
            doorsAt = now;
        }
        int id = Gt6CanStream.frameId(b);
        if (id < 0) return;
        rawAt = now;
        if (!active) return;
        if (stream.accept(b, now) == Gt6CanStream.TEMPERATURES) {
            latest = stream.snapshot(now);
            sampleAt = now;
        }
        if (b[11] != 8) return;
        int low = (b[12] & 255) | ((b[13] & 255) << 8);
        if (id == 0x1a0 && trial) {
            speed.vehicle(low, observed);
        } else if (id == 0x330) {
            int km = low | ((b[14] & 255) << 16);
            distance = km > 0 && km < 1000000 ? km : null;
            distanceAt = now;
        } else if (id == 0x3b4) {
            int mv = (low & 0xfff) * 15;
            millivolts = mv >= 6000 && mv <= 18000 ? mv : null;
            voltageAt = now;
        } else if (id == 0xce && trial) {
            int[] values = new int[4];
            for (int i = 0; i < 4; i++) {
                int p = 12 + i * 2;
                values[i] = (b[p] & 255) | ((b[p + 1] & 255) << 8);
                if (values[i] > 5000) { speed.clear(); return; }
            }
            speed.wheels(values, observed);
        }
    }
}
