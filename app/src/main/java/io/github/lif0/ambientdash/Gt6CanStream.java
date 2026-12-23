package io.github.lif0.ambientdash;

/**
 * In-memory decoder for complete GT6 CAN1 receive packets.
 * The caller owns the buffer and supplies monotonic elapsed milliseconds.
 * E90 scaling is provisional on E71. No device, logging or storage dependencies.
 */
final class Gt6CanStream {
    static final int TEMPERATURES = 0x1d0, LEVEL = 0x381;
    // 0x1D0 appeared around 10 Hz. 0x381 appeared only once per short session.
    private static final long TEMP_TIMEOUT_MS = 2000, LEVEL_TIMEOUT_MS = 15000;

    static final class Snapshot {
        final Integer coolantC, oilC, levelCode;

        private Snapshot(Integer coolantC, Integer oilC, Integer levelCode) {
            this.coolantC = coolantC;
            this.oilC = oilC;
            this.levelCode = levelCode;
        }
    }

    private boolean active;
    private Integer coolantC, oilC, levelCode;
    private long temperatureAt = -1, levelAt = -1;

    synchronized void start() {
        active = true;
    }

    synchronized void stop() {
        active = false;
        coolantC = oilC = levelCode = null;
        temperatureAt = levelAt = -1;
    }

    static byte[] parse(String body) {
        String s = body.trim();
        if (s.length() > 119 || (s.length() + 1) % 5 != 0) return null;
        byte[] b = new byte[(s.length() + 1) / 5];
        for (int i = 0; i < b.length; i++) {
            int p = i * 5;
            if (!s.startsWith("0x", p) || (p > 0 && s.charAt(p - 1) != ' ')) return null;
            int hi = Character.digit(s.charAt(p + 2), 16), lo = Character.digit(s.charAt(p + 3), 16);
            if (hi < 0 || lo < 0) return null;
            b[i] = (byte)(hi * 16 + lo);
        }
        return b;
    }

    static boolean accOff(byte[] packet) {
        return packet != null && packet.length == 7 && packet[2] == 0x11
                && packet[4] == 5 && packet[5] == 0 && validPacket(packet);
    }

    static boolean validPacket(byte[] b) {
        if (b == null || b.length < 6 || (b[0] & 255) != 0xf2 || b[1] != 0
                || (b[3] & 255) != b.length - 5) return false;
        int sum = 0;
        for (int i = 1; i < b.length; i++) sum += b[i] & 255;
        return (sum & 255) == 255;
    }

    // F2 00 A1 length 1D id[4] RTR IDE DLC data[DLC] checksum
    static int frameId(byte[] b) {
        if (b == null || b.length < 13 || b.length > 21 || !validPacket(b)
                || (b[2] & 255) != 0xa1 || b[4] != 0x1d
                || b[5] != 0 || b[6] != 0 || (b[7] & 255) > 7 || b[9] != 0
                || b[10] != 0 || b[11] != b.length - 13) return -1;
        return (b[7] << 8) | (b[8] & 255);
    }

    private static Integer temperature(byte value) {
        int raw = value & 255;
        return raw >= 254 ? null : raw - 48;
    }

    // Returns the updated signal ID, or -1 if ignored. Never retain the packet.
    synchronized int accept(byte[] packet, long now) {
        if (!active || now < 0) return -1;
        // EventCenter's 11/05 ACC-off indication. This stops local consumption
        // only. ACC-on must never implicitly resume a previous session.
        if (accOff(packet)) {
            stop();
            return -1;
        }
        int id = frameId(packet);
        if (id == TEMPERATURES && packet[11] == 8 && now >= temperatureAt) {
            coolantC = temperature(packet[12]);
            oilC = temperature(packet[13]);
            temperatureAt = now;
        } else if (id == LEVEL && packet[11] == 2 && now >= levelAt) {
            levelCode = ((packet[12] & 255) << 8) | (packet[13] & 255);
            levelAt = now;
        } else {
            return -1;
        }
        return id;
    }

    // Unavailable and expired readings must not be presented as live values.
    synchronized Snapshot snapshot(long now) {
        if (temperatureAt < 0 || now < temperatureAt || now - temperatureAt >= TEMP_TIMEOUT_MS) {
            coolantC = oilC = null;
        }
        if (levelAt < 0 || now < levelAt || now - levelAt >= LEVEL_TIMEOUT_MS) {
            levelCode = null;
        }
        return new Snapshot(coolantC, oilC, levelCode);
    }
}
